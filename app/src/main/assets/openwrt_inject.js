/*
 * OpenWrt LuCI（Argon 主题）注入脚本。
 *  1. 检测 LuCI 登录页并通知原生层触发自动登录。
 *  2. 在左侧菜单 #mainmenu.main-left 底部固定添加“切换服务器 / 账户”项，样式匹配 Argon 主题（兼容明/暗色）。
 *  3. 同步侧边栏/弹窗状态，控制原生下拉刷新。
 */
(function () {
  'use strict';

  var CFG = __OMVAPP_CONFIG__;

  function post(msg) {
    try {
      if (window.OmvApp && typeof window.OmvApp.postMessage === 'function') {
        var payload = typeof msg === 'string' ? msg : JSON.stringify(msg);
        if (CFG.bridgeToken) { payload = 'tok:' + CFG.bridgeToken + ':' + payload; }
        window.OmvApp.postMessage(payload);
      }
    } catch (e) { /* ignore */ }
  }

  function runOnReady() {
    if (document.querySelector('input[name="luci_username"]') && document.querySelector('input[name="luci_password"]')) {
      post('openwrt:login');
      return;
    }
    if (document.body && document.body.classList.contains('logged-in')) {
      post('openwrt:loggedIn');
    }

    if (window.__owInjected) { return; }
    window.__owInjected = true;

  if (!document.getElementById('ow-acc-style')) {
    var st = document.createElement('style');
    st.id = 'ow-acc-style';
    st.textContent =
      '#mainmenu.main-left:not([style*="display: none"]):not([style*="display:none"]) {' +
      '  display: flex !important;' +
      '  flex-direction: column !important;' +
      '  overflow: hidden !important;' +
      '}' +
      '#mainmenu.main-left > .sidenav-header {' +
      '  flex: 0 0 auto !important;' +
      '}' +
      '#mainmenu.main-left > ul.nav {' +
      '  flex: 1 1 auto !important;' +
      '  min-height: 0 !important;' +
      '  overflow-y: auto !important;' +
      '  overflow-x: hidden !important;' +
      '  padding-bottom: 0.5rem !important;' +
      '}' +
      '#ow-acc-wrap {' +
      '  flex: 0 0 auto !important;' +
      '  order: 999 !important;' +
      '  width: var(--sidebar-width, 15rem) !important;' +
      '  background-color: var(--surface-raised, var(--menu-bg-color, #fff)) !important;' +
      '  border-top: 1px solid var(--border-muted, var(--border-color, #e9ecef)) !important;' +
      '  padding: 0.35rem 0 calc(0.35rem + env(safe-area-inset-bottom, 0px)) 0 !important;' +
      '  font-family: var(--font-family-sans-serif, inherit) !important;' +
      '}' +
      '#ow-acc-btn {' +
      '  display: block !important;' +
      '  position: relative !important;' +
      '  margin: 0.1rem 0.5rem !important;' +
      '  padding: 0.675rem 0.75rem 0.675rem 2.5rem !important;' +
      '  font-size: 1rem !important;' +
      '  line-height: 1.4 !important;' +
      '  font-family: var(--font-family-sans-serif, inherit) !important;' +
      '  color: var(--menu-color, #5f6368) !important;' +
      '  text-decoration: none !important;' +
      '  border-radius: var(--radius-menu, 0.375rem) !important;' +
      '  cursor: pointer !important;' +
      '  user-select: none !important;' +
      '  white-space: nowrap !important;' +
      '  overflow: hidden !important;' +
      '  text-overflow: ellipsis !important;' +
      '  transition: background-color 0.15s ease, color 0.15s ease !important;' +
      '}' +
      '#ow-acc-btn:active, #ow-acc-btn:hover {' +
      '  color: var(--accent-text, #fff) !important;' +
      '  background: var(--primary, #5e72e4) !important;' +
      '}' +
      '#ow-acc-btn .ow-acc-icon {' +
      '  pointer-events: none !important;' +
      '  position: absolute !important;' +
      '  left: 0.8rem !important;' +
      '  top: 50% !important;' +
      '  width: 1rem !important;' +
      '  height: 1rem !important;' +
      '  margin-top: -0.5rem !important;' +
      '  color: var(--link-color, var(--primary, #5e72e4)) !important;' +
      '  background-color: currentColor !important;' +
      '  -webkit-mask: url("/luci-static/argon/icon/user.svg") center / contain no-repeat !important;' +
      '  mask: url("/luci-static/argon/icon/user.svg") center / contain no-repeat !important;' +
      '}' +
      '#ow-acc-btn:active .ow-acc-icon, #ow-acc-btn:hover .ow-acc-icon {' +
      '  color: var(--accent-text, #fff) !important;' +
      '}';
    document.head.appendChild(st);
  }

  var footerWrap = null;
  var footerTimer = null;

  function ensureFooter() {
    footerTimer = null;
    var menu = document.querySelector('#mainmenu.main-left') ||
               document.querySelector('#mainmenu') ||
               document.querySelector('.main-left');
    if (!menu) { return; }
    if (!footerWrap || !footerWrap.isConnected) {
      var existing = document.getElementById('ow-acc-wrap');
      if (existing) {
        footerWrap = existing;
      } else {
        footerWrap = document.createElement('div');
        footerWrap.id = 'ow-acc-wrap';
        var a = document.createElement('a');
        a.id = 'ow-acc-btn';
        a.href = '#';
        a.innerHTML = '<span class="ow-acc-icon" aria-hidden="true"></span><span class="ow-acc-label"></span>';
        a.querySelector('.ow-acc-label').textContent = CFG.menuTitle || '切换服务器 / 账户';
        a.onclick = function (e) {
          e.preventDefault();
          e.stopPropagation();
          var toggle = document.querySelector('.showSide.active');
          if (toggle) { toggle.click(); }
          post('openSwitcher');
        };
        footerWrap.appendChild(a);
        menu.appendChild(footerWrap);
        return;
      }
    }
    if (menu.lastElementChild !== footerWrap) {
      menu.appendChild(footerWrap);
    }
  }

  function scheduleEnsureFooter() {
    if (footerWrap && footerWrap.isConnected && footerWrap.parentElement && footerWrap.parentElement.lastElementChild === footerWrap) {
      return;
    }
    if (footerTimer) { return; }
    footerTimer = setTimeout(ensureFooter, 100);
  }

  var lastPtr = null;
  var scrollPending = false;

  function hasScrolledAncestor(el) {
    var cur = el;
    while (cur && cur !== document.documentElement) {
      if (cur.scrollTop && cur.scrollTop > 1) { return true; }
      cur = cur.parentElement;
    }
    return false;
  }

  function isAnyMainScrolled() {
    if (window.scrollY > 1) { return true; }
    if (document.documentElement && document.documentElement.scrollTop > 1) { return true; }
    if (document.body && document.body.scrollTop > 1) { return true; }
    var containers = document.querySelectorAll('.main-right, .main, .container');
    for (var i = 0; i < containers.length; i++) {
      if (containers[i].scrollTop > 1) { return true; }
    }
    return false;
  }

  function updatePtr(touchTarget) {
    var menuOpen = !!document.querySelector('.showSide.active, #mainmenu.main-left.active');
    var ok = true;
    if (menuOpen) {
      ok = false;
    } else if (touchTarget && touchTarget.closest && touchTarget.closest('#mainmenu, .main-left, .modal')) {
      ok = false;
    } else if (isAnyMainScrolled()) {
      ok = false;
    } else if (touchTarget && hasScrolledAncestor(touchTarget)) {
      ok = false;
    }
    if (ok !== lastPtr) {
      lastPtr = ok;
      post('ptr:' + (ok ? '1' : '0'));
    }
  }

  var lastColor = null;
  function reportTheme() {
    if (!document.body) { return; }
    var header = document.querySelector('header .fill, header, .main-right');
    var bodyColor = getComputedStyle(document.body).backgroundColor;
    var top = header ? getComputedStyle(header).backgroundColor : bodyColor;
    if (!top || top === 'rgba(0, 0, 0, 0)' || top === 'transparent') { top = bodyColor; }
    if (!top || top === 'rgba(0, 0, 0, 0)' || top === 'transparent') { return; }
    var c = top + '|' + bodyColor;
    if (c !== lastColor) {
      lastColor = c;
      post('theme:' + c);
    }
  }

  window.addEventListener('scroll', function () {
    if (scrollPending) { return; }
    scrollPending = true;
    (window.requestAnimationFrame || setTimeout)(function () {
      scrollPending = false;
      updatePtr(null);
    });
  }, { capture: true, passive: true });
  window.addEventListener('touchstart', function (ev) { updatePtr(ev.target); }, { capture: true, passive: true });
  window.addEventListener('click', function () { setTimeout(function () { updatePtr(null); }, 120); }, { passive: true });

  ensureFooter();
  updatePtr(null);
  reportTheme();
  new MutationObserver(scheduleEnsureFooter).observe(document.documentElement, { childList: true, subtree: true });
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', runOnReady);
  } else {
    runOnReady();
  }
})();
