/* =========================================================================
   LanDrop · 次级页面共享前端库
   - 统一请求（Cookie + X-LanDrop-Token）、401 登录闸门
   - 轻量 toast / 对话框 / 底部导航 / 图标
   - 主题（与文件站共用 landrop.theme 键）
   无构建、无依赖，ES2020。
   ========================================================================= */
(() => {
  'use strict';

  const TOKEN_KEY = 'landrop_token';
  const THEME_KEY = 'landrop.theme';

  const $ = (sel, root = document) => root.querySelector(sel);
  const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));

  /* ------------------------------------------------------------ 生命周期 */
  const teardown = [];
  const timers = new Set();
  let unloaded = false;
  let booted = false;
  const readyQueue = [];

  function onUnload(fn) {
    if (typeof fn === 'function') teardown.push(fn);
  }

  function runTeardown() {
    if (unloaded) return;
    unloaded = true;
    timers.forEach((id) => { clearTimeout(id); clearInterval(id); });
    timers.clear();
    teardown.forEach((fn) => { try { fn(); } catch (_) { /* 单个清理失败不影响其它 */ } });
    teardown.length = 0;
  }

  /** 受管理的延时器：页面卸载时自动 clear */
  function later(fn, ms) {
    const id = setTimeout(() => { timers.delete(id); fn(); }, ms);
    timers.add(id);
    return id;
  }

  /** 受管理的定时器：页面卸载时自动 clear */
  function every(fn, ms) {
    const id = setInterval(fn, ms);
    timers.add(id);
    return id;
  }

  /** 注册事件并在页面卸载时自动移除 */
  function on(target, type, handler, options) {
    if (!target || !target.addEventListener) return;
    target.addEventListener(type, handler, options);
    onUnload(() => {
      try { target.removeEventListener(type, handler, options); } catch (_) { /* 忽略 */ }
    });
  }

  function ready(fn) {
    if (typeof fn !== 'function') return;
    if (booted) fn();
    else readyQueue.push(fn);
  }

  // 进入 bfcache 时（persisted=true）不清理，页面被恢复后仍可继续使用
  window.addEventListener('pagehide', (event) => {
    if (!event.persisted) runTeardown();
  });
  window.addEventListener('beforeunload', runTeardown);

  /* ------------------------------------------------------------ 基础工具 */
  function esc(value) {
    return String(value == null ? '' : value).replace(/[&<>"']/g, (c) => (
      { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]
    ));
  }

  function fmtBytes(bytes) {
    const n = Number(bytes);
    if (!Number.isFinite(n) || n < 0) return '—';
    if (n < 1024) return `${n} B`;
    const units = ['KB', 'MB', 'GB', 'TB'];
    let value = n / 1024;
    let i = 0;
    while (value >= 1024 && i < units.length - 1) { value /= 1024; i += 1; }
    return `${value >= 100 ? value.toFixed(0) : value.toFixed(1)} ${units[i]}`;
  }

  function fmtMs(ms) {
    const n = Number(ms);
    if (!Number.isFinite(n) || n < 0) return '—';
    if (n < 1000) return `${Math.round(n)} ms`;
    return `${(n / 1000).toFixed(n < 10000 ? 2 : 1)} s`;
  }

  function pad(n) { return String(n).padStart(2, '0'); }

  function fmtTime(ts) {
    if (ts == null || ts === '') return '—';
    let date;
    if (typeof ts === 'number') {
      if (!Number.isFinite(ts) || ts <= 0) return '—';
      date = new Date(ts);
    } else {
      const asNumber = Number(ts);
      date = Number.isFinite(asNumber) && asNumber > 0 ? new Date(asNumber) : new Date(String(ts));
    }
    if (Number.isNaN(date.getTime())) return '—';
    return `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
  }

  /* ------------------------------------------------------------ 图标 */
  // icons.js 未内置的两个图标，按同样的 {viewBox, paths} 结构补在这里。
  const EXTRA_ICONS = {
    terminal: {
      viewBox: '0 0 24 24',
      paths: [
        'M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Zm0 2v12h16V6H4Z',
        'M7.2 8.9 10.3 12l-3.1 3.1 1.25 1.25L13.05 12 8.45 7.4 7.2 8.9Z',
        'M13.4 14.2h4v1.7h-4z',
      ],
    },
    spark: {
      viewBox: '0 0 24 24',
      paths: [
        'M11.4 2.8a.7.7 0 0 1 1.2 0l1.75 4.65 4.65 1.75a.7.7 0 0 1 0 1.2l-4.65 1.75L12.6 16.8a.7.7 0 0 1-1.2 0l-1.75-4.65L5 10.4a.7.7 0 0 1 0-1.2l4.65-1.75L11.4 2.8Z',
        'M18.1 14.6a.5.5 0 0 1 .9 0l.8 2.1 2.1.8a.5.5 0 0 1 0 .9l-2.1.8-.8 2.1a.5.5 0 0 1-.9 0l-.8-2.1-2.1-.8a.5.5 0 0 1 0-.9l2.1-.8.8-2.1Z',
      ],
    },
  };

  function icon(name, cls = '') {
    const set = window.ICONS || {};
    const data = set[name] || EXTRA_ICONS[name] || set.insert_drive_file
      || { viewBox: '0 0 24 24', paths: [] };
    const paths = (data.paths || []).map((d) => `<path d="${d}"/>`).join('');
    return `<svg class="ico ${cls}" viewBox="${data.viewBox}" aria-hidden="true" focusable="false">${paths}</svg>`;
  }

  /** 把带 data-icon 的占位元素替换成内联 SVG（幂等） */
  function hydrate(root = document) {
    $$('[data-icon]', root).forEach((el) => {
      if (el.dataset.hydrated === '1') return;
      el.innerHTML = icon(el.dataset.icon);
      el.dataset.hydrated = '1';
    });
  }

  /* ------------------------------------------------------------ 令牌 */
  let tokenValue = '';

  function token() {
    if (tokenValue) return tokenValue;
    try { tokenValue = localStorage.getItem(TOKEN_KEY) || ''; } catch (_) { tokenValue = ''; }
    return tokenValue;
  }

  function setToken(value) {
    tokenValue = String(value || '');
    try {
      if (tokenValue) localStorage.setItem(TOKEN_KEY, tokenValue);
      else localStorage.removeItem(TOKEN_KEY);
    } catch (_) { /* 隐私模式下不可写，保留内存值即可 */ }
  }

  // 支持 ?token=xxx：存入 localStorage 后从地址栏抹掉，避免被复制外泄
  (function captureToken() {
    let url;
    try { url = new URL(location.href); } catch (_) { return; }
    const fromQuery = url.searchParams.get('token');
    if (!fromQuery) return;
    setToken(fromQuery);
    url.searchParams.delete('token');
    const qs = url.searchParams.toString();
    try {
      history.replaceState(null, '', url.pathname + (qs ? `?${qs}` : '') + url.hash);
    } catch (_) { /* 某些 WebView 下 replaceState 可能受限，忽略 */ }
  }());

  function authHeaders(extra) {
    const headers = Object.assign({}, extra || {});
    const t = token();
    if (t) headers['X-LanDrop-Token'] = t;
    return headers;
  }

  /* ------------------------------------------------------------ 请求 */
  class ApiError extends Error {
    constructor(message, status, data) {
      super(message);
      this.name = 'ApiError';
      this.status = status;
      this.data = data || null;
    }
  }

  function httpMessage(status) {
    const map = {
      400: '请求参数不正确',
      401: '需要访问密码',
      403: '服务器处于只读模式，或权限不足',
      404: '接口不存在',
      405: '不支持该请求方法',
      409: '操作冲突，请刷新后重试',
      413: '内容过大，超出服务端限制',
      429: '请求过于频繁，请稍后再试',
      500: '服务器内部错误',
      501: '该功能未启用或缺少运行环境',
      507: '设备存储空间不足',
    };
    return map[status] || `请求失败（HTTP ${status}）`;
  }

  async function api(path, options = {}) {
    const { headers: extraHeaders, parseText, ...rest } = options;
    let response;
    try {
      response = await fetch(path, {
        credentials: 'same-origin',
        ...rest,
        headers: authHeaders(Object.assign({ Accept: 'application/json' }, extraHeaders)),
      });
    } catch (e) {
      if (e && e.name === 'AbortError') throw e;
      throw new ApiError('网络连接中断，请确认手机上的 LanDrop 服务仍在运行', 0);
    }

    const type = response.headers.get('content-type') || '';
    let data = null;
    if (type.includes('application/json')) {
      try { data = await response.json(); } catch (_) { data = null; }
    } else if (parseText) {
      try { data = await response.text(); } catch (_) { data = null; }
    }

    if (!response.ok) {
      if (response.status === 401) showAuth((data && data.error) || '');
      const message = (data && data.error) || httpMessage(response.status);
      throw new ApiError(message, response.status, data);
    }
    return data;
  }

  function get(path, options) {
    return api(path, options);
  }

  function post(path, body, options = {}) {
    return api(path, {
      ...options,
      method: 'POST',
      headers: Object.assign({ 'Content-Type': 'application/json' }, options.headers || {}),
      body: JSON.stringify(body == null ? {} : body),
    });
  }

  /* ------------------------------------------------------------ 登录闸门 */
  let gateEl = null;
  let gateStaleToken = false;

  function showAuth(detail) {
    if (gateEl && document.body.contains(gateEl)) return;
    gateStaleToken = !!token();

    const wrap = document.createElement('div');
    wrap.className = 'ld-gate';
    wrap.innerHTML = `
      <form class="ld-gate-card" autocomplete="off">
        <div class="ld-gate-logo">${icon('folder_open')}</div>
        <h1>需要访问密码</h1>
        <p class="ld-gate-sub">本站已开启访问密码，验证后可继续使用此页面。</p>
        <label class="ld-field">
          <span>访问密码</span>
          <input class="ld-input" type="password" name="password" placeholder="请输入密码"
                 autocomplete="current-password" required>
        </label>
        <div class="ld-gate-error hidden"></div>
        <button class="ld-btn primary block" type="submit">进入</button>
        <a class="ld-gate-link" href="/">返回文件站登录页</a>
      </form>`;

    const form = $('form', wrap);
    const input = $('input', wrap);
    const errorBox = $('.ld-gate-error', wrap);
    const submit = $('button[type="submit"]', wrap);

    const showError = (text) => {
      errorBox.textContent = text;
      errorBox.classList.remove('hidden');
    };

    if (detail) showError(detail);

    form.addEventListener('submit', async (event) => {
      event.preventDefault();
      const password = input.value;
      if (!password) { input.focus(); return; }
      submit.disabled = true;
      submit.textContent = '正在验证…';
      try {
        const response = await fetch('/api/login', {
          method: 'POST',
          credentials: 'same-origin',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ password }),
        });
        if (response.ok) {
          // 之前携带的令牌已失效，清掉以免后续请求继续被拒
          if (gateStaleToken) setToken('');
          location.reload();
          return;
        }
        if (response.status === 401) showError('密码不正确，请重试');
        else if (response.status === 429) showError('尝试次数过多，请稍后再试');
        else {
          let msg = '';
          try { msg = (await response.json()).error || ''; } catch (_) { /* 忽略非 JSON 响应 */ }
          showError(msg || `登录失败（HTTP ${response.status}）`);
        }
      } catch (_) {
        showError('无法连接服务器，请确认服务仍在运行');
      } finally {
        submit.disabled = false;
        submit.textContent = '进入';
        input.select();
      }
    });

    document.body.appendChild(wrap);
    gateEl = wrap;
    onUnload(() => { wrap.remove(); gateEl = null; });
    input.focus();
  }

  /* ------------------------------------------------------------ toast */
  let toastHost = null;

  function toast(message, type = '', ms = 2400) {
    if (!toastHost || !document.body.contains(toastHost)) {
      toastHost = document.createElement('div');
      toastHost.className = 'ld-toasts';
      toastHost.setAttribute('aria-live', 'polite');
      document.body.appendChild(toastHost);
    }
    const el = document.createElement('div');
    el.className = `ld-toast ${type}`.trim();
    el.textContent = message;
    toastHost.appendChild(el);
    later(() => {
      el.style.transition = 'opacity .18s, transform .18s';
      el.style.opacity = '0';
      el.style.transform = 'translateY(6px)';
      later(() => el.remove(), 200);
    }, Math.max(800, ms));
  }

  /* ------------------------------------------------------------ 对话框 */
  /**
   * openDialog({ title, content, actions, wide, onOpen })
   * actions: [{ label, value, primary, danger, validate }]
   *  - value 为普通值时直接 resolve(value)
   *  - value 为函数时会以对话框元素调用，返回 undefined 表示校验失败、保持打开
   */
  function openDialog(opts) {
    return new Promise((resolve) => {
      const overlay = document.createElement('div');
      overlay.className = 'ld-modal';
      const actions = Array.isArray(opts.actions) && opts.actions.length
        ? opts.actions
        : [{ label: '关闭', value: null }];

      overlay.innerHTML = `
        <div class="ld-dialog ${opts.wide ? 'wide' : ''}" role="dialog" aria-modal="true">
          <div class="ld-dialog-head">
            <h2>${esc(opts.title || '')}</h2>
            <button class="ld-iconbtn" type="button" data-dialog-close aria-label="关闭">${icon('close')}</button>
          </div>
          <div class="ld-dialog-body">${opts.content || ''}</div>
          <div class="ld-dialog-foot"></div>
        </div>`;

      const dialog = $('.ld-dialog', overlay);
      const foot = $('.ld-dialog-foot', overlay);
      let closed = false;

      const close = (value) => {
        if (closed) return;
        closed = true;
        document.removeEventListener('keydown', onKey);
        overlay.remove();
        resolve(value);
      };

      const onKey = (event) => {
        if (event.key === 'Escape') { event.stopPropagation(); close(null); }
      };

      actions.forEach((action) => {
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = `ld-btn ${action.primary ? 'primary' : ''} ${action.danger ? 'danger' : ''}`.trim();
        btn.textContent = action.label;
        btn.addEventListener('click', async () => {
          if (typeof action.value !== 'function') { close(action.value); return; }
          btn.disabled = true;
          try {
            const value = await action.value(overlay);
            if (value !== undefined) close(value);
          } catch (e) {
            toast(e && e.message ? e.message : '操作失败', 'error');
          } finally {
            btn.disabled = false;
          }
        });
        foot.appendChild(btn);
      });

      $('[data-dialog-close]', overlay).addEventListener('click', () => close(null));
      overlay.addEventListener('click', (event) => {
        if (event.target === overlay) close(null);
      });
      document.addEventListener('keydown', onKey);

      document.body.appendChild(overlay);
      if (typeof opts.onOpen === 'function') {
        try { opts.onOpen(dialog); } catch (_) { /* 忽略挂载回调异常 */ }
      } else {
        const focusable = $('input, textarea, select, .ld-dialog-foot .ld-btn', dialog);
        if (focusable) focusable.focus();
      }
    });
  }

  function confirmDialog(opts) {
    const options = typeof opts === 'string' ? { message: opts } : (opts || {});
    return openDialog({
      title: options.title || '确认操作',
      content: `<p>${esc(options.message || '')}</p>`,
      actions: [
        { label: options.cancelText || '取消', value: false },
        { label: options.confirmText || '确定', value: true, primary: !options.danger, danger: !!options.danger },
      ],
    }).then((value) => value === true);
  }

  function promptDialog(opts) {
    const options = opts || {};
    const value = options.value == null ? '' : String(options.value);
    return openDialog({
      title: options.title || '输入',
      content: `
        <label class="ld-field">
          <span>${esc(options.label || '内容')}</span>
          <input class="ld-input" data-prompt-input type="text"
                 value="${esc(value)}" placeholder="${esc(options.placeholder || '')}"
                 autocomplete="off" spellcheck="false">
        </label>
        ${options.hint ? `<p class="ld-hint" style="margin:8px 0 0">${esc(options.hint)}</p>` : ''}`,
      actions: [
        { label: '取消', value: null },
        {
          label: options.confirmText || '确定',
          primary: true,
          value: (dialog) => {
            const input = $('[data-prompt-input]', dialog);
            const text = input.value.trim();
            if (!text) { toast('内容不能为空', 'error'); input.focus(); return undefined; }
            if (options.validate && options.validate(text) === false) return undefined;
            return text;
          },
        },
      ],
      onOpen: (dialog) => {
        const input = $('[data-prompt-input]', dialog);
        input.focus();
        input.select();
        input.addEventListener('keydown', (event) => {
          if (event.key === 'Enter' && !event.isComposing) {
            event.preventDefault();
            const confirmBtn = $$('.ld-dialog-foot .ld-btn', dialog).pop();
            if (confirmBtn) confirmBtn.click();
          }
        });
      },
    });
  }

  /* ------------------------------------------------------------ 剪贴板 */
  async function copyText(text) {
    const value = String(text == null ? '' : text);
    if (!value) return false;
    try {
      if (navigator.clipboard && window.isSecureContext) {
        await navigator.clipboard.writeText(value);
        return true;
      }
    } catch (_) { /* 回退到 execCommand */ }
    try {
      const area = document.createElement('textarea');
      area.value = value;
      area.setAttribute('readonly', '');
      area.style.position = 'fixed';
      area.style.top = '-2000px';
      area.style.left = '0';
      area.style.opacity = '0';
      document.body.appendChild(area);
      area.select();
      area.setSelectionRange(0, area.value.length);
      const ok = document.execCommand('copy');
      area.remove();
      return ok;
    } catch (_) {
      return false;
    }
  }

  async function copy(text, successText = '已复制') {
    const ok = await copyText(text);
    if (ok) toast(successText, 'success');
    else toast('复制失败，请手动选择文本', 'error');
    return ok;
  }

  /* ------------------------------------------------------------ 主题 */
  const theme = (() => {
    let mode = 'auto';
    try { mode = localStorage.getItem(THEME_KEY) || 'auto'; } catch (_) { mode = 'auto'; }
    let media = null;

    function mediaDark() {
      try { return !!(window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches); }
      catch (_) { return false; }
    }

    function resolved() {
      if (mode === 'light' || mode === 'dark') return mode;
      return mediaDark() ? 'dark' : 'light';
    }

    function syncMeta() {
      const meta = document.querySelector('meta[name="theme-color"]');
      if (!meta) return;
      const accent = getComputedStyle(document.documentElement).getPropertyValue('--accent').trim();
      meta.content = resolved() === 'dark' ? '#08100f' : (accent || '#00696D');
    }

    function apply() {
      const value = resolved();
      document.documentElement.dataset.theme = value;
      const name = value === 'dark' ? 'light_mode' : 'dark_mode';
      $$('[data-ld-theme]').forEach((btn) => {
        btn.innerHTML = icon(name);
        btn.title = value === 'dark' ? '切换到浅色主题' : '切换到深色主题';
        btn.setAttribute('aria-label', btn.title);
      });
      syncMeta();
    }

    function set(next) {
      mode = next === 'light' || next === 'dark' ? next : 'auto';
      try { localStorage.setItem(THEME_KEY, mode); } catch (_) { /* 忽略存储失败 */ }
      apply();
    }

    function toggle() {
      const next = resolved() === 'dark' ? 'light' : 'dark';
      set(next);
      toast(next === 'dark' ? '已切换到深色主题' : '已切换到浅色主题');
    }

    function watch() {
      if (!window.matchMedia) return;
      try {
        media = window.matchMedia('(prefers-color-scheme: dark)');
        const handler = () => { if (mode === 'auto') apply(); };
        if (media.addEventListener) media.addEventListener('change', handler);
        else if (media.addListener) media.addListener(handler);
        onUnload(() => {
          if (media && media.removeEventListener) media.removeEventListener('change', handler);
          else if (media && media.removeListener) media.removeListener(handler);
        });
      } catch (_) { /* 不支持媒体查询时忽略 */ }
    }

    return { apply, set, toggle, resolved, watch, mode: () => mode };
  })();

  // 主题按钮统一走事件委托，页面里放 <button data-ld-theme> 即可
  on(document, 'click', (event) => {
    const btn = event.target.closest('button[data-ld-theme]');
    if (!btn) return;
    event.preventDefault();
    theme.toggle();
  });

  /* ------------------------------------------------------------ 底部导航 */
  const NAV_ITEMS = [
    { id: 'files', href: '/', label: '文件', icon: 'folder_open' },
    { id: 'terminal', href: '/terminal', label: '终端', icon: 'terminal' },
    { id: 'dev', href: '/dev', label: '开发', icon: 'code' },
    { id: 'ai', href: '/ai', label: 'AI', icon: 'spark' },
  ];

  function mountNav(active) {
    if (document.querySelector('.ld-nav')) return;
    const nav = document.createElement('nav');
    nav.className = 'ld-nav';
    nav.setAttribute('aria-label', '主导航');
    nav.innerHTML = `<div class="ld-nav-inner">${NAV_ITEMS.map((item) => {
      const isActive = item.id === active;
      return `<a class="ld-nav-item ${isActive ? 'is-active' : ''}" href="${item.href}"
        ${isActive ? 'aria-current="page"' : ''}>
        ${icon(item.icon)}<span>${item.label}</span></a>`;
    }).join('')}</div>`;
    document.body.appendChild(nav);
  }

  /* ------------------------------------------------------------ 启动 */
  function boot() {
    if (booted) return;
    booted = true;
    hydrate(document);
    theme.watch();
    theme.apply();
    while (readyQueue.length) {
      const fn = readyQueue.shift();
      try { fn(); } catch (e) { console.error('[LanDrop] 页面初始化失败', e); }
    }
  }

  window.LD = {
    version: '1.0.0',
    ready,
    on,
    onUnload,
    later,
    every,
    esc,
    icon,
    hydrate,
    token,
    setToken,
    authHeaders,
    api,
    get,
    post,
    ApiError,
    toast,
    dialog: openDialog,
    confirm: confirmDialog,
    prompt: promptDialog,
    copyText,
    copy,
    showAuth,
    theme: { apply: theme.apply, toggle: theme.toggle, resolved: theme.resolved, mode: theme.mode },
    nav: { mount: mountNav },
    fmt: { bytes: fmtBytes, ms: fmtMs, time: fmtTime },
  };

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', boot, { once: true });
  } else {
    boot();
  }
})();
