# Changelog

All notable changes to this project will be documented in this file.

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
