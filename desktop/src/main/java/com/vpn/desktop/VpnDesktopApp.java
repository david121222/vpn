package com.vpn.desktop;

import com.vpn.client.VpnTunnelClient;
import com.vpn.proxy.Socks5Proxy;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;

import java.io.PrintStream;

public class VpnDesktopApp extends Application {
    private TextField hostField;
    private TextField portField;
    private Button connectBtn;
    private TextArea logArea;
    private Label statusLabel;
    private Label proxyLabel;

    private VpnTunnelClient tunnel;
    private Socks5Proxy proxy;

    @Override
    public void start(Stage primaryStage) {
        primaryStage.setTitle("VPN 客户端 - 桌面版 (JavaFX)");

        // 顶部：服务器配置
        HBox top = new HBox(10);
        top.setPadding(new Insets(10));
        top.setStyle("-fx-background-color: #f0f0f0;");

        Label hostLabel = new Label("服务器 IP:");
        hostField = new TextField("23.94.207.26");
        hostField.setPrefWidth(150);

        Label portLabel = new Label("端口:");
        portField = new TextField("443");
        portField.setPrefWidth(60);

        connectBtn = new Button("连接");
        connectBtn.setPrefWidth(100);
        connectBtn.setOnAction(e -> onConnectToggle());

        top.getChildren().addAll(hostLabel, hostField, portLabel, portField, connectBtn);

        // 中间：日志
        logArea = new TextArea();
        logArea.setEditable(false);
        logArea.setWrapText(true);
        logArea.setPrefHeight(300);

        // 底部：状态
        statusLabel = new Label("状态: 未连接");
        proxyLabel = new Label("代理: 127.0.0.1:1080 (SOCKS5)");
        HBox bottom = new HBox(20);
        bottom.setPadding(new Insets(10));
        bottom.getChildren().addAll(statusLabel, proxyLabel);

        VBox root = new VBox(10, top, new ScrollPane(logArea), bottom);
        root.setPadding(new Insets(10));

        Scene scene = new Scene(root, 600, 450);
        primaryStage.setScene(scene);
        primaryStage.show();

        // 重定向 System.out / System.err 到日志区域
        redirectSystemOutToLog();
    }

    private void redirectSystemOutToLog() {
        PrintStream logStream = new PrintStream(new java.io.OutputStream() {
            @Override
            public void write(int b) {}

            @Override
            public void write(byte[] b, int off, int len) {
                String msg = new String(b, off, len);
                Platform.runLater(() -> logArea.appendText(msg));
            }
        });
        System.setOut(logStream);
        System.setErr(logStream);
    }

    private void onConnectToggle() {
        if (isConnected()) {
            disconnect();
        } else {
            connect();
        }
    }

    private boolean isConnected() {
        return tunnel != null && tunnel.isRunning();
    }

    private void connect() {
        String host = hostField.getText().trim();
        int port;
        try {
            port = Integer.parseInt(portField.getText().trim());
        } catch (NumberFormatException e) {
            showAlert("错误", "端口必须是数字");
            return;
        }

        setUIEnabled(false);
        statusLabel.setText("状态: 连接中...");
        connectBtn.setText("连接中...");
        connectBtn.setDisable(true);

        new Thread(() -> {
            try {
                tunnel = new VpnTunnelClient(host, port, data -> {
                    Platform.runLater(() -> logArea.appendText("[隧道] 收到服务器数据 " + data.length + " 字节\n"));
                });
                tunnel.connect();

                proxy = new Socks5Proxy(tunnel);
                proxy.start();

                Platform.runLater(() -> {
                    statusLabel.setText("状态: 已连接");
                    connectBtn.setText("断开");
                    connectBtn.setDisable(false);
                    setUIEnabled(true);
                    logArea.appendText("[VPN] 已连接到 " + host + ":" + port + "\n");
                    logArea.appendText("[VPN] 本地 SOCKS5 代理: 127.0.0.1:1080\n");
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    statusLabel.setText("状态: 连接失败");
                    connectBtn.setText("连接");
                    connectBtn.setDisable(false);
                    setUIEnabled(true);
                    showAlert("连接失败", ex.getMessage());
                    logArea.appendText("[错误] " + ex.getMessage() + "\n");
                });
            }
        }).start();
    }

    private void disconnect() {
        setUIEnabled(false);
        connectBtn.setText("断开中...");
        connectBtn.setDisable(true);
        statusLabel.setText("状态: 断开中...");

        new Thread(() -> {
            try {
                if (proxy != null) proxy.close();
                if (tunnel != null) tunnel.close();
            } catch (Exception ignored) {
            } finally {
                proxy = null;
                tunnel = null;
                Platform.runLater(() -> {
                    statusLabel.setText("状态: 未连接");
                    connectBtn.setText("连接");
                    connectBtn.setDisable(false);
                    setUIEnabled(true);
                    logArea.appendText("[VPN] 已断开连接\n");
                });
            }
        }).start();
    }

    private void setUIEnabled(boolean enabled) {
        hostField.setDisable(!enabled);
        portField.setDisable(!enabled);
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }

    public static void main(String[] args) {
        launch(args);
    }
}