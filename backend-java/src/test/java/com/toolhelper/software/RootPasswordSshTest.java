package com.toolhelper.software;

import com.toolhelper.kylin.KylinModels.Host;
import com.toolhelper.kylin.KylinSshClient;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.command.AbstractCommandSupport;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class RootPasswordSshTest {
    @Test void fixedPtyCommandAndSplitPrompts(@TempDir Path dir) throws Exception {
        var commands=new CopyOnWriteArrayList<String>();
        var answers=new CopyOnWriteArrayList<String>();
        try (var server=SshServer.setUpDefaultServer()) {
            server.setHost("127.0.0.1");
            server.setPort(0);
            server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider(dir.resolve("key")));
            server.setPasswordAuthenticator((u,p,s)->u.equals("fixture") && p.equals("login"));
            server.setCommandFactory((ch,command)->new AbstractCommandSupport(command,null) {
                void write(String text) throws IOException {
                    getOutputStream().write(text.getBytes(StandardCharsets.UTF_8));
                    getOutputStream().flush();
                }
                @Override public void run() {
                    commands.add(command);
                    var reader=new BufferedReader(new InputStreamReader(getInputStream(),StandardCharsets.UTF_8));
                    try {
                        write("[TOOLHELPER_SUDO]");
                        answers.add(reader.readLine());
                        write("\r\nChanging password for user root.\r\nNew pass");
                        Thread.sleep(180);
                        write("word: ");
                        answers.add(reader.readLine());
                        write("\r\nRetype new password: ");
                        answers.add(reader.readLine());
                        write("\r\npasswd:");
                        Thread.sleep(180);
                        write(" all authentication tokens updated successfully.\r\n");
                        onExit(0);
                    } catch (Exception ex) { onExit(1); }
                }
            });
            server.start();
            var host=new Host("127.0.0.1",server.getPort());
            try (var ssh=KylinSshClient.connect(host,"fixture","login",KylinSshClient.probe(host).fingerprint())) {
                RootPassword.execute(ssh,new RootPassword.Change("id","c","k",true,"sudo-fixture","new$字","new$字"));
            }
            assertEquals(List.of("sudo-fixture","new$字","new$字"),answers);
            assertEquals(1,commands.size());
            assertTrue(commands.getFirst().contains("stty -echo"));
            assertTrue(commands.getFirst().endsWith("/usr/bin/passwd root"));
            for (var input:answers) assertFalse(commands.getFirst().contains(input));
        }
    }
}
