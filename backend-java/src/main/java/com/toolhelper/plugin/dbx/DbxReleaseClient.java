package com.toolhelper.plugin.dbx;

import com.toolhelper.config.ToolHelperProperties;
import com.toolhelper.plugin.common.*;
import java.time.Clock;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class DbxReleaseClient extends OfficialReleaseClient {
    public DbxReleaseClient(ToolHelperProperties properties, JsonMapper json, OfficialDownloadClient downloads) {
        // 发行记录先筛选官方便携包；安装前还要验证 ZIP 和包内结构。
        super(properties, json, downloads, Clock.systemUTC(), false, "t8y2/dbx", version -> true, value -> {
            String[] parts = value.split(":", 2);
            return parts[1].equals("DBX_" + parts[0] + "_x64-portable.zip");
        });
    }
}
