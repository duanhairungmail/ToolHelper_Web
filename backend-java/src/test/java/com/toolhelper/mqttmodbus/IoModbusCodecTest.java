package com.toolhelper.mqttmodbus;

import com.toolhelper.mqttmodbus.MqttModbusModels.*;
import com.toolhelper.support.ApiException;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static com.toolhelper.mqttmodbus.EarlyModbusCodecTest.hex;

class IoModbusCodecTest {
    static IoModule io(String key) { return new IoModule("io-1",key,IoProfile.MODEL,IoProfile.PROFILE,254,List.of(true,false,false,true),List.of(false,false,false,false)); }
    static byte[] query(int fc,int start,int value) { return EarlyModbusCodec.frame((byte)254,(byte)fc,(byte)(start>>>8),(byte)start,(byte)(value>>>8),(byte)value); }
    @Test void fixedVectorsAndIndependentInputsOutputs() {
        var io=IoProfile.validate("io",io("io"));
        assertArrayEquals(hex("FE 01 01 00 61 9C"),IoModbusCodec.respond(hex("FE010000000429C6"),io).response());
        assertArrayEquals(hex("FE 02 01 09 51 9A"),IoModbusCodec.respond(hex("FE02000000046DC6"),io).response());
        var write=IoModbusCodec.respond(hex("FE050000FF009835"),io);
        assertArrayEquals(hex("FE050000FF009835"),write.response());
        assertTrue(write.next().outputs().getFirst()); assertEquals(io.inputs(),write.next().inputs());
        assertArrayEquals(hex("FE010101A05C"),IoModbusCodec.respond(query(1,0,4),write.next()).response());
        assertArrayEquals(EarlyModbusCodec.frame(hex("FE020101")),IoModbusCodec.respond(query(2,3,1),io).response());
        var all=IoModbusCodec.respond(hex("FE0F0000000401FF31D2"),io);
        assertArrayEquals(hex("FE0F000000044007"),all.response());
        assertEquals(List.of(true,true,true,true),all.next().outputs());
        assertEquals(List.of(false,false,false,false),IoModbusCodec.respond(hex("FE0F0000000401007192"),all.next()).next().outputs());
        assertEquals(write.next(),IoModbusCodec.respond(hex("FE050000FF009835"),write.next()).next());
    }
    @Test void invalidRequestsNeverModifyState() {
        var io=io("io");
        for(byte[] request:List.of(hex("FE050000FF009834"),hex("FE01"),EarlyModbusCodec.frame(hex("010100000004")),query(1,3,2),query(1,0,0),query(5,4,0),query(5,0,1),EarlyModbusCodec.frame(hex("FE0F000000040200")),query(16,0,1))) {
            var result=IoModbusCodec.respond(request,io); assertEquals(io,result.next());
        }
        assertEquals("INVALID_CRC",IoModbusCodec.respond(hex("FE050000FF009834"),io).result());
        assertEquals("EXCEPTION_2",IoModbusCodec.respond(query(1,3,2),io).result());
        assertEquals("EXCEPTION_3",IoModbusCodec.respond(query(5,0,1),io).result());
        assertEquals("EXCEPTION_1",IoModbusCodec.respond(query(16,0,1),io).result());
        assertNull(IoModbusCodec.respond(EarlyModbusCodec.frame(hex("000100000004")),io).response());
    }
    @Test void profileCopiesCollectionsAndRejectsWrongAddressAndCoercion() {
        var values=new ArrayList<>(List.of(false,false,false,false));
        var input=new IoModule("io-1","io",IoProfile.MODEL,IoProfile.PROFILE,254,values,values);
        var copy=IoProfile.validate("io",input); values.set(0,true); assertFalse(copy.outputs().getFirst());
        assertThrows(ApiException.class,()->IoProfile.validate("wrong",input));
        assertThrows(ApiException.class,()->IoProfile.validate("io",new IoModule("io-1","io",IoProfile.MODEL,IoProfile.PROFILE,1,values,values)));
        var mapper=new JsonMapper(); String json=mapper.writeValueAsString(copy);
        assertEquals(copy,mapper.readValue(json,IoModule.class));
        for(String value:List.of("1","0","\"true\"","\"false\"")) assertThrows(Exception.class,()->mapper.readValue(json.replaceFirst("false",value),IoModule.class));
    }
    @Test void everyChannelAndPartialRangeArePackedFromBitZero() {
        for(int channel=0;channel<4;channel++) {
            var initial=io("io");
            var written=IoModbusCodec.respond(query(5,channel,0xff00),initial).next();
            assertEquals(1<<channel,IoModbusCodec.mask(written.outputs()));
            assertArrayEquals(EarlyModbusCodec.frame((byte)254,(byte)1,(byte)1,(byte)1),IoModbusCodec.respond(query(1,channel,1),written).response());
            assertEquals(initial,IoModbusCodec.respond(query(5,channel,0),written).next());
        }
        var partial=IoModbusCodec.respond(EarlyModbusCodec.frame(hex("FE0F0001000201FD")),io("io"));
        assertEquals(List.of(false,true,false,false),partial.next().outputs());
        assertArrayEquals(EarlyModbusCodec.frame(hex("FE010101")),IoModbusCodec.respond(query(1,1,2),partial.next()).response());
        var initial=io("io");
        for(byte[] frame:List.of(EarlyModbusCodec.frame(hex("FE0F0000000401")),EarlyModbusCodec.frame(hex("FE0F0000000401FF00")),EarlyModbusCodec.frame(hex("FE810100")),EarlyModbusCodec.frame(new byte[255]))) {
            var result=IoModbusCodec.respond(frame,initial);
            assertNull(result.response()); assertEquals(initial,result.next());
        }
    }
}
