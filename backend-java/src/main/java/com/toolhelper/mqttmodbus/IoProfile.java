package com.toolhelper.mqttmodbus;

import java.util.List;
import com.toolhelper.mqttmodbus.MqttModbusModels.IoModule;

/** 旧站端使用 FE 单模块访问，不能放宽极早期设备的地址校验。 */
public final class IoProfile {
    public static final String PROFILE="firesys-io-legacy-v1", MODEL="JY-DAM0404";
    public static final String DOWN="firetopic/__alarmSendTopicKey/down", UP="firetopic/__alarmSendTopicKey/up";
    private IoProfile() {}
    public static IoModule validate(String key, IoModule io) {
        EarlyDeviceProfile.require(io!=null,"缺少 I/O 模块");
        EarlyDeviceProfile.text(io.id(),"I/O ID",128);
        EarlyDeviceProfile.require(key.equals(io.gatewayKey()),"I/O 必须绑定当前网关");
        EarlyDeviceProfile.require(MODEL.equals(io.model()) && PROFILE.equals(io.compatibilityProfile()),"I/O 兼容配置无效");
        EarlyDeviceProfile.require(Integer.valueOf(254).equals(io.address()),"I/O 兼容地址固定为 254/FE");
        bits(io.inputs()); bits(io.outputs());
        return new IoModule(io.id(),key,MODEL,PROFILE,254,List.copyOf(io.inputs()),List.copyOf(io.outputs()));
    }
    private static void bits(List<Boolean> values) {
        EarlyDeviceProfile.require(values!=null && values.size()==4 && values.stream().noneMatch(java.util.Objects::isNull),"I/O 需要四个布尔状态");
    }
    public static boolean sameTopology(IoModule a, IoModule b) {
        return a.id().equals(b.id()) && a.gatewayKey().equals(b.gatewayKey()) && a.model().equals(b.model())
            && a.compatibilityProfile().equals(b.compatibilityProfile()) && a.address().equals(b.address());
    }
}
