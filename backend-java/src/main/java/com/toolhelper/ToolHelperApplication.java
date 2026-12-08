package com.toolhelper;

import com.toolhelper.config.ToolHelperProperties;
import com.toolhelper.config.DbxProperties;
import com.toolhelper.config.SystemProxySupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({ToolHelperProperties.class, DbxProperties.class})
public class ToolHelperApplication {
    public static void main(String[] args) throws IOException {
        SystemProxySupport.initialize();
        SpringApplication application = new SpringApplication(ToolHelperApplication.class);
        // 源码开发从仓库根目录读取 VERSION，发布启动器提供自己的打包版本。
        Path version = Path.of("VERSION");
        if (System.getenv("TOOLHELPER_APP_VERSION") == null && Files.isRegularFile(version)) {
            application.setDefaultProperties(Map.of("toolhelper.source-version", Files.readString(version).strip()));
        }
        application.run(args);
    }
}
