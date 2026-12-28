package com.toolhelper.mqttmodbus;

import com.toolhelper.mqttmodbus.MqttModbusModels.Gateway;
import java.io.*;
import java.net.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.SocketFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import static org.junit.jupiter.api.Assertions.*;

@Isolated
class MqttSocketFactoryTest {
    @Test void onlyLocalDestinationsUseDirectSockets() {
        for (String host : List.of("192.168.31.126", "10.1.2.3", "172.16.0.1", "169.254.1.1", "localhost", "[::1]", "[fd00::1]"))
            assertInstanceOf(MqttSocketFactory.class, MqttSocketFactory.forBroker("tcp://" + host + ":1883"));
        for (String host : List.of("172.32.0.1", "203.0.113.5", "[2001:db8::1]"))
            assertSame(SocketFactory.getDefault(), MqttSocketFactory.forBroker("tcp://" + host + ":1883"));
    }

    @Test void pahoConnectsSubscribesAndPublishesWithoutUsingSocks() throws Exception {
        var previous = ProxySelector.getDefault();
        var selections = new AtomicInteger();
        var selector = new ProxySelector() {
            public List<Proxy> select(URI uri) {
                selections.incrementAndGet();
                return List.of(new Proxy(Proxy.Type.SOCKS, new InetSocketAddress("127.0.0.1", 1)));
            }
            public void connectFailed(URI uri, SocketAddress address, IOException error) { throw new AssertionError(error); }
        };
        try (var server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            server.setSoTimeout(8000);
            var gateway = new Gateway("g","test","g","tcp://127.0.0.1:" + server.getLocalPort(),"local-test",0,"down","up");
            var broker = executor.submit(() -> {
                try (var socket = server.accept()) {
                    socket.setSoTimeout(5000);
                    var in = new DataInputStream(socket.getInputStream());
                    var out = socket.getOutputStream();
                    packet(in, 0x10);
                    out.write(new byte[]{0x20, 2, 0, 0});
                    byte[] sub = packet(in, 0x82);
                    out.write(new byte[]{(byte)0x90, 3, sub[0], sub[1], 0});
                    return packet(in, 0x30);
                }
            });
            ProxySelector.setDefault(selector);
            try (var client = new MqttClientAdapter(gateway, (bytes, retained) -> {}, cause -> {})) {
                client.connect(gateway, null, null);
                client.publish(gateway, new byte[]{12,18});
                assertArrayEquals(new byte[]{0,2,'u','p',12,18}, broker.get(5, TimeUnit.SECONDS));
                assertSame(selector, ProxySelector.getDefault());
                assertEquals(0, selections.get());
            }
        } finally {
            ProxySelector.setDefault(previous);
        }
    }

    private static byte[] packet(DataInputStream in, int header) throws IOException {
        assertEquals(header, in.readUnsignedByte());
        int length = in.readUnsignedByte();
        assertTrue(length < 128);
        return in.readNBytes(length);
    }
}
