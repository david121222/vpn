import Foundation
import NetworkExtension

/// 封装 NEVPNManager，负责加载/保存个人 VPN 配置并启动/停止隧道。
final class VPNManager: NSObject {
    static let shared = VPNManager()
    private let manager = NEVPNManager.shared()

    /// 当前是否已连接
    var isConnected: Bool {
        manager.connection.status == .connected
    }

    /// 当前 VPN 连接状态
    var status: NEVPNStatus {
        manager.connection.status
    }

    /// 加载已保存的个人 VPN 配置
    func load(completion: @escaping (Error?) -> Void) {
        manager.loadFromPreferences { error in
            completion(error)
        }
    }

    /// 将当前配置保存到系统偏好设置
    func save(completion: @escaping (Error?) -> Void) {
        manager.saveToPreferences { error in
            completion(error)
        }
    }

    /// 配置个人 VPN（Packet Tunnel Provider）
    /// - Parameters:
    ///   - server: 服务器地址
    ///   - port: 服务器端口
    func configure(server: String, port: Int) throws {
        let proto = NETunnelProviderProtocol()
        proto.providerBundleIdentifier = "com.vpn.ios.PacketTunnelExtension"
        proto.serverAddress = server
        proto.port = NSNumber(value: port)
        proto.providerConfiguration = [
            "server": server,
            "port": port
        ] as [String: Any]

        manager.protocolConfiguration = proto
        manager.localizedDescription = "VPN Client"
        manager.isEnabled = true
    }

    /// 启动 VPN 连接
    func connect(completion: @escaping (Error?) -> Void) {
        do {
            try manager.connection.startVPN()
            completion(nil)
        } catch {
            completion(error)
        }
    }

    /// 断开 VPN 连接
    func disconnect() {
        manager.connection.stopVPN()
    }
}
