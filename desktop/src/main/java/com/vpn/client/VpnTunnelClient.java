package com.vpn.client;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.*;
import java.net.Socket;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.concurrent.*;

/**
 * VPN 隧道客户端：连接服务器 23.94.207.26，建立加密隧道。
 */
public class VpnTunnelClient implements AutoCloseable {
    private static final int DEFAULT_PORT = 443;
    private static final int HEARTBEAT_INTERVAL_MS = 15_000;
    private static final int BUFFER_SIZE = 8192;

    private final String host;
    private final int port;
    private SSLSocket sslSocket;
    private volatile boolean running = false;
    private ExecutorService executor;
    private final TunnelHandler tunnelHandler;

    public VpnTunnelClient(String host, int port, TunnelHandler tunnelHandler) {
        this.host = host;
        this.port = port;
        this.tunnelHandler = tunnelHandler;
    }

    public void connect() throws IOException, NoSuchAlgorithmException, KeyManagementException {
        // 信任所有证书（测试用，生产环境请替换为受信任的 CA）
        TrustManager[] trustAllCerts = new TrustManager[]{
                new X509TrustManager() {
                    public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                    public void checkClientTrusted(X509Certificate[] certs, String authType) {}
                    public void checkServerTrusted(X509Certificate[] certs, String authType) {}
                }
        };
        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(null, trustAllCerts, new SecureRandom());
        SSLSocketFactory factory = sslContext.getSocketFactory();

        Socket socket = factory.createSocket(host, port);
        sslSocket = (SSLSocket) socket;
        sslSocket.startHandshake();

        running = true;
        executor = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "vpn-tunnel-" + host);
            t.setDaemon(true);
            return t;
        });

        // 启动心跳
        executor.submit(this::sendHeartbeat);

        // 读取服务器数据并交给隧道处理器
        InputStream in = sslSocket.getInputStream();
        executor.submit(() -> {
            byte[] buf = new byte[BUFFER_SIZE];
            try {
                while (running && !sslSocket.isClosed()) {
                    int len = in.read(buf);
                    if (len == -1) break;
                    byte[] data = new byte[len];
                    System.arraycopy(buf, 0, data, 0, len);
                    tunnelHandler.onTunnelData(data);
                }
            } catch (IOException e) {
                if (running) System.err.println("[Tunnel] 读取异常: " + e.getMessage());
            } finally {
                close();
            }
        });

        System.out.println("[VPN] 已连接到服务器 " + host + ":" + port);
    }

    public void sendToServer(byte[] data) throws IOException {
        if (sslSocket == null || sslSocket.isClosed()) {
            throw new IOException("隧道未连接");
        }
        OutputStream out = sslSocket.getOutputStream();
        out.write(data);
        out.flush();
    }

    private void sendHeartbeat() {
        while (running) {
            try {
                Thread.sleep(HEARTBEAT_INTERVAL_MS);
                if (sslSocket != null && !sslSocket.isClosed()) {
                    sendToServer("HB".getBytes());
                }
            } catch (InterruptedException | IOException e) {
                break;
            }
        }
    }

    public boolean isRunning() {
        return running;
    }

    @Override
    public void close() {
        running = false;
        if (executor != null) executor.shutdownNow();
        try {
            if (sslSocket != null) sslSocket.close();
        } catch (IOException ignored) {}
        System.out.println("[VPN] 隧道已关闭");
    }

    @FunctionalInterface
    public interface TunnelHandler {
        void onTunnelData(byte[] data);
    }
}