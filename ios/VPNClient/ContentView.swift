import SwiftUI
import NetworkExtension

struct ContentView: View {
    @StateObject private var vpnManager = VPNManager.shared
    @State private var server = "23.94.207.26"
    @State private var port = "443"
    @State private var statusText = "未连接"
    @State private var isConnecting = false

    var body: some View {
        NavigationStack {
            Form {
                Section(header: Text("服务器配置")) {
                    HStack {
                        Text("服务器 IP")
                        Spacer()
                        TextField("23.94.207.26", text: $server)
                            .multilineTextAlignment(.trailing)
                    }
                    HStack {
                        Text("端口")
                        Spacer()
                        TextField("443", text: $port)
                            .multilineTextAlignment(.trailing)
                            .frame(width: 80)
                    }
                }

                Section {
                    Button(action: toggleVPN) {
                        HStack {
                            Image(systemName: isConnecting ? "clock" : (vpnManager.isConnected ? "stop.fill" : "play.fill"))
                            Text(isConnecting ? "连接中..." : (vpnManager.isConnected ? "断开 VPN" : "连接 VPN"))
                        }
                        .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .disabled(isConnecting)
                    .tint(vpnManager.isConnected ? .red : .blue)

                    HStack {
                        Text("状态")
                        Spacer()
                        Text(statusText)
                            .foregroundColor(statusColor)
                            .multilineTextAlignment(.trailing)
                            .font(.caption)
                    }
                }
            }
            .navigationTitle("VPN 客户端 - iOS")
            .onAppear {
                setupNotifications()
                vpnManager.load { error in
                    if let error = error {
                        statusText = "加载配置失败: \(error.localizedDescription)"
                    } else {
                        updateStatus()
                    }
                }
            }
        }
    }

    private var statusColor: Color {
        switch vpnManager.status {
        case .connected: return .green
        case .connecting, .reasserting: return .orange
        case .disconnecting: return .orange
        case .disconnected: return .gray
        case .invalid: return .red
        @unknown default: return .gray
        }
    }

    private func toggleVPN() {
        if vpnManager.isConnected {
            vpnManager.disconnect()
            statusText = "正在断开..."
        } else {
            connectVPN()
        }
    }

    private func connectVPN() {
        guard let portNum = Int(port), portNum > 0, portNum < 65536 else {
            statusText = "端口无效"
            return
        }
        isConnecting = true
        statusText = "正在配置..."

        do {
            try vpnManager.configure(server: server, port: portNum)
            vpnManager.save { [weak self] error in
                guard let self = self else { return }
                if let error = error {
                    self.statusText = "保存配置失败: \(error.localizedDescription)"
                    self.isConnecting = false
                    return
                }
                self.vpnManager.connect { [weak self] error in
                    guard let self = self else { return }
                    self.isConnecting = false
                    if let error = error {
                        self.statusText = "连接失败: \(error.localizedDescription)"
                    } else {
                        self.statusText = "正在连接..."
                    }
                }
            }
        } catch {
            self.statusText = "配置失败: \(error.localizedDescription)"
            self.isConnecting = false
        }
    }

    private func setupNotifications() {
        NotificationCenter.default.addObserver(
            forName: NSNotification.Name.NEVPNStatusDidChange,
            object: vpnManager.manager.connection,
            queue: .main
        ) { [weak self] _ in
            self?.updateStatus()
        }
    }

    private func updateStatus() {
        switch vpnManager.status {
        case .connected:
            statusText = "已连接"
        case .connecting:
            statusText = "正在连接..."
        case .disconnected:
            statusText = "未连接"
        case .disconnecting:
            statusText = "正在断开..."
        case .invalid:
            statusText = "配置无效"
        case .reasserting:
            statusText = "正在重新连接..."
        @unknown default:
            statusText = "未知状态"
        }
    }
}

#Preview {
    ContentView()
}
