package com.toolhelper.mqttmodbus;

import java.io.IOException;
import java.net.*;
import javax.net.SocketFactory;

/** 只为局域网 Broker 创建直连套接字，不改进程级代理选择器。 */
final class MqttSocketFactory extends SocketFactory {
    private static final SocketFactory DIRECT = new MqttSocketFactory();

    static SocketFactory forBroker(String url) {
        var address = new InetSocketAddress(URI.create(url).getHost(), 0).getAddress();
        if (address == null) return SocketFactory.getDefault();
        boolean local = address.isSiteLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || (address instanceof Inet6Address && (address.getAddress()[0] & 0xfe) == 0xfc);
        return local ? DIRECT : SocketFactory.getDefault();
    }

    // Paho 1.2.5 使用无参工厂方法，随后自行设置连接超时。
    @Override public Socket createSocket() {
        return new Socket(Proxy.NO_PROXY);
    }

    private Socket connect(InetSocketAddress remote, InetSocketAddress local) throws IOException {
        Socket socket = createSocket();
        try {
            if (local != null) socket.bind(local);
            socket.connect(remote);
            return socket;
        } catch (IOException | RuntimeException failure) {
            try { socket.close(); } catch (IOException closing) { failure.addSuppressed(closing); }
            throw failure;
        }
    }

    @Override public Socket createSocket(String host, int port) throws IOException {
        return connect(new InetSocketAddress(host, port), null);
    }
    @Override public Socket createSocket(InetAddress host, int port) throws IOException {
        return connect(new InetSocketAddress(host, port), null);
    }
    @Override public Socket createSocket(String host, int port, InetAddress local, int localPort) throws IOException {
        return connect(new InetSocketAddress(host, port), new InetSocketAddress(local, localPort));
    }
    @Override public Socket createSocket(InetAddress host, int port, InetAddress local, int localPort) throws IOException {
        return connect(new InetSocketAddress(host, port), new InetSocketAddress(local, localPort));
    }
}
