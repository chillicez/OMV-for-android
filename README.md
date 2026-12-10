# OMV Mobile Wrapper (Android)

[中文说明](#中文说明) | [English](#english)

---

## 中文说明

### 项目简介
这是一个**非官方的个人实验性项目（与 OpenMediaVault 官方没有任何关联）**，面向 **OpenMediaVault 8 (OMV 8)** 的轻量级 Android 客户端。本质上它只是一个 **Mobile WebUI 的浏览器套壳（Wrapper）**，旨在解决手机浏览器每次打开都需要重新输入账号密码的问题，并在保留原版 WebUI 全部界面的基础上，针对移动端体验做了少量适配优化。

### 主要特性
1. **纯粹的 Mobile WebUI Wrapper**：完整呈现 OMV 原生移动端界面，无多余原生重构页面，保持与 WebUI 一致的操作习惯。
2. **后台自动登录与多服务器 / 多账户切换**：
   - 支持配置多台 OMV 服务器及每台服务器下的多个账户，密码结合 Android Keystore 与 AES-256-GCM 加密保存在本地。
   - 在左侧导航栏底部固定添加“服务器 / 账户”入口，可随时快速切换不同的 NAS 服务器或账户。
3. **移动端交互优化**：
   - **修复通知侧边栏过宽问题**：原版 OMV Mobile WebUI 右侧通知栏在手机竖屏下几乎占满全屏，极难点击外部区域收起；本应用将其宽度限制为最大 `80vw`，确保至少留出屏幕左侧 1/5 的空白区域以便轻松点击关闭。
   - 优化了左侧导航栏弹出动画的流畅度，并分离了父级菜单“文字跳转页面”与“右侧箭头展开子菜单”的点击逻辑。
4. **错误页下拉恢复（v0.2）**：在 `503` / `404` 错误页面下拉刷新时，自动回退至出错前的正常页面或仪表盘主页，并在需要时自动重新登录。
5. **远程唤醒（Wake-on-LAN，v0.3）**：支持为服务器配置 MAC 地址与子网掩码，在无法登录时提供一键发送唤醒包并自动重试登录。

### 构建与已知限制
- **构建方式**：使用 Android Studio 打开项目并同步 Gradle 依赖即可编译安装（APK / Debug / Release）。
- **测试范围说明**：目前重点验证了移动端 WebUI 展示、自动登录、多服务器/多账户切换及上述交互修复；文件下载、外部链接打开、长时间后台保活等场景尚未全面测试。

### 免责声明与安全提示
1. **纯粹个人自用**：本项目为作者个人日常管理自家 OMV 8 NAS 的实验性工具，也不提供技术支持或功能承诺（代码与功能仅供参考，不代表官方客户端）。
2. **网络安全警告**：**尚未测试 HTTPS 连接（含自签名证书）的安全性与可靠性，请勿在公网环境下使用本应用**，仅建议在可信的局域网（LAN）或内网 VPN 环境中使用。
3. **操作风险警告**：**强烈建议仅使用本应用查看服务器状态与系统监控信息。请勿通过本应用执行任何高风险或不可逆的实体操作**（即便配置了自动登录，涉及变更的操作也建议在桌面端或终端确认后执行），包括但不限于：
   - 磁盘分区、格式化、挂载/卸载、RAID/ZFS 阵列变更等磁盘与存储操作；
   - 共享文件夹创建/删除、文件权限修改等文件管理操作；
   - 防火墙规则、网卡配置、DNS/路由等网络拓扑修改；
   - 系统关机、重启、服务启停或系统级配置变更。
4. **责任免除**：因使用本应用或执行上述任何操作所导致的数据丢失、服务中断、设备损坏或其他任何后果，作者均不承担任何责任。
5. **开源协议**：本项目代码遵从 [MIT License](LICENSE) 开源协议。

---

## English

### Overview
An **unofficial, personal experimental project (not affiliated with or endorsed by OpenMediaVault)** providing a lightweight Android client for **OpenMediaVault 8 (OMV 8)**. At its core, this app is simply a **Mobile WebUI wrapper** designed to eliminate the need to re-enter credentials every time you open OMV on a mobile browser, while adding a few targeted usability improvements for mobile screens.

### Features
1. **Pure Mobile WebUI Wrapper**: Renders the original OMV mobile web interface as-is without reimplementing native management screens.
2. **Auto-Login & Multi-Server / Multi-Account Switching**:
   - Store multiple OMV servers and multiple user accounts per server, with passwords encrypted locally using AES-256-GCM backed by Android Keystore.
   - Adds a pinned **Server / Account** item at the bottom of the left navigation drawer for quick switching between NAS servers and accounts.
3. **Mobile UX Fixes**:
   - **Fixed oversized notification drawer**: The stock OMV mobile notification bar is too wide on portrait phones, making it difficult to tap outside to dismiss. This wrapper caps its width at `80vw`, leaving at least 20% of the screen width on the left for easy dismissal.
   - Improved left drawer opening animation smoothness and separated parent menu text navigation from the right chevron submenu toggle.
4. **Error Page Recovery (v0.2)**: Pulling to refresh on `503` / `404` error pages automatically recovers to the last valid page (or dashboard) and re-authenticates if needed.
5. **Wake-on-LAN Support (v0.3)**: Optional MAC address and subnet mask configuration per server, allowing one-tap remote wake and automatic login retry when the server is unreachable.

### Build & Known Limitations
- **Build**: Open the project in Android Studio, sync Gradle, and build/install onto your Android device.
- **Scope & Limitations**: Testing has focused on OMV 8 mobile WebUI rendering, auto-login, multi-server/account switching, and the UI fixes above. Edge cases such as file downloads, external links, HTTPS/self-signed certificates, and long-term background behavior have not been thoroughly tested.

### Disclaimer & Security Notice
1. **Personal Use Only**: This is an experimental tool built for the author's own daily management of a home OMV 8 NAS, provided without technical support or feature guarantees (for reference only, not an official OpenMediaVault client).
2. **Network Security**: **The security and reliability of HTTPS connections (including self-signed certificates) have NOT been thoroughly tested. Do NOT use this app over the public internet.** It is intended strictly for trusted local area networks (LAN) or private VPNs.
3. **Operational Risk**: **It is strongly recommended to use this app ONLY for viewing server status and monitoring information. Do NOT perform any high-risk or irreversible operations through this app**, including but not limited to:
   - Disk and storage operations (partitioning, formatting, mounting/unmounting, RAID/ZFS array changes);
   - File system or shared folder operations (creating/deleting shares, modifying ACLs or permissions);
   - Network topology changes (firewall rules, interface configuration, DNS, or routing);
   - System power actions (shutdown, reboot), service toggling, or critical system configuration changes.
4. **No Liability**: The author assumes no responsibility or liability for any data loss, service disruption, hardware damage, or other consequences resulting from the use of this app.
5. **License**: This project is licensed under the [MIT License](LICENSE).