package com.toolhelper.mqttmodbus;

import com.toolhelper.mqttmodbus.MqttModbusModels.*;
import com.toolhelper.support.ApiException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.toolhelper.mqttmodbus.IoModbusCodecTest.*;

/** 只替换网络边界，真实执行会话队列、版本比较和取消路径。 */
class IoSessionStateTest {
    private static final String BROKER="tcp://127.0.0.1:21883";

    private static BiConsumer<byte[],Boolean> receiveCallback(MockedConstruction.Context context) {
        // Mockito 以 List<?> 返回构造参数，MqttClientAdapter 的第二个参数是接收回调。
        @SuppressWarnings("unchecked")
        var callback = (BiConsumer<byte[],Boolean>) context.arguments().get(1);
        return callback;
    }

    @Test void queuedControlPrecedesStaleApplyAndDuplicateSetIsIdempotent() throws Exception {
        var receiver=new AtomicReference<BiConsumer<byte[],Boolean>>();
        try(var network=mockConstruction(MqttClientAdapter.class,(mock,context)->receiver.set(receiveCallback(context)))) {
            var service=new MqttModbusService();
            try {
                var s=service.open(IoMqttIntegrationTest.request(BROKER,"io"));
                receiver.get().accept(query(5,0,0xff00),false);
                var error=assertThrows(ApiException.class,()->service.profile(s.sessionId(),new ProfileRequest(1L,null,null,io("io"))));
                assertEquals(409,error.status()); assertEquals(2,service.state(s.sessionId()).version());
                receiver.get().accept(query(5,0,0xff00),false);
                var applied=service.profile(s.sessionId(),new ProfileRequest(2L,null,null,service.state(s.sessionId()).io()));
                assertEquals(3,applied.version()); assertTrue(applied.io().outputs().getFirst());
                verify(network.constructed().getFirst(),times(2)).publish(any(),any());
            } finally { service.shutdown(); }
        }
    }
    @Test void publishFailureKeepsCommittedOutputAndRejectsFurtherApply() throws Exception {
        var receiver=new AtomicReference<BiConsumer<byte[],Boolean>>();
        try(var network=mockConstruction(MqttClientAdapter.class,(mock,context)->{
            receiver.set(receiveCallback(context));
            doThrow(new MqttException(MqttException.REASON_CODE_CONNECTION_LOST)).when(mock).publish(any(),any());
        })) {
            var service=new MqttModbusService();
            try {
                var s=service.open(IoMqttIntegrationTest.request(BROKER,"io")); receiver.get().accept(query(5,2,0xff00),false);
                org.awaitility.Awaitility.await().atMost(3,TimeUnit.SECONDS).until(()->service.state(s.sessionId()).state().equals("FAILED"));
                var failed=service.state(s.sessionId()); assertTrue(failed.io().outputs().get(2)); assertEquals(2,failed.version()); assertEquals(0,failed.published());
                assertEquals("MQTT_PUBLISH_FAILED",failed.error());
                assertThrows(ApiException.class,()->service.profile(s.sessionId(),new ProfileRequest(2L,null,null,io("io"))));
            } finally { service.shutdown(); }
        }
    }
    @Test void fullQueueRejectsApplyAndStopCancelsWaitingApply() throws Exception {
        var receiver=new AtomicReference<BiConsumer<byte[],Boolean>>(); var entered=new CountDownLatch(1); var release=new CountDownLatch(1);
        try(var network=mockConstruction(MqttClientAdapter.class,(mock,context)->{
            receiver.set(receiveCallback(context));
            doAnswer(call->{ entered.countDown(); release.await(); return null; }).when(mock).publish(any(),any());
        })) {
            var service=new MqttModbusService();
            try {
                var s=service.open(IoMqttIntegrationTest.request(BROKER,"io")); receiver.get().accept(query(1,0,4),false);
                assertTrue(entered.await(3,TimeUnit.SECONDS));
                for(int i=0;i<MqttModbusService.QUEUE_SIZE;i++) receiver.get().accept(query(1,0,4),false);
                var full=assertThrows(ApiException.class,()->service.profile(s.sessionId(),new ProfileRequest(1L,null,null,io("io"))));
                assertEquals("MQTT_QUEUE_UNAVAILABLE",full.code()); assertEquals(1,service.state(s.sessionId()).version());
                service.close(s.sessionId());
            } finally { release.countDown(); service.shutdown(); }
        }
        var waitingReceiver=new AtomicReference<BiConsumer<byte[],Boolean>>(); var blocked=new CountDownLatch(1); var unblock=new CountDownLatch(1);
        try(var network=mockConstruction(MqttClientAdapter.class,(mock,context)->{
            waitingReceiver.set(receiveCallback(context));
            doAnswer(call->{ blocked.countDown(); unblock.await(); return null; }).when(mock).publish(any(),any());
        }); var executor=Executors.newSingleThreadExecutor()) {
            var service=new MqttModbusService();
            try {
                var s=service.open(IoMqttIntegrationTest.request(BROKER,"io")); waitingReceiver.get().accept(query(1,0,4),false); assertTrue(blocked.await(3,TimeUnit.SECONDS));
                var pending=executor.submit(()->service.profile(s.sessionId(),new ProfileRequest(1L,null,null,io("io"))));
                // 等待 HTTP 任务实际入队，避免测试仅覆盖 require() 的停止后路径。
                org.awaitility.Awaitility.await().atMost(3,TimeUnit.SECONDS).until(()->{
                    var sessions=MqttModbusService.class.getDeclaredField("sessions"); sessions.setAccessible(true);
                    var context=((java.util.Map<?,?>)sessions.get(service)).get(s.sessionId());
                    var worker=context.getClass().getDeclaredField("worker"); worker.setAccessible(true);
                    return ((ThreadPoolExecutor)worker.get(context)).getQueue().size()==1;
                });
                service.close(s.sessionId());
                var failure=assertThrows(ExecutionException.class,()->pending.get(2,TimeUnit.SECONDS)); assertInstanceOf(ApiException.class,failure.getCause());
                assertTrue(service.list().isEmpty());
            } finally { unblock.countDown(); service.shutdown(); }
        }
    }
}
