# Changelog

All notable changes to this project will be documented in this file.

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
