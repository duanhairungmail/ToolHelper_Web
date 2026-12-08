package com.toolhelper.appupdate;

import com.toolhelper.mqttmodbus.MqttModbusService;
import com.toolhelper.nodered.NodeRedProcess;
import com.toolhelper.serial.SerialService;
import com.toolhelper.service.*;
import org.springframework.stereotype.Component;

/** 应用替换前保守检查会被服务退出中断的任务和外部会话。 */
@Component
public class AppUpdateActivityGuard {
    private final TaskCoordinator pluginTasks;
    private final PingService ping;
    private final DeviceMacService mac;
    private final DruidScanService druid;
    private final KylinOpsService kylin;
    private final SerialService serial;
    private final MqttModbusService mqtt;
    private final NodeRedProcess nodeRed;
    private final ApiValidationService validation;
    public AppUpdateActivityGuard(TaskCoordinator pluginTasks, PingService ping, DeviceMacService mac,
            DruidScanService druid, KylinOpsService kylin, SerialService serial, MqttModbusService mqtt, NodeRedProcess nodeRed, ApiValidationService validation) {
        this.pluginTasks=pluginTasks; this.ping=ping; this.mac=mac; this.druid=druid; this.kylin=kylin;
        this.serial=serial; this.mqtt=mqtt; this.nodeRed=nodeRed; this.validation=validation;
    }
    public void requireIdle() {
        if (pluginTasks.active()!=null || ping.active()!=null || mac.active()!=null || druid.active()!=null || kylin.active()!=null
                || kylin.connection()!=null || serial.session()!=null || serial.modbusSession()!=null || !mqtt.list().isEmpty()
                || Boolean.TRUE.equals(validation.state().get("busy")) || Boolean.TRUE.equals(validation.autoState().get("running")))
            throw new com.toolhelper.support.ApiException(409,"APP_UPDATE_BUSY","存在运行中的任务或串口/MQTT 会话，请先结束后再应用更新",true);
        try {
            if (!"STOPPED".equals(nodeRed.state())) throw new com.toolhelper.support.ApiException(409,"APP_UPDATE_BUSY","Node-RED 引擎仍在运行，请先停止后再应用更新",true);
        } catch (java.io.IOException error) {
            throw new com.toolhelper.support.ApiException(409,"APP_UPDATE_STATE_UNKNOWN","无法确认 Node-RED 进程状态，为保护当前安装已拒绝更新");
        }
    }
}
