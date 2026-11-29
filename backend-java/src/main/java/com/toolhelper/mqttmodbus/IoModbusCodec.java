package com.toolhelper.mqttmodbus;

import java.util.*;
import com.toolhelper.mqttmodbus.MqttModbusModels.IoModule;

/** 纯协议转换；所有验证成功后才产生完整的新输出状态。 */
public final class IoModbusCodec {
    private IoModbusCodec() {}
    public record Result(byte[] response, String result, IoModule next) {}
    public static Result respond(byte[] request, IoModule io) {
        if(request.length<4 || request.length>256) return drop("INVALID_LENGTH",io);
        int crc=EarlyModbusCodec.crc(request,request.length-2);
        if((request[request.length-2]&255)!=(crc&255) || (request[request.length-1]&255)!=(crc>>>8)) return drop("INVALID_CRC",io);
        int address=request[0]&255, function=request[1]&255;
        if(address!=254) return drop("FILTERED_SLAVE",io);
        if(function==0 || function>=128) return drop("INVALID_FUNCTION",io);
        if(!Set.of(1,2,5,15).contains(function)) return exception(function,1,io);
        if(request.length!=(function==15?10:8)) return drop("INVALID_LENGTH",io);
        int start=u16(request,2), value=u16(request,4);
        if(function==5) {
            if(start>3) return exception(function,2,io);
            if(value!=0 && value!=0xff00) return exception(function,3,io);
        } else {
            if(value<1 || value>4) return exception(function,3,io);
            if(start>3 || start+value>4) return exception(function,2,io);
        }
        if(function==1 || function==2) {
            var values=function==1?io.outputs():io.inputs(); int bits=0;
            for(int i=0;i<value;i++) if(values.get(start+i)) bits|=1<<i;
            return new Result(EarlyModbusCodec.frame((byte)254,(byte)function,(byte)1,(byte)bits),"OK",io);
        }
        if(function==15) {
            if((request[6]&255)!=1) return exception(function,3,io);
        }
        var outputs=new ArrayList<>(io.outputs());
        if(function==5) outputs.set(start,value==0xff00);
        else for(int i=0;i<value;i++) outputs.set(start+i,((request[7]&255)&(1<<i))!=0);
        var next=new IoModule(io.id(),io.gatewayKey(),io.model(),io.compatibilityProfile(),io.address(),io.inputs(),List.copyOf(outputs));
        byte[] response=function==5?request.clone():EarlyModbusCodec.frame(Arrays.copyOf(request,6));
        return new Result(response,"WRITE_OUTPUTS_"+mask(outputs),next);
    }
    static int mask(List<Boolean> values) { int result=0; for(int i=0;i<values.size();i++) if(values.get(i)) result|=1<<i; return result; }
    private static int u16(byte[] bytes,int index) { return (bytes[index]&255)*256+(bytes[index+1]&255); }
    private static Result drop(String reason,IoModule io) { return new Result(null,reason,io); }
    private static Result exception(int function,int code,IoModule io) {
        return new Result(EarlyModbusCodec.frame((byte)254,(byte)(function|128),(byte)code),"EXCEPTION_"+code,io);
    }
}
