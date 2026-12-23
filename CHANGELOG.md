# Changelog

All notable changes to this project will be documented in this file.

## v0.5.0 (2026-12-23)
- **新增 OpenWrt（Argon 主题）支持**：
  - 服务器配置页新增服务器类型切换（`OMV` / `OpenWrt`），仅 `OMV` 显示远程唤醒（WoL）配置项，并支持 OpenWrt LuCI 测试登录。
  - 移植 OpenWrt Argon 主题侧边栏注入样式与底部固定“切换服务器 / 账户”入口，切换面板支持直接点击服务器名称快速切换。
  - 支持 OpenWrt 自动登录、会话过期/登出处理与内部滚动容器下拉刷新防误触。
- **全面代码审计修复与稳定性优化**：
  - 修复 OpenWrt 自动登录节流与 403 误判问题，改用 `document-start` 注入并节流 `MutationObserver`。
  - 增加 `main.*.js` 缓存响应校验与原子/防竞争写入；旧版 WebView `LegacyBridge` 增加随机 token 校验；统一 URL 与 origin 规范化。
  - 修复编辑页旋转屏幕丢失账户列表与软键盘遮挡问题；将 `CookieManager.flush()` 与 Keystore 加解密移至后台线程；增强配置解析容错、下载空流检查及外部 scheme 白名单。
- **Added OpenWrt (Argon theme) Support & Security/Stability Fixes**:
  - Added `OMV` / `OpenWrt` server type selector (WoL options shown only for OMV) with LuCI login testing, Argon sidebar footer injection, one-tap server switching, and inner scroll-container pull-to-refresh detection.
  - Addressed audit findings: fixed OpenWrt auto-login retry throttling and 403 misdetection, added `document-start` injection with debounced `MutationObserver`, validated and locked `main.*.js` caching, secured `LegacyBridge` with per-session tokens, normalized URL/origin matching, preserved accounts on rotation, added IME insets, moved IO/Keystore work off the main thread, and hardened config parsing, download error handling, and external URL scheme allowlisting.

## v0.4.1 (2026-12-15)
- **openmediavault 8.9.0-1 WebUI 适配**（浅色侧边栏配色与搜索框自动聚焦优化），并优化远程唤醒倒计时显示。
- **Adapted for openmediavault 8.9.0-1 WebUI** (light sidebar styling & search input autofocus fix), and added per-second countdown for Wake-on-LAN waiting.

## v0.4 (2026-12-10)
- **代码和性能优化**
- **Code and performance optimizations**

## v0.3.1 (2026-12-10)
- **服务器配置页面 UI 小幅度调整**
- **Minor UI adjustments to the server configuration screen**

## v0.3 (2026-12-10)
- **新增远程唤醒（Wake-on-LAN）功能**：
  - 在新增与编辑服务器页面提供可选的 **MAC 地址** 与 **子网掩码** 配置项（用于远程唤醒）；仅填写其中一项时保存会提醒信息不完整，两项均正确填写时激活该服务器的远程唤醒功能。
  - 当出现无法登录页面且当前服务器已激活远程唤醒功能时，显示与“切换服务器 / 账户”同等尺寸的 **尝试远程唤醒** 按钮。
  - 点击后根据服务器 IP 与子网掩码计算定向广播地址，连续发送 5 个魔术唤醒包（端口 `9`、`TTL=64`、间隔 `1ms`），发送完成后等待 20 秒自动重新尝试登录，并进入之前保存的页面 URL 或 `/#/dashboard` 主页。
- **Added Wake-on-LAN (WoL) Support**:
  - Added optional **MAC Address** and **Subnet Mask** fields to the Add/Edit Server screen (with an incomplete-configuration warning if only one field is filled; WoL is activated only when both are configured).
  - Displays a **Try Wake-on-LAN** button (matching the size of the Switch Server / Account button) on the login failure screen when WoL is enabled for the server.
  - Sends 5 magic packets (UDP port `9`, `TTL=64`, `1ms` interval) to the calculated broadcast address, then waits 20 seconds before automatically retrying login and restoring the last valid route (or `/#/dashboard`).

## v0.2 (2026-12-09)
- **503 / 404 错误页下拉刷新恢复机制**：
  - 持续记录进入错误页前的最后一次正常页面路由（自动排除 `/503`、`/404`、`/login` 等异常/特殊页面）。
  - 在 `/#/503` 或 `/#/404` 页面下拉刷新时，优先回退并重新加载出错前的正常页面；若无记录则回退到 `/#/dashboard`。
  - 若回退刷新后因会话失效触发跳转至 `/#/login`，自动在后台完成重新登录并回到目标页面。
- **Pull-to-Refresh Recovery on 503 / 404 Error Pages**:
  - Tracks the last valid non-error route before encountering `/#/503` or `/#/404`.
  - Pulling to refresh on a `503` or `404` page navigates back to the last valid route (or `/#/dashboard` if unavailable) instead of reloading the error page.
  - Automatically re-authenticates and restores the target page if the session has expired.

## v0.1 (2026-12-09)
- 初始版本：OMV 8 Mobile WebUI Android Wrapper。
- 支持后台静默自动登录、多服务器/多账户切换与本地 AES-256-GCM 加密存储。
- 修正右侧通知侧边栏过宽问题、优化左侧菜单弹出流畅度与父级菜单点击逻辑、支持主页面下拉刷新。
