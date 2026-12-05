package com.vpn.proxy;

import com.vpn.client.VpnTunnelClient;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.concurrent.*;

/**
 * 本地 SOCKS5 代理服务器。客户端浏览器等可通过 127.0.0.1:1080 访问，
 * 流量会被封装并发送到 VPN 隧道。
 */
public class Socks5Proxy implements AutoCloseable {
    private static final int DEFAULT_LOCAL_PORT = 1080;
    private static final int BUFFER_SIZE = 8192;

    private final int localPort;
    private final VpnTunnelClient tunnel;
    private ServerSocket serverSocket;
    private volatile boolean running = false;
    private ExecutorService acceptorPool;

    public Socks5Proxy(VpnTunnelClient tunnel) {
        this(DEFAULT_LOCAL_PORT, tunnel);
    }

    public Socks5Proxy(int localPort, VpnTunnelClient tunnel) {
        this.localPort = localPort;
        this.tunnel = tunnel;
    }

    public void start() throws IOException {
        serverSocket = new ServerSocket(localPort);
        serverSocket.setReuseAddress(true);
        running = true;
        acceptorPool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "socks5-acceptor");
            t.setDaemon(true);
            return t;
        });
        System.out.println("[SOCKS5] 代理已启动，监听端口 " + localPort);

        acceptorPool.submit(() -> {
            while (running && !serverSocket.isClosed()) {
                try {
                    Socket client = serverSocket.accept();
                    acceptorPool.submit(() -> handleClient(client));
                } catch (SocketException e) {
                    if (running) System.err.println("[SOCKS5] 接受连接异常: " + e.getMessage());
                    break;
                } catch (IOException e) {
                    System.err.println("[SOCKS5] 接受连接异常: " + e.getMessage());
                }
            }
        });
    }

    private void handleClient(Socket client) {
        try (client) {
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();

            // 1. 读取 SOCKS5 握手：VER + NMETHODS + METHODS
            if (in.read() != 0x05) return;
            int nMethods = in.read();
            byte[] methods = new byte[nMethods];
            readFully(in, methods);
            // 回复：无需认证 (0x00)
            out.write(new byte[]{0x05, 0x00});
            out.flush();

            // 2. 读取请求：VER CMD RSV ATYP DST.ADDR DST.PORT
            if (in.read() != 0x05) return;
            int cmd = in.read();
            in.read(); // RSV
            int atyp = in.read();

            InetAddress destAddr;
            int destPort;

            switch (atyp) {
                case 0x01: // IPv4
                    byte[] ip = new byte[4];
                    readFully(in, ip);
                    destAddr = InetAddress.getByAddress(ip);
                    break;
                case 0x03: // 域名
                    int len = in.read();
                    byte[] domain = new byte[len];
                    readFully(in, domain);
                    destAddr = InetAddress.getByName(new String(domain));
                    break;
                case 0x04: // IPv6
                    byte[] ipv6 = new byte[16];
                    readFully(in, ipv6);
                    destAddr = InetAddress.getByAddress(ipv6);
                    break;
                default:
                    sendReply(out, 0x05, 0x08); // 不支持的地址类型
                    return;
            }

            byte[] portBytes = new byte[2];
            readFully(in, portBytes);
            destPort = ((portBytes[0] & 0xFF) << 8) | (portBytes[1] & 0xFF);

            if (cmd != 0x01) { // 仅支持 CONNECT
                sendReply(out, 0x05, 0x07);
                return;
            }

            // 封装转发请求发送到 VPN 隧道
            ByteBuffer tunnelMsg = ByteBuffer.allocate(1 + 1 + 1 + destAddr.getAddress().length + 2);
            tunnelMsg.put((byte) 0x01); // TYPE_CONNECT
            tunnelMsg.put((byte) atyp);
            tunnelMsg.put(destAddr.getAddress());
            tunnelMsg.put((byte) ((destPort >>> 8) & 0xFF));
            tunnelMsg.put((byte) (destPort & 0xFF));
            tunnel.sendToServer(tunnelMsg.array());

            // 回复客户端连接成功（绑定本地地址）
            sendReply(out, 0x05, 0x00, client.getLocalAddress(), client.getLocalPort());

            // 3. 双向转发：客户端 -> 隧道
            ExecutorService fwd = Executors.newFixedThreadPool(1);
            fwd.submit(() -> {
                try {
                    byte[] buf = new byte[BUFFER_SIZE];
                    while (!client.isClosed() && tunnel.isRunning()) {
                        int len = in.read(buf);
                        if (len == -1) break;
                        byte[] data = new byte[len];
                        System.arraycopy(buf, 0, data, 0, len);
                        // 封装 DATA 类型发送
                        ByteBuffer msg = ByteBuffer.allocate(1 + data.length);
                        msg.put((byte) 0x02);
                        msg.put(data);
                        tunnel.sendToServer(msg.array());
                    }
                } catch (IOException ignored) {}
            });
            fwd.shutdown();

        } catch (IOException e) {
            System.err.println("[SOCKS5] 客户端处理异常: " + e.getMessage());
        }
    }
    private void sendReply(OutputStream out, int ver, int rep) throws IOException {
        out.write(new byte[]{(byte) ver, (byte) rep, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00});
        out.flush();
    }

    private void sendReply(OutputStream out, int ver, int rep, InetAddress addr, int port) throws IOException {
        out.write(ver);
        out.write(rep);
        out.write(0x00); // RSV
        byte[] ip = addr.getAddress();
        out.write(ip.length == 4 ? 0x01 : 0x04);
        out.write(ip);
        out.write((port >>> 8) & 0xFF);
        out.write(port & 0xFF);
        out.flush();
    }

    private void readFully(InputStream in, byte[] buf) throws IOException {
        int total = 0;
        while (total < buf.length) {
            int len = in.read(buf, total, buf.length - total);
            if (len == -1) throw new EOFException();
            total += len;
        }
    }

    public boolean isRunning() {
        return running;
    }

    @Override
    public void close() {
        running = false;
        if (acceptorPool != null) acceptorPool.shutdownNow();
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {}
        System.out.println("[SOCKS5] 代理已停止");
    }
}