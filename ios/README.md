# iOS VPN 客户端

本目录包含 iOS 端 VPN 客户端的完整实现，与现有 Android/Java 客户端功能对齐。

## 项目结构

```
ios/
├── VPNClient/                    # 主应用（SwiftUI）
│   ├── App.swift                 # App 入口
│   ├── ContentView.swift         # 主界面：服务器配置、连接/断开、状态显示
│   ├── VPNManager.swift          # NEVPNManager 封装：加载/保存配置、启动/停止 VPN
│   ├── Info.plist
│   └── VPNClient.entitlements
├── PacketTunnelExtension/        # 系统扩展：虚拟网卡（TUN）
│   ├── PacketTunnelProvider.swift# NEPacketTunnelProvider：读写 IP 包，TLS 隧道转发
│   ├── Info.plist
│   └── PacketTunnelExtension.entitlements
└── README.md
```

## 实现原理

1. **主应用 (`VPNClient`)**：使用 `NEVPNManager` 加载/保存个人 VPN 配置（`NETunnelProviderProtocol`），通过 `startVPN()` / `stopVPN()` 启动或停止隧道。
2. **扩展 (`PacketTunnelExtension`)**：`NEPacketTunnelProvider` 子类，创建虚拟网卡（`10.0.0.2/24`，默认路由 `0.0.0.0/0`，DNS `8.8.8.8`），读取虚拟网卡上的 IP 包，通过 TLS 连接发送到 VPN 服务器；同时从服务器接收响应并写回虚拟网卡。
3. **帧协议**：与现有 Android 客户端兼容——`4 字节大端长度头 + 原始 IP 包数据`，整个连接走 TLS（对应 Java 客户端的 SSL 隧道）。

## 在 Xcode 中构建

1. 打开 Xcode，创建新项目：`App` (SwiftUI, Swift, Interface: Storyboard 或 SwiftUI 均可)。
2. 设置 `Bundle Identifier` 为 `com.vpn.ios`。
3. 将 `ios/VPNClient/` 下的 `App.swift`、`ContentView.swift`、`VPNManager.swift` 拖入主 Target。
4. 将 `ios/VPNClient/Info.plist` 设置为主 Target 的 Info.plist。
5. 将 `ios/VPNClient/VPNClient.entitlements` 设置为主 Target 的 Code Signing Entitlements。
6. 新建 Target：`Network Extension` → 选择 `Packet Tunnel Provider`，产物名称为 `PacketTunnelExtension`，Bundle Identifier 为 `com.vpn.ios.PacketTunnelExtension`。
7. 将 `ios/PacketTunnelExtension/` 下的文件拖入扩展 Target。
8. 将扩展 Target 的 Info.plist 和 Entitlements 分别指向对应文件。
9. 在主 Target 的 **Signing & Capabilities** 中添加：
   - `Network Extension` → `Personal VPN`
   - `App Groups` → `group.com.vpn.ios`
10. 在扩展 Target 的 **Signing & Capabilities** 中同样添加上述两项能力。
11. 确保两个 Target 使用同一个 Apple 开发者团队进行代码签名（NetworkExtension 需要付费开发者账号及相应的 Provisioning Profile）。
12. 选中真机（iOS 设备）运行。模拟器不支持 Network Extension。

## 与现有客户端的关系

- **Java 核心库** (`src/main/java/com/vpn/`)：`VpnTunnelClient`（SSL 隧道）+ `Socks5Proxy`（本地 SOCKS5 代理）。
- **Android 客户端** (`android/`)：`VpnServiceImpl` 继承 `VpnService`，建立 TUN 接口并直连服务器（4 字节长度头 + IP 包）。
- **桌面客户端** (`VpnDesktopApp`)：JavaFX 界面，使用 Java 核心库的 SOCKS5 代理模式。
- **iOS 客户端** (`ios/`)：Swift + NetworkExtension，TUN 模式 + TLS 隧道，与 Android 的 TUN 模式协议对齐。

## 注意事项

- NetworkExtension 和 Personal VPN 能力需要 Apple 付费开发者账号，且需在 [Apple Developer](https://developer.apple.com) 中为 App ID 开启 `Network Extension` 和 `VPN` 相关权限，并生成对应的 Provisioning Profile。
- 代码中 TLS 使用了 `NWConnection(to:using: .tls)`，默认信任系统根证书。如服务器使用自签证书，需在 `NWConnection` 的 `tlsOptions` 中配置 `sec_protocol_options` 以信任自签 CA。
- 当前服务器地址默认为 `23.94.207.26:443`，可在主界面修改。
