/*
 * OMV App 注入脚本（在每个页面的 document-start 时执行，仅对当前服务器的 origin 生效）。
 *
 * 作用：
 *  1. 把 App 在原生层完成登录后得到的会话信息写入 sessionStorage，
 *     使 OMV Workbench（Angular）直接认为已经登录，从而跳过登录页。
 *  2. 监听 Session.logout 请求，区分“用户主动退出”与“超时自动退出”，通知原生层。
 *  3. 在 WebUI 左侧导航菜单底部固定添加一项“服务器 / 账户”，点击后打开原生的切换面板。
 *  4. 优化侧边栏弹出动画性能（GPU 合成层 + 避免动画期间触发同步重排）。
 *  5. 区分侧边栏父级菜单的点击区域：点文字收起侧边栏并进入主页面；点右侧 > 箭头仅展开/收起子菜单。
 *  6. 实时同步主页面滚动位置与侧边栏开关状态，控制原生下拉刷新（仅在主页面顶部启用）。
 *  7. 同步顶栏颜色到原生状态栏，并接管 blob: 文件下载。
 *
 * __OMVAPP_CONFIG__ 会被原生代码替换为 JSON 配置对象。
 */
(function () {
  'use strict';
  if (window.__omvAppInjected) { return; }
  window.__omvAppInjected = true;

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

  // ---------------------------------------------------------------- 1. 会话
  try {
    if (CFG.username && sessionStorage.getItem('__omvapp_token') !== CFG.token) {
      sessionStorage.setItem('username', CFG.username);
      sessionStorage.setItem('permissions', CFG.permissions);
      sessionStorage.setItem('__omvapp_token', CFG.token);
    }
  } catch (e) { /* ignore */ }

  // ---------------------------------------------------------------- 2. 退出检测
  var lastUserInput = 0;
  ['pointerdown', 'touchstart', 'mousedown', 'keydown', 'click'].forEach(function (t) {
    window.addEventListener(t, function () { lastUserInput = Date.now(); }, { capture: true, passive: true });
  });

  function checkBody(body) {
    if (typeof body !== 'string') { return; }
    if (body.indexOf('"Session"') === -1 || body.indexOf('"logout"') === -1) { return; }
    try {
      var o = JSON.parse(body);
      if (o && o.service === 'Session' && o.method === 'logout') {
        var byUser = (Date.now() - lastUserInput) < 3000;
        post(byUser ? 'logout:user' : 'logout:auto');
      }
    } catch (e) { /* ignore */ }
  }

  try {
    var origSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.send = function (body) {
      checkBody(body);
      return origSend.apply(this, arguments);
    };
  } catch (e) { /* ignore */ }

  try {
    if (window.fetch) {
      var origFetch = window.fetch;
      window.fetch = function (input, init) {
        if (init && init.body) { checkBody(init.body); }
        return origFetch.apply(this, arguments);
      };
    }
  } catch (e) { /* ignore */ }

  // ---------------------------------------------------------------- 3. 菜单项 & 侧边栏性能优化
  var ITEM_ID = 'omvapp-account-item';
  var STYLE_ID = 'omvapp-style';
  // Material Design Icons: account-switch
  var ICON_PATH = 'M16,9C22,9 22,13 22,13V15H16V13C16,13 16,11.31 14.85,9.8C15.72,9.3 16.59,9 16,9M8,9C14,9 14,13 14,13V15H2V13C2,13 2,9 8,9M8,1C9.66,1 11,2.34 11,4C11,5.66 9.66,7 8,7C6.34,7 5,5.66 5,4C5,2.34 6.34,1 8,1M16,1C17.66,1 19,2.34 19,4C19,5.66 17.66,7 16,7C14.34,7 13,5.66 13,4C13,2.34 14.34,1 16,1M8,17V19H16V17L19,20L16,23V21H8V23L5,20L8,17Z';

  function ensureStyle() {
    if (document.getElementById(STYLE_ID)) { return; }
    var css = '' +
      /* 1. 侧边栏性能优化：
       *    - 保持关闭态侧边栏 visibility:visible（移出屏外 + pointer-events:none），
       *      避免关闭时 GPU 纹理被回收、再次弹出时重新光栅化整棵菜单树导致首帧顿卡；
       *    - 用纯 GPU 合成的 opacity 过渡替代 Angular Material 默认的 background-color 过渡；
       *    - 简化三层大半径 box-shadow 降低移动端光栅化开销。 */
      'mat-sidenav.mat-drawer{' +
        'display:block!important;' +
        'visibility:visible!important;' +
        'will-change:transform;' +
        'backface-visibility:hidden;-webkit-backface-visibility:hidden;' +
        'contain:layout style;' +
        'transition:transform 240ms cubic-bezier(0.2,0,0,1)!important;' +
      '}' +
      'mat-sidenav.mat-drawer:not(.mat-drawer-opened){' +
        'pointer-events:none!important;' +
        'box-shadow:none!important;' +
      '}' +
      'mat-sidenav.mat-drawer:not(.mat-drawer-end):not(.mat-drawer-opened){' +
        'transform:translate3d(-100%,0,0)!important;' +
      '}' +
      'mat-sidenav.mat-drawer.mat-drawer-end:not(.mat-drawer-opened){' +
        'transform:translate3d(100%,0,0)!important;' +
      '}' +
      'mat-sidenav.mat-drawer.mat-drawer-opened{' +
        'pointer-events:auto!important;' +
        'transform:translate3d(0,0,0)!important;' +
        'box-shadow:0 4px 12px rgba(0,0,0,.28)!important;' +
      '}' +
      '.mat-drawer-backdrop{' +
        'background-color:rgba(0,0,0,.52)!important;' +
        'opacity:0!important;' +
        'pointer-events:none!important;' +
        'will-change:opacity;' +
        'transition:opacity 220ms cubic-bezier(0.2,0,0,1)!important;' +
      '}' +
      '.mat-drawer-backdrop.mat-drawer-shown{' +
        'visibility:visible!important;' +
        'opacity:1!important;' +
        'pointer-events:auto!important;' +
      '}' +
      /* 2. 右侧通知边侧栏宽度限制：最多占屏幕 80%，至少留出 20%（> 1/6）主界面区域便于点击收起 */
      'mat-sidenav.mat-drawer-end,mat-sidenav[position="end"]{' +
        'width:min(21.875rem,80vw)!important;' +
        'max-width:80vw!important;' +
      '}' +
      '.omv-notification-bar{' +
        'min-width:0!important;max-width:100%!important;width:100%!important;box-sizing:border-box!important;' +
      '}' +
      '.omv-notification-bar .list-item-message{' +
        'max-width:100%!important;' +
      '}' +
      /* 3. 左侧导航栏底部固定“服务器 / 账户”项（适配新版浅色侧边栏，同步支持深色主题） */
      '.omvapp-sidenav-inner{display:flex!important;flex-direction:column!important;height:100%!important;overflow:hidden!important;}' +
      '.omvapp-sidenav-inner>omv-navigation-bar{display:block;flex:1 1 auto;min-height:0;overflow-y:auto;overflow-x:hidden;-webkit-overflow-scrolling:touch;}' +
      '#' + ITEM_ID + '{flex:0 0 auto;display:flex;align-items:center;gap:16px;box-sizing:border-box;' +
        'min-height:56px;padding:10px 16px;cursor:pointer;user-select:none;-webkit-tap-highlight-color:transparent;' +
        'border-top:2px solid #5dacdf;background:inherit;color:#171c1f;' +
        'font-family:inherit;font-size:16px;font-weight:400;line-height:24px;}' +
      '#' + ITEM_ID + ':active{background-color:rgba(93,172,223,.18);}' +
      '#' + ITEM_ID + ' svg{width:24px;height:24px;flex:0 0 24px;fill:#41474e;}' +
      '#' + ITEM_ID + ' .omvapp-texts{display:flex;flex-direction:column;min-width:0;}' +
      '#' + ITEM_ID + ' .omvapp-title{font-family:inherit;font-size:16px;font-weight:400;line-height:24px;color:inherit;}' +
      '#' + ITEM_ID + ' .omvapp-sub{font-family:inherit;font-size:12px;font-weight:400;line-height:16px;opacity:.68;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}' +
      '.omv-dark-theme #' + ITEM_ID + '{color:rgba(255,255,255,.87);}' +
      '.omv-dark-theme #' + ITEM_ID + ' svg{fill:rgba(255,255,255,.87);}' +
      '.omv-dark-theme #' + ITEM_ID + ':active{background-color:rgba(255,255,255,.12);}';
    var st = document.createElement('style');
    st.id = STYLE_ID;
    st.textContent = css;
    (document.head || document.documentElement).appendChild(st);
  }

  function closeSidenav() {
    var backdrop = document.querySelector('.mat-drawer-backdrop.mat-drawer-shown');
    if (backdrop) { backdrop.click(); }
  }

  var drawerObserver = null;
  var observedDrawers = [];
  var menuItemEl = null;
  var lastSearchTouch = 0;

  /* 禁止打开侧边栏时自动把焦点放到搜索框（避免弹出输入法遮挡下方菜单），用户手动点击搜索框时仍可正常输入 */
  function disableSearchAutoFocus(nav) {
    if (!nav) { return; }
    var inputs = nav.querySelectorAll('input');
    for (var i = 0; i < inputs.length; i++) {
      if (inputs[i].getAttribute('tabindex') !== '-1') {
        inputs[i].setAttribute('tabindex', '-1');
      }
    }
  }

  function blurNavInputIfAuto() {
    var ae = document.activeElement;
    if (!ae || ae.tagName !== 'INPUT') { return; }
    if (ae.closest && ae.closest('omv-navigation-bar') && (Date.now() - lastSearchTouch) > 500) {
      ae.blur();
    }
  }

  ['pointerdown', 'touchstart', 'mousedown'].forEach(function (t) {
    document.addEventListener(t, function (ev) {
      var el = ev.target;
      if (el && el.closest && el.closest('omv-navigation-bar .search')) {
        lastSearchTouch = Date.now();
      }
    }, { capture: true, passive: true });
  });

  document.addEventListener('focusin', function (ev) {
    var el = ev.target;
    if (el && el.tagName === 'INPUT' && el.closest && el.closest('omv-navigation-bar')) {
      if ((Date.now() - lastSearchTouch) > 500) {
        el.blur();
      }
    }
  }, true);

  function watchDrawers() {
    var drawers = document.querySelectorAll('mat-sidenav');
    if (!drawers.length) { return; }
    if (drawers.length === observedDrawers.length) {
      var same = true;
      for (var i = 0; i < drawers.length; i++) {
        if (drawers[i] !== observedDrawers[i]) { same = false; break; }
      }
      if (same) { return; }
    }
    observedDrawers = Array.prototype.slice.call(drawers);
    if (drawerObserver) { drawerObserver.disconnect(); }
    try {
      drawerObserver = new MutationObserver(function () {
        updatePtr(null);
        blurNavInputIfAuto();
      });
      for (var j = 0; j < observedDrawers.length; j++) {
        drawerObserver.observe(observedDrawers[j], { attributes: true, attributeFilter: ['class'] });
      }
    } catch (e) { /* ignore */ }
  }

  function ensureMenuItem() {
    ensureStyle();
    var nav = document.querySelector('omv-navigation-bar');
    if (nav) { disableSearchAutoFocus(nav); }
    if (menuItemEl && menuItemEl.isConnected) { return true; }
    var existing = document.getElementById(ITEM_ID);
    if (existing) {
      menuItemEl = existing;
      watchDrawers();
      return true;
    }
    if (!nav) { return false; }
    var inner = nav.parentElement;
    if (!inner) { return false; }
    inner.classList.add('omvapp-sidenav-inner');
    watchDrawers();

    var item = document.createElement('div');
    item.id = ITEM_ID;
    item.setAttribute('role', 'button');
    item.setAttribute('tabindex', '0');
    item.innerHTML =
      '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="' + ICON_PATH + '"></path></svg>' +
      '<div class="omvapp-texts"><span class="omvapp-title"></span><span class="omvapp-sub"></span></div>';
    item.querySelector('.omvapp-title').textContent = CFG.menuTitle || 'Server / Account';
    item.querySelector('.omvapp-sub').textContent = CFG.menuSubtitle || '';
    item.addEventListener('click', function (ev) {
      ev.preventDefault();
      ev.stopPropagation();
      closeSidenav();
      post('openSwitcher');
    });
    inner.appendChild(item);
    menuItemEl = item;
    return true;
  }

  // ---------------------------------------------------------------- 4. 侧边栏父级菜单点击分离
  // 配合原生层对 main.*.js 中 omv-navigation-bar-list-item.onClick 的轻量补丁：
  //  - 点击右侧 > / v 箭头区域：设置 __omvClickArrow=true，仅展开/收起子菜单，不跳转、不关闭侧边栏；
  //  - 点击左侧文字/图标区域：设置 __omvClickText=true，仅跳转主页面并关闭侧边栏，不展开子菜单。
  var textFlagTimer = null;
  document.addEventListener('click', function (ev) {
    var target = ev.target;
    if (!target || !target.closest) { return; }
    var li = target.closest('omv-navigation-bar-list-item > mat-list-item');
    if (!li) { return; }
    var chevron = li.querySelector('mat-icon[data-mat-icon-name="chevron-right"], mat-icon[data-mat-icon-name="chevron-down"]');
    if (!chevron) {
      window.__omvClickArrow = false;
      window.__omvClickText = false;
      return;
    }
    var cRect = chevron.getBoundingClientRect();
    // 给右侧箭头留出足够宽的点击热区（箭头左侧扩展 20px 直至条目右边缘）
    var hitArrow = (ev.clientX >= cRect.left - 20);
    if (hitArrow) {
      window.__omvClickArrow = true;
      window.__omvClickText = false;
      setTimeout(function () { window.__omvClickArrow = false; }, 0);
    } else {
      window.__omvClickArrow = false;
      window.__omvClickText = true;
      if (textFlagTimer) { clearTimeout(textFlagTimer); }
      textFlagTimer = setTimeout(function () { window.__omvClickText = false; }, 400);
      // 如果当前已在目标主页面，router.navigate 不会触发 NavigationEnd，手动收起侧边栏
      setTimeout(closeSidenav, 60);
    }
  }, true);

  // ---------------------------------------------------------------- 5. 下拉刷新可用性通知
  var lastPtr = null;
  var cachedOutlet = null;
  var scrollPending = false;

  function isSidenavOrOverlayOpen() {
    for (var i = 0; i < observedDrawers.length; i++) {
      var d = observedDrawers[i];
      if (d && d.isConnected && d.classList.contains('mat-drawer-opened')) { return true; }
    }
    if (!observedDrawers.length && document.querySelector('mat-sidenav.mat-drawer-opened')) { return true; }
    if (document.querySelector('.cdk-overlay-pane')) { return true; }
    return false;
  }

  function getOutlet() {
    if (!cachedOutlet || !cachedOutlet.isConnected) {
      cachedOutlet = document.getElementById('omv-workbench-router-outlet');
    }
    return cachedOutlet;
  }

  function hasScrolledAncestor(el) {
    var cur = el;
    while (cur && cur !== document.documentElement) {
      if (cur.scrollTop && cur.scrollTop > 1) { return true; }
      cur = cur.parentElement;
    }
    return false;
  }

  function updatePtr(touchTarget) {
    var ok = true;
    if (isSidenavOrOverlayOpen()) {
      ok = false;
    } else if (touchTarget && touchTarget.closest && (touchTarget.closest('mat-sidenav') || touchTarget.closest('.cdk-overlay-pane'))) {
      ok = false;
    } else {
      var outlet = getOutlet();
      if (outlet && outlet.scrollTop > 1) { ok = false; }
      else if (window.scrollY > 1) { ok = false; }
      else if (touchTarget && hasScrolledAncestor(touchTarget)) { ok = false; }
    }
    if (ok !== lastPtr) {
      lastPtr = ok;
      post('ptr:' + (ok ? '1' : '0'));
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
  window.addEventListener('hashchange', function () {
    setTimeout(function () { updatePtr(null); reportTheme(); }, 100);
  }, { passive: true });

  // ---------------------------------------------------------------- 6. 顶栏颜色（避开动画热路径）
  var lastColor = null;
  var cachedBar = null;
  function isEmpty(c) { return !c || c === 'rgba(0, 0, 0, 0)' || c === 'transparent'; }
  function reportTheme() {
    if (!document.body) { return; }
    var bodyColor = getComputedStyle(document.body).backgroundColor;
    if (!cachedBar || !cachedBar.isConnected) {
      cachedBar = document.querySelector('omv-top-bar .mat-toolbar, omv-top-bar mat-toolbar, omv-top-bar');
    }
    var top = cachedBar ? getComputedStyle(cachedBar).backgroundColor : '';
    if (isEmpty(top)) { top = bodyColor; }
    if (isEmpty(top)) { return; }
    var c = top + '|' + (isEmpty(bodyColor) ? top : bodyColor);
    if (c !== lastColor) {
      lastColor = c;
      post('theme:' + c);
    }
  }

  // ---------------------------------------------------------------- 7. 文件下载
  var blobs = {};
  var blobKeys = [];
  var MAX_BLOBS = 16;
  try {
    var origCreate = URL.createObjectURL;
    URL.createObjectURL = function (obj) {
      var u = origCreate.apply(this, arguments);
      try {
        if (obj instanceof Blob) {
          blobs[u] = obj;
          blobKeys.push(u);
          while (blobKeys.length > MAX_BLOBS) {
            var old = blobKeys.shift();
            delete blobs[old];
          }
        }
      } catch (e) { /* ignore */ }
      return u;
    };
    var origRevoke = URL.revokeObjectURL;
    URL.revokeObjectURL = function (u) {
      var self = this, args = arguments;
      setTimeout(function () {
        delete blobs[u];
        var idx = blobKeys.indexOf(u);
        if (idx !== -1) { blobKeys.splice(idx, 1); }
        origRevoke.apply(self, args);
      }, 30000);
    };
  } catch (e) { /* ignore */ }

  document.addEventListener('click', function (ev) {
    var a = ev.target && ev.target.closest ? ev.target.closest('a[href]') : null;
    if (!a) { return; }
    var href = a.href || '';
    if (href.indexOf('blob:') !== 0 && href.indexOf('data:') !== 0) { return; }
    ev.preventDefault();
    ev.stopPropagation();
    var name = a.getAttribute('download') || 'download';
    var p = blobs[href] ? Promise.resolve(blobs[href]) : fetch(href).then(function (r) { return r.blob(); });
    p.then(function (b) {
      var fr = new FileReader();
      fr.onload = function () {
        post('download:' + JSON.stringify({ name: name, mime: b.type || 'application/octet-stream', data: fr.result }));
      };
      fr.readAsDataURL(b);
    }).catch(function (e) { post('downloadError:' + e); });
  }, true);

  // ---------------------------------------------------------------- 启动
  var mountTimer = null;
  function checkMount() {
    mountTimer = null;
    if (ensureMenuItem()) {
      reportTheme();
      updatePtr(null);
    }
  }
  function onDomChange() {
    // 菜单项已挂载时完全不触发任何重排/查询，保证侧边栏动画 0 顿卡
    if (menuItemEl && menuItemEl.isConnected) { return; }
    if (mountTimer) { return; }
    mountTimer = setTimeout(checkMount, 80);
  }
  function start() {
    checkMount();
    try {
      new MutationObserver(onDomChange).observe(document.documentElement, { childList: true, subtree: true });
    } catch (e) { /* ignore */ }
    // 仅在前台低频检查主题变化与菜单兜底（页面后台时跳过，节省电量与 CPU）
    setInterval(function () {
      if (document.hidden) { return; }
      if (!menuItemEl || !menuItemEl.isConnected) { ensureMenuItem(); }
      reportTheme();
      updatePtr(null);
    }, 5000);
  }
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', start);
  } else {
    start();
  }
})();
