package com.toolhelper.software;

import com.toolhelper.support.ApiException;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.*;
import java.util.zip.CRC32;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import static java.nio.file.StandardOpenOption.*;

/** 仅检查，不按压缩包中的路径写盘。内层 ZIP 使用独占的临时通道。 */
public final class PackageInspector {
    private static final long MIB = 1L << 20;
    private static final String ROOT = "firestation/";
    private static final List<String> REQUIRED = List.of("VERSION","install.sh","uninstall.sh",
            "client/station_client","station/jre/bin/java","station/firesys-station.jar",
            "station/StationServerService_init.sh","station/StationServerService.sh","emqx/bin/emqx",
            "emqx/bin/emqx_ctl","db/firesys_station_gauss.sql","configs/application_temp.yml",
            "configs/config_temp.json","configs/opengauss_temp.service","configs/stationclient_temp.desktop",
            "configs/stationclient_auto_temp.desktop");
    public record Result(String version, String sha256, long size, long expanded, long database,
                         int entries, Map<String,String> hashes) {}
    private final BooleanSupplier cancelled;
    private final Consumer<String> progress;
    private final byte[] buffer = new byte[65536];
    private final Map<String,String> hashes = new TreeMap<>();
    private long database;
    private String version;
    private int entries;

    public PackageInspector(BooleanSupplier cancelled, Consumer<String> progress) {
        this.cancelled = cancelled;
        this.progress = progress;
    }
    private void check() {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new ApiException(409,"CANCELLED","已停止识别");
    }
    private static void require(boolean ok, String message) {
        if (!ok) throw new ApiException(422,"PACKAGE_INVALID",message);
    }
    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    public Result inspect(Path file) throws IOException {
        try (var channel = Files.newByteChannel(file, READ, LinkOption.NOFOLLOW_LINKS)) {
            return inspect(channel);
        }
    }

    public Result inspect(SeekableByteChannel channel) throws IOException {
        channel.position(0);
        long size = channel.size();
        require(size > 0 && size <= 2048*MIB, "安装包为空或超过 2 GiB");
        progress.accept("计算安装包 SHA-256");
        var sha = digest();
        var block = ByteBuffer.wrap(buffer);
        long count = 0;
        while (channel.read(block) != -1) {
            check();
            count += block.position();
            require(count <= size,"文件读取期间发生变化");
            sha.update(buffer,0,block.position());
            block.clear();
        }
        require(count == size, "文件读取期间发生变化");
        progress.accept("核对外层目录、组件与 CRC");
        long expanded = inspectArchive(channel, false);
        return new Result(version,HexFormat.of().formatHex(sha.digest()),size,expanded,database,entries,Map.copyOf(hashes));
    }

    // 在压缩库分配条目对象前限制中央目录。当前规则只接收单卷普通 ZIP。
    private int directory(SeekableByteChannel channel) throws IOException {
        long size = channel.size();
        int length = (int)Math.min(65557,size);
        var tail = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        channel.position(size-length);
        while (tail.hasRemaining()) if (channel.read(tail)<0) throw new EOFException();
        for (int i=length-22;i>=0;i--) {
            if (tail.getInt(i)!=0x06054b50 || i+22+Short.toUnsignedInt(tail.getShort(i+20))!=length) continue;
            int n=Short.toUnsignedInt(tail.getShort(i+10));
            int bytes=tail.getInt(i+12);
            require(tail.getInt(i+4)==0 && tail.getShort(i+8)==n && n>0 && n<=20000
                    && bytes>=46*n && bytes<=8*MIB && Integer.toUnsignedLong(tail.getInt(i+16))+bytes==size-length+i,
                    "目录异常、分卷、ZIP64 或超出条目限制");
            channel.position(0);
            return n;
        }
        throw new IOException("ZIP directory");
    }

    private static long checkHeader(SeekableByteChannel channel, ZipArchiveEntry entry, long previous) throws IOException {
        long offset=entry.getLocalHeaderOffset();
        byte[] name=entry.getRawName();
        require(name.length<=2048 && offset>=previous,"文件名过长或条目重叠");
        var header=ByteBuffer.allocate(30+name.length).order(ByteOrder.LITTLE_ENDIAN);
        channel.position(offset);
        while (header.hasRemaining()) if (channel.read(header)<0) throw new EOFException();
        require(header.getInt(0)==0x04034b50 && Short.toUnsignedInt(header.getShort(6))==entry.getRawFlag()
                && Short.toUnsignedInt(header.getShort(8))==entry.getMethod()
                && Short.toUnsignedInt(header.getShort(26))==name.length
                && Arrays.equals(header.array(),30,header.capacity(),name,0,name.length),
                "本地文件头与中央目录不一致");
        if ((entry.getRawFlag()&8)==0) {
            require(Integer.toUnsignedLong(header.getInt(14))==entry.getCrc()
                    && Integer.toUnsignedLong(header.getInt(18))==entry.getCompressedSize()
                    && Integer.toUnsignedLong(header.getInt(22))==entry.getSize(),"文件头长度或 CRC 不一致");
        }
        return offset+header.capacity()+Short.toUnsignedInt(header.getShort(28))+entry.getCompressedSize();
    }

    private long inspectArchive(SeekableByteChannel channel, boolean inner) throws IOException {
        int expected=directory(channel);
        var seen = new HashSet<String>();
        var files = new HashSet<String>();
        var parents = new HashSet<String>();
        long total=0,previous=0;
        try (var zip=ZipFile.builder().setSeekableByteChannel(channel).setCharset(Charset.forName("GBK")).get()) {
            var all=zip.getEntriesInPhysicalOrder();
            while (all.hasMoreElements()) {
                check();
                var e=all.nextElement();
                previous=checkHeader(channel,e,previous);
                var path=e.getName();
                require(!path.isEmpty() && path.length()<=512 && path.codePoints().noneMatch(Character::isISOControl)
                        && !path.contains(":") && !path.contains("\\")
                        && !path.contains("\ufffd") && (inner || path.startsWith(ROOT)), "压缩包目录或编码异常");
                String name=e.isDirectory()?path.substring(0,path.length()-1):path;
                String[] parts=name.split("/",-1);
                require(parts.length<=32 && seen.add(name),"重复条目或目录过深");
                String parent="";
                for (String part: parts) {
                    require(!part.isBlank() && !part.equals(".") && !part.equals("..") && !files.contains(parent),
                            "条目越界或文件目录冲突");
                    parents.add(parent);
                    parent=parent.isEmpty()?part:parent+"/"+part;
                }
                int type=e.getUnixMode() & 0170000;
                require((type==0 || type==(e.isDirectory()?0040000:0100000)) && e.getDiskNumberStart()==0
                        && !e.getGeneralPurposeBit().usesEncryption() && (e.getMethod()==0 || e.getMethod()==8)
                        && zip.canReadEntryData(e), "不支持链接、特殊文件、分卷、加密或此压缩方式");
                require(e.getSize()>=0 && e.getSize()<=1024*MIB && (total+=e.getSize())<=3072*MIB,
                        "超过解压预算");
                if (e.isDirectory()) { require(e.getSize()==0,"目录含数据"); continue; }
                require(!parents.contains(name),"文件与目录冲突");
                if (e.getSize()>0) files.add(name);
                String key=inner?name:name.substring(ROOT.length());
                boolean nested=!inner && key.matches("(?i)db/[^/]+\\.zip");
                boolean text=!inner && key.equals("VERSION");
                require(!text || e.getSize()<=256,"VERSION 过长");
                require(!nested || database==0,"数据库包不唯一");
                var crc=new CRC32();
                var sha=digest();
                var value=new ByteArrayOutputStream();
                try (var in=zip.getInputStream(e);
                     var temp=nested?FileChannel.open(Files.createTempFile("station-db-", ".zip"),READ,WRITE,DELETE_ON_CLOSE,LinkOption.NOFOLLOW_LINKS):null) {
                    long read=0;
                    for (int n;(n=in.read(buffer))!=-1;) {
                        check();
                        require((read+=n)<=e.getSize(),"解压大小异常");
                        crc.update(buffer,0,n);
                        if (!inner && REQUIRED.contains(key)) sha.update(buffer,0,n);
                        if (text) value.write(buffer,0,n);
                        if (nested) {
                            var bytes=ByteBuffer.wrap(buffer,0,n);
                            while (bytes.hasRemaining()) temp.write(bytes);
                        }
                    }
                    require(read==e.getSize() && crc.getValue()==e.getCrc(),"条目长度或 CRC 校验失败");
                    if (text) {
                        version=value.toString(StandardCharsets.UTF_8).strip();
                        require(version.matches("[A-Za-z0-9._+-]{1,128}"),"VERSION 格式异常");
                    }
                    if (!inner && REQUIRED.contains(key)) hashes.put(key,HexFormat.of().formatHex(sha.digest()));
                    if (nested) {
                        progress.accept("检查内层数据库包及 CRC");
                        database=inspectArchive(temp,true);
                        progress.accept("核对脚本、模板和依赖");
                    }
                }
            }
        }
        require(seen.size()==expected,"目录条目数不一致");
        if (inner) require(files.containsAll(List.of("bin/gaussdb","bin/gs_ctl","bin/gsql")), "数据库关键程序缺失");
        else {
            entries=expected;
            for (String key: REQUIRED) require(files.contains(ROOT+key),"缺失或为空："+key);
            require(database>0,"未找到数据库包");
        }
        return total;
    }
}
