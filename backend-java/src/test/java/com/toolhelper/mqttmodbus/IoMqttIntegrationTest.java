package com.toolhelper.mqttmodbus;

import com.toolhelper.mqttmodbus.MqttModbusModels.*;
import com.toolhelper.support.ApiException;
import java.util.*;
import java.util.concurrent.*;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;
import static com.toolhelper.mqttmodbus.EarlyModbusCodecTest.hex;
import static com.toolhelper.mqttmodbus.IoModbusCodecTest.*;

/** 只在显式指定的隔离 Broker 上测试固定干接点主题。 */
@EnabledIfSystemProperty(named="mqtt.test.broker",matches=".+")
class IoMqttIntegrationTest {
    private final String broker=System.getProperty("mqtt.test.broker");
    static OpenRequest request(String broker,String key) { return new OpenRequest(new Gateway(key,key,key,broker,null,0,IoProfile.DOWN,IoProfile.UP),List.of(),null,null,"io",List.of(),io(key)); }
    @Test void controlReadbackVersionConflictApplyAndStop() throws Exception {
        var packets=new LinkedBlockingQueue<byte[]>(); var service=new MqttModbusService();
        try(var client=new MqttClient(broker,"io-probe-"+UUID.randomUUID(),new MemoryPersistence())) {
            client.setCallback(new MqttCallback() { public void connectionLost(Throwable t) {} public void deliveryComplete(IMqttDeliveryToken t) {} public void messageArrived(String topic,MqttMessage m) { packets.offer(m.getPayload()); } });
            client.connect(); client.subscribe(IoProfile.UP);
            var session=service.open(request(broker,"io"));
            assertThrows(ApiException.class,()->service.open(request(broker,"duplicate")));
            client.publish(IoProfile.DOWN,hex("FE050000FF009835"),0,false);
            assertArrayEquals(hex("FE050000FF009835"),packets.poll(5,TimeUnit.SECONDS));
            assertEquals(2,service.state(session.sessionId()).version());
            assertThrows(ApiException.class,()->service.profile(session.sessionId(),new ProfileRequest(1L,null,null,io("io"))));
            client.publish(IoProfile.DOWN,query(1,0,4),0,false);
            assertArrayEquals(hex("FE010101A05C"),packets.poll(5,TimeUnit.SECONDS));
            var applied=service.profile(session.sessionId(),new ProfileRequest(2L,null,null,io("io")));
            assertEquals(3,applied.version()); assertFalse(applied.io().outputs().getFirst());
            client.publish(IoProfile.DOWN,hex("FE0F0000000401FF31D2"),0,false);
            assertArrayEquals(hex("FE0F000000044007"),packets.poll(5,TimeUnit.SECONDS));
            client.publish(IoProfile.DOWN,query(1,0,4),0,false);
            assertArrayEquals(hex("FE01010F2198"),packets.poll(5,TimeUnit.SECONDS));
            client.publish(IoProfile.DOWN,query(2,0,4),0,false);
            assertArrayEquals(hex("FE020109519A"),packets.poll(5,TimeUnit.SECONDS));
            assertNull(packets.poll(200,TimeUnit.MILLISECONDS));
            assertTrue(service.events(session.sessionId(),0).events().stream().anyMatch(e->e.kind().equals("控制")&&e.version()==4));
            service.close(session.sessionId());
            client.publish(IoProfile.DOWN,query(1,0,4),0,false); assertNull(packets.poll(250,TimeUnit.MILLISECONDS));
            client.disconnect();
        } finally { service.shutdown(); }
    }
    @Test void retainedReplayDoesNotWriteAndLeaseExpires() throws Exception {
        var clock=new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis()); var service=new MqttModbusService(clock::get);
        try(var client=new MqttClient(broker,"io-retain-"+UUID.randomUUID(),new MemoryPersistence())) {
            client.connect(); client.publish(IoProfile.DOWN,hex("FE050000FF009835"),1,true);
            var session=service.open(request(broker,"retained"));
            org.awaitility.Awaitility.await().atMost(3,TimeUnit.SECONDS).until(()->service.state(session.sessionId()).dropped()>0);
            assertFalse(service.state(session.sessionId()).io().outputs().getFirst());
            assertEquals(1,service.state(session.sessionId()).version());
            clock.addAndGet(61000); service.expire(); assertTrue(service.list().isEmpty());
            client.publish(IoProfile.DOWN,new byte[0],1,true); client.disconnect();
        } finally { service.shutdown(); }
    }
}
