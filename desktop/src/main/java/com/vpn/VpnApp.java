package com.vpn;

import com.vpn.client.VpnTunnelClient;
import com.vpn.proxy.Socks5Proxy;

import java.util.Scanner;

public class VpnApp {
    private static final String DEFAULT_HOST = "23.94.207.26";
    private static final int DEFAULT_PORT = 443;

    public static void main(String[] args) {
        String host = args.length >= 1 ? args[0] : DEFAULT_HOST;
        int port = args.length >= 2 ? Integer.parseInt(args[1]) : DEFAULT_PORT;

        System.out.println("========================================");
        System.out.println("      Java VPN 客户端");
        System.out.println("  服务器: " + host + ":" + port);
        System.out.println("  本地代理: 127.0.0.1:1080 (SOCKS5)");
        System.out.println("========================================");

        VpnTunnelClient tunnel = new VpnTunnelClient(host, port, data -> {
            System.out.println("[Tunnel] 收到服务器数据 " + data.length + " 字节");
        });

        Socks5Proxy proxy = null;

        Socks5Proxy finalProxy = proxy;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("\n[VPN] 正在停止...");
            if (finalProxy != null) finalProxy.close();
            tunnel.close();
        }));

        try {
            tunnel.connect();
            proxy = new Socks5Proxy(tunnel);
            proxy.start();

            System.out.println("[VPN] 已就绪。请将浏览器/应用代理设置为 SOCKS5 127.0.0.1:1080");
            System.out.println("[VPN] 输入 quit 并回车以退出。");

            Scanner scanner = new Scanner(System.in);
            while (true) {
                String line = scanner.nextLine();
                if ("quit".equalsIgnoreCase(line.trim()) || "exit".equalsIgnoreCase(line.trim())) {
                    break;
                }
            }
        } catch (Exception e) {
            System.err.println("[VPN] 启动失败: " + e.getMessage());
            e.printStackTrace();
        } finally {
            if (proxy != null) proxy.close();
            tunnel.close();
        }
    }
}