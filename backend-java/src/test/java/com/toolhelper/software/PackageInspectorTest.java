package com.toolhelper.software;

import com.toolhelper.support.ApiException;
import java.nio.file.*;
import java.util.zip.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class PackageInspectorTest {
    @Test void rejectsLocalHeaderMismatch(@TempDir Path dir) throws Exception {
        Path zip=dir.resolve("renamed.zip");
        try (var out=new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("firestation/VERSION"));
            out.write(1);
        }
        var bytes=Files.readAllBytes(zip);
        bytes[30]='X';
        Files.write(zip,bytes);
        var ex=assertThrows(ApiException.class,()->new PackageInspector(()->false,s->{}).inspect(zip));
        assertTrue(ex.getMessage().contains("文件头"));
    }
    @Test void rejectsTraversalAndCancellation(@TempDir Path dir) throws Exception {
        Path zip=dir.resolve("改名.zip");
        try (var out=new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("firestation/../bad"));
            out.write(1);
        }
        var error=assertThrows(ApiException.class,()->new PackageInspector(()->false,s->{}).inspect(zip));
        assertTrue(error.getMessage().contains("越界"));
        assertEquals("CANCELLED",assertThrows(ApiException.class,
                ()->new PackageInspector(()->true,s->{}).inspect(zip)).code());
    }

    @Test void offlineSample() throws Exception {
        String sample=System.getProperty("software.sample");
        Assumptions.assumeTrue(sample!=null);
        var result=new PackageInspector(()->false,s->{}).inspect(Path.of(sample));
        assertEquals("dfbeff41a967783af315b7d5bf4b932dc9fe66b17773441fd9f9d0da76e92b0a",result.sha256());
        assertEquals(978553009L,result.expanded());
        assertEquals(513619542L,result.database());
        assertEquals(2716,result.entries());
        assertEquals("YDY-2025060001",result.version());
    }
}
