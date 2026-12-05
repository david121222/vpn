import Foundation
import NetworkExtension
import Network

/// Packet Tunnel Provider：创建虚拟网卡（TUN），读取 IP 包并通过 TLS 隧道转发到 VPN 服务器。
/// 与现有 Android/Java 客户端兼容：4 字节大端长度头 + 原始 IP 包数据。
final class PacketTunnelProvider: NEPacketTunnelProvider {

    private var connection: NWConnection?

    override func startTunnel(options: [String: NSObject]?, completionHandler: @escaping (Error?) -> Void) {
        // 配置虚拟网卡：10.0.0.2/24，默认路由 0.0.0.0/0，DNS 8.8.8.8
        let settings = NEPacketTunnelNetworkSettings(tunnelRemoteAddress: "10.0.0.2")
        settings.ipv4Settings = NEIPv4Settings(
            addresses: ["10.0.0.2"],
            subnetMasks: ["255.255.255.0"]
        )
        settings.ipv4Settings?.includedRoutes = [
            NEIPv4Route(destinationAddress: "0.0.0.0", subnetMask: "0.0.0.0")
        ]
        settings.dnsSettings = NEDNSSettings(servers: ["8.8.8.8"])
        settings.mtu = 1500

        setTunnelNetworkSettings(settings) { error in
            if let error = error {
                completionHandler(error)
                return
            }

            let server = self.protocolConfiguration?.serverAddress ?? "23.94.207.26"
            let port = self.protocolConfiguration?.port?.intValue ?? 443

            self.connectToServer(host: server, port: port) { error in
                if let error = error {
                    completionHandler(error)
                    return
                }
                self.startReadingPackets()
                completionHandler(nil)
            }
        }
    }

    override func stopTunnel(with reason: NEProviderStopReason, completionHandler: @escaping () -> Void) {
        self.connection?.cancel()
        self.connection = nil
        completionHandler()
    }

    override func handlePacket(_ packet: Data) {
        // 从虚拟网卡收到 IP 包，发送到服务器
        self.sendPacketToServer(packet)
    }

    // MARK: - 私有方法

    private func connectToServer(host: String, port: Int, completion: @escaping (Error?) -> Void) {
        guard let nwHost = NWEndpoint.Host(host),
              let nwPort = NWEndpoint.Port(rawValue: UInt16(port)) else {
            completion(NSError(
                domain: "PacketTunnelProvider",
                code: 2,
                userInfo: [NSLocalizedDescriptionKey: "无效的服务器地址或端口"]
            ))
            return
        }

        let endpoint = NWEndpoint.hostPort(host: nwHost, port: nwPort)
        let connection = NWConnection(to: endpoint, using: .tls)

        self.connection = connection

        connection.stateUpdateHandler = { [weak self] state in
            switch state {
            case .ready:
                completion(nil)
            case .failed(let error):
                self?.connection = nil
                completion(error)
            case .cancelled:
                break
            default:
                break
            }
        }

        connection.start(queue: .global())
        // 建立连接后开始从服务器接收数据
        self.receiveFromServer()
    }

    /// 持续从虚拟网卡读取 IP 包
    private func startReadingPackets() {
        self.packetFlow.readPackets { [weak self] packets in
            guard let self = self else { return }
            for packet in packets {
                self.sendPacketToServer(packet)
            }
            self.startReadingPackets()
        }
    }

    /// 将 IP 包封装帧头（4 字节长度）并发送到服务器
    private func sendPacketToServer(_ packet: Data) {
        var frame = Data()
        var length = UInt32(packet.count).bigEndian
        frame.append(Data(bytes: &length, count: 4))
        frame.append(packet)

        self.connection?.send(content: frame, completion: .contentProcessed { error in
            if let error = error {
                NSLog("[VPN] 发送包失败: \(error.localizedDescription)")
            }
        })
    }

    /// 持续从服务器接收数据
    private func receiveFromServer() {
        self.connection?.receive(minimumIncompleteLength: 4, maximumLength: 65535 + 4) { [weak self] content, _, _, error in
            guard let self = self else { return }
            if let error = error {
                NSLog("[VPN] 接收失败: \(error.localizedDescription)")
                return
            }
            guard let data = content, data.count >= 4 else {
                self.receiveFromServer()
                return
            }

            let length = data.withUnsafeBytes { $0.load(as: UInt32.self) }.bigEndian
            guard Int(length) > 0 && Int(length) <= 65535 else {
                self.receiveFromServer()
                return
            }

            self.receivePacketBody(length: Int(length)) { packet in
                if let packet = packet {
                    self.packetFlow.writePackets([packet], withCompletionHandler: nil)
                }
                self.receiveFromServer()
            }
        }
    }

    /// 接收指定长度的包体
    private func receivePacketBody(length: Int, completion: @escaping (Data?) -> Void) {
        self.connection?.receive(minimumIncompleteLength: length, maximumLength: length) { content, _, _, error in
            if let error = error {
                NSLog("[VPN] 接收包体失败: \(error.localizedDescription)")
                completion(nil)
                return
            }
            completion(content)
        }
    }
}
