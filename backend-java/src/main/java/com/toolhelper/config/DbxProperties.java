package com.toolhelper.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** DBX 带参连接已核对的发行版本；不限制下载或更新。 */
@ConfigurationProperties("toolhelper.dbx")
public record DbxProperties(List<String> supportedVersions) {
    public DbxProperties { supportedVersions = List.copyOf(supportedVersions); }
}
