/* =========================================================================
   LanDrop · 网页终端 /terminal
   - WebSocket /ws/term 流式执行，失败后降级为 POST /api/term/exec 单命令模式
   - 自研 ANSI 解析（SGR 颜色 / \r / \b / CSI K、J），不依赖 xterm.js
   ========================================================================= */
(() => {
  'use strict';

  const LD = window.LD;
  const $ = (sel, root = document) => root.querySelector(sel);

  const LS_FONT = 'landrop.term.font';
  const QUICK_COMMANDS = ['ls', 'pwd', 'df -h', 'ps -A', 'ip addr', 'ping -c 3 8.8.8.8'];
  const RECONNECT_MAX = 5;
  const MAX_LINES = 2500; // DOM 中保留的最大行数
  const MAX_COLS = 4000; // 单行字符上限，超出强制换行
  const FONT_MIN = 11;
  const FONT_MAX = 20;

  /* ===================================================================
     ANSI 解析
     cells: [{ c: 字符, s: 冻结的样式对象 }]，按列存放，便于 \r 与 \b 覆盖
     =================================================================== */

  const SGR_EMPTY = { fg: null, bg: null, bold: false, dim: false, italic: false, underline: false };
  const styleCache = new Map();

  /** 样式对象按内容去重，渲染时可用引用比较合并相邻单元格 */
  function internStyle(state) {
    const key = `${state.fg}|${state.bg}|${state.bold ? 1 : 0}${state.dim ? 1 : 0}${state.italic ? 1 : 0}${state.underline ? 1 : 0}`;
    let style = styleCache.get(key);
    if (!style) {
      style = Object.freeze({ ...state });
      styleCache.set(key, style);
    }
    return style;
  }

  class TerminalBuffer {
    constructor(handlers = {}) {
      this.onLine = handlers.onLine || (() => {});
      this.onClear = handlers.onClear || (() => {});
      this.reset();
    }

    reset() {
      this.sgr = { ...SGR_EMPTY };
      this.defaultFg = null;
      this.style = internStyle({ ...SGR_EMPTY });
      this.cells = [];
      this.col = 0;
      this.state = 0; // 0 普通 / 1 ESC / 2 CSI / 3 OSC / 4 OSC 内的 ESC
      this.seq = '';
    }

    /** 清屏：丢弃当前行与样式，已提交的行由外部清理 */
    clear() {
      this.reset();
    }

    write(text, isError) {
      if (!text) return;
      this.defaultFg = isError ? 31 : null;
      this.refreshStyle();
      for (let i = 0; i < text.length; i += 1) this.feed(text.charAt(i));
    }

    refreshStyle() {
      this.style = internStyle({
        ...this.sgr,
        fg: this.sgr.fg == null ? this.defaultFg : this.sgr.fg,
      });
    }

    feed(ch) {
      if (this.state === 0) {
        if (ch === '\x1b') { this.state = 1; this.seq = ''; return; }
        if (ch === '\r') { this.col = 0; return; }
        if (ch === '\n') { this.commit(); return; }
        if (ch === '\b') { this.col = Math.max(0, this.col - 1); return; }
        if (ch === '\t') {
          const next = (Math.floor(this.col / 8) + 1) * 8;
          while (this.col < next) this.put(' ');
          return;
        }
        if (ch === '\x07' || ch === '\x00' || ch === '\x1a') return;
        this.put(ch);
        return;
      }

      if (this.state === 1) {
        if (ch === '[') { this.state = 2; this.seq = ''; }
        else if (ch === ']') { this.state = 3; this.seq = ''; }
        else { this.state = 0; } // 其它两字节转义直接忽略
        return;
      }

      if (this.state === 2) {
        const code = ch.charCodeAt(0);
        if (code >= 0x40 && code <= 0x7e) {
          this.handleCsi(this.seq, ch);
          this.state = 0;
          this.seq = '';
        } else if (this.seq.length > 40) {
          this.state = 0; // 异常序列，放弃解析
        } else {
          this.seq += ch;
        }
        return;
      }

      if (this.state === 3) {
        if (ch === '\x07') this.state = 0; // BEL 结束 OSC
        else if (ch === '\x1b') this.state = 4; // 可能是 ST（ESC \）
        return;
      }

      // state === 4
      this.state = ch === '\\' ? 0 : 3;
    }

    put(ch) {
      if (this.col >= MAX_COLS) this.commit();
      if (this.col < this.cells.length) this.cells[this.col] = { c: ch, s: this.style };
      else this.cells.push({ c: ch, s: this.style });
      this.col += 1;
    }

    commit() {
      this.onLine(this.cells);
      this.cells = [];
      this.col = 0;
    }

    handleCsi(seq, final) {
      const raw = seq.replace(/^[?>=!]+/, '');
      const params = raw === '' ? [0] : raw.split(';').map((part) => {
        const n = parseInt(part, 10);
        return Number.isFinite(n) ? n : 0;
      });

      if (final === 'm') {
        this.applySgr(params);
        return;
      }

      if (final === 'K') {
        const mode = params[0] || 0;
        if (mode === 0) this.cells.length = Math.min(this.cells.length, this.col);
        else if (mode === 1) {
          const end = Math.min(this.cells.length, this.col + 1);
          for (let i = 0; i < end; i += 1) this.cells[i] = { c: ' ', s: this.style };
        } else if (mode === 2) {
          this.cells = [];
          this.col = 0;
        }
        return;
      }

      if (final === 'J' && (params[0] || 0) === 2) {
        // ESC[2J：整屏清空，已提交的行立即丢弃，后续输出照常写入
        this.cells = [];
        this.col = 0;
        this.onClear();
      }
      // 其它 CSI（光标移动、隐藏光标等）忽略
    }

    applySgr(params) {
      for (let i = 0; i < params.length; i += 1) {
        const p = params[i];
        if (p === 0) {
          this.sgr = { ...SGR_EMPTY };
          this.defaultFg = null;
        } else if (p === 1) this.sgr.bold = true;
        else if (p === 2) this.sgr.dim = true;
        else if (p === 3) this.sgr.italic = true;
        else if (p === 4) this.sgr.underline = true;
        else if (p === 22) { this.sgr.bold = false; this.sgr.dim = false; }
        else if (p === 23) this.sgr.italic = false;
        else if (p === 24) this.sgr.underline = false;
        else if (p >= 30 && p <= 37) this.sgr.fg = p;
        else if (p === 39) this.sgr.fg = null;
        else if (p >= 40 && p <= 47) this.sgr.bg = p;
        else if (p === 49) this.sgr.bg = null;
        else if (p >= 90 && p <= 97) this.sgr.fg = p;
        else if (p >= 100 && p <= 107) this.sgr.bg = p;
        // 38/48 扩展色不解析，参数不匹配任何分支时自然被忽略
      }
      this.refreshStyle();
    }
  }

  /* ------------------------------------------------------------ 渲染 */

  function escChar(ch) {
    if (ch === '&') return '&amp;';
    if (ch === '<') return '&lt;';
    if (ch === '>') return '&gt;';
    return ch;
  }

  function styleClass(style) {
    const cls = [];
    if (style.fg != null) cls.push(`t-fg-${style.fg}`);
    if (style.bg != null) cls.push(`t-bg-${style.bg}`);
    if (style.bold) cls.push('t-b');
    if (style.dim) cls.push('t-dim');
    if (style.italic) cls.push('t-i');
    if (style.underline) cls.push('t-u');
    return cls.join(' ');
  }

  function cellsToHtml(cells) {
    if (!cells.length) return '';
    let html = '';
    let current = null;
    for (let i = 0; i < cells.length; i += 1) {
      const cell = cells[i];
      if (cell.s !== current) {
        if (current) html += '</span>';
        current = cell.s;
        const cls = styleClass(cell.s);
        html += cls ? `<span class="${cls}">` : '<span>';
      }
      html += escChar(cell.c);
    }
    if (current) html += '</span>';
    return html;
  }

  /* ------------------------------------------------------------ 页面元素 */

  const els = {
    body: $('#termBody'),
    lines: $('#termLines'),
    cur: $('#termCur'),
    cwd: $('#termCwd'),
    prompt: $('#termPrompt'),
    input: $('#termInput'),
    form: $('#termForm'),
    send: $('#termSend'),
    stop: $('#termStop'),
    quick: $('#termQuick'),
    dot: $('#termDot'),
    statusText: $('#termStatusText'),
    statusExtra: $('#termStatusExtra'),
    notice: $('#termNotice'),
    noticeText: $('#termNoticeText'),
  };

  const state = {
    cwd: '/sdcard',
    status: 'idle',
    running: false,
    degraded: false,
    history: [],
    histIndex: 0,
    draft: '',
    font: 13,
    unloading: false,
  };

  let socket = null;
  let reconnectTimer = 0;
  let reconnectAttempt = 0;
  let pingTimer = 0;
  let fallbackAbort = null;
  let cancelGuard = 0;

  const buffer = new TerminalBuffer({
    onLine(cells) { appendLine(cells); },
    onClear() {
      els.lines.innerHTML = '';
      els.cur.innerHTML = '';
    },
  });

  /* ===================================================================
     输出
     =================================================================== */

  function nearBottom() {
    const el = els.body;
    return el.scrollHeight - el.scrollTop - el.clientHeight < 48;
  }

  function scrollBottom() {
    els.body.scrollTop = els.body.scrollHeight;
  }

  function trimLines() {
    while (els.lines.childElementCount > MAX_LINES) {
      els.lines.removeChild(els.lines.firstElementChild);
    }
  }

  function appendLine(cells) {
    const div = document.createElement('div');
    div.className = 'term-line';
    div.innerHTML = cellsToHtml(cells);
    els.lines.appendChild(div);
    trimLines();
  }

  function printLine(text, cls) {
    const stick = nearBottom();
    const div = document.createElement('div');
    div.className = `term-line ${cls || ''}`.trim();
    div.textContent = text;
    els.lines.appendChild(div);
    trimLines();
    if (stick) scrollBottom();
  }

  /** 写入一段输出（可能跨多行，含 ANSI 转义） */
  function emit(text, isError) {
    if (!text) return;
    const stick = nearBottom();
    buffer.write(text, isError);
    const html = cellsToHtml(buffer.cells);
    if (els.cur.innerHTML !== html) els.cur.innerHTML = html;
    if (stick) scrollBottom();
  }

  /* ===================================================================
     状态与 UI
     =================================================================== */

  const STATUS_LABEL = {
    open: '已连接',
    connecting: '连接中…',
    reconnecting: '重连中',
    offline: '已断开',
    degraded: '已断开',
  };

  const STATUS_DOT = {
    open: 'ok',
    connecting: 'busy',
    reconnecting: 'warn',
    offline: 'err',
    degraded: 'warn',
  };

  function setStatus(kind, attempt) {
    state.status = kind;
    els.dot.className = `ld-dot ${STATUS_DOT[kind] || ''}`.trim();
    let label = STATUS_LABEL[kind] || '';
    if (kind === 'reconnecting' && attempt) label = `重连中（${attempt}/${RECONNECT_MAX}）`;
    els.statusText.textContent = label;
    els.statusExtra.textContent = kind === 'degraded' ? '单命令模式' : '';
    updateRunUI();
  }

  function updateRunUI() {
    const busy = state.running;
    els.stop.classList.toggle('hidden', !busy);
    els.send.classList.toggle('hidden', busy);
    els.input.disabled = busy;
    const canType = !busy && (state.status === 'open' || state.status === 'degraded');
    els.cur.classList.toggle('term-cursor-line', canType);
  }

  function setCwd(path, quiet) {
    if (!path) return;
    state.cwd = path;
    els.cwd.textContent = path;
    els.cwd.title = path;
    const short = path.length > 26 ? `…${path.slice(-25)}` : path;
    els.prompt.textContent = `${short} $`;
    els.prompt.title = path;
    if (!quiet) updateRunUI();
  }

  function applyFont(delta) {
    let size = state.font + (delta || 0);
    size = Math.max(FONT_MIN, Math.min(FONT_MAX, size));
    const changed = size !== state.font;
    state.font = size;
    document.documentElement.style.setProperty('--term-font', `${size}px`);
    try { localStorage.setItem(LS_FONT, String(size)); } catch (_) { /* 忽略 */ }
    if (changed && delta) LD.toast(`终端字号 ${size}px`);
  }

  function readFont() {
    let size = 13;
    try { size = parseInt(localStorage.getItem(LS_FONT) || '13', 10); } catch (_) { size = 13; }
    if (!Number.isFinite(size)) size = 13;
    state.font = Math.max(FONT_MIN, Math.min(FONT_MAX, size));
    document.documentElement.style.setProperty('--term-font', `${state.font}px`);
  }

  /* ===================================================================
     WebSocket 连接
     =================================================================== */

  function buildSocketUrl() {
    const proto = location.protocol === 'https:' ? 'wss:' : 'ws:';
    const params = new URLSearchParams({ cwd: state.cwd || '/sdcard' });
    if (LD.token()) params.set('token', LD.token());
    return `${proto}//${location.host}/ws/term?${params.toString()}`;
  }

  function connect() {
    if (state.degraded || state.unloading) return;
    closeSocket();
    setStatus('connecting');

    let ws;
    try {
      ws = new WebSocket(buildSocketUrl());
    } catch (_) {
      degrade('当前环境不支持 WebSocket');
      return;
    }
    socket = ws;
    const self = ws;

    ws.onopen = () => {
      if (socket !== self) return;
      reconnectAttempt = 0;
      setStatus('open');
      startPing();
      els.input.focus();
    };

    ws.onmessage = (event) => {
      if (socket !== self) return;
      handleMessage(event.data);
    };

    ws.onclose = () => {
      if (socket !== self) return;
      socket = null;
      stopPing();
      if (state.unloading || state.degraded) return;
      if (state.running) {
        // 连接中断时结束当前命令，避免界面一直卡在“执行中”
        finishCommand(-1, 0, true);
      }
      scheduleReconnect();
    };

    ws.onerror = () => { /* 统一由 onclose 处理重连 */ };
  }

  function closeSocket() {
    if (reconnectTimer) {
      clearTimeout(reconnectTimer);
      reconnectTimer = 0;
    }
    const ws = socket;
    socket = null;
    if (ws) {
      try { ws.close(); } catch (_) { /* 已关闭 */ }
    }
  }

  function scheduleReconnect() {
    if (state.degraded || state.unloading) return;
    reconnectAttempt += 1;
    if (reconnectAttempt > RECONNECT_MAX) {
      degrade('WebSocket 连接失败');
      return;
    }
    const delay = Math.min(500 * (2 ** (reconnectAttempt - 1)), 8000);
    setStatus('reconnecting', reconnectAttempt);
    reconnectTimer = LD.later(() => {
      reconnectTimer = 0;
      connect();
    }, delay);
  }

  function startPing() {
    stopPing();
    pingTimer = LD.every(() => {
      if (socket && socket.readyState === 1) {
        try { socket.send(JSON.stringify({ t: 'ping' })); } catch (_) { /* 忽略 */ }
      }
    }, 20000);
  }

  function stopPing() {
    if (pingTimer) { clearInterval(pingTimer); pingTimer = 0; }
  }

  /** 降级为逐条命令模式（WS 不可用时） */
  function degrade(reason) {
    if (state.degraded) return;
    state.degraded = true;
    closeSocket();
    stopPing();
    reconnectAttempt = 0;
    els.notice.classList.remove('hidden');
    els.noticeText.textContent = `已降级为单命令模式：${reason}。命令改为逐条通过 /api/term/exec 执行。`;
    setStatus('degraded');
    // 单命令模式下用会话接口校准一次 cwd
    LD.get('/api/term/session').then((session) => {
      if (session && session.cwd) setCwd(session.cwd, true);
    }).catch(() => { /* 会话接口不可用时保持当前 cwd */ });
    els.input.focus();
  }

  function reconnect() {
    if (state.degraded) {
      state.degraded = false;
      els.notice.classList.add('hidden');
      reconnectAttempt = 0;
      connect();
      LD.toast('正在重新建立 WebSocket 连接');
      return;
    }
    reconnectAttempt = 0;
    connect();
  }

  function handleMessage(raw) {
    if (typeof raw !== 'string') return;
    let msg;
    try {
      msg = JSON.parse(raw);
    } catch (_) {
      emit(raw, false); // 非 JSON 帧按普通输出处理
      return;
    }
    switch (msg.t) {
      case 'ready':
        if (msg.cwd) setCwd(msg.cwd, true);
        break;
      case 'out':
        emit(msg.d || '', false);
        break;
      case 'err':
        emit(msg.d || '', true);
        break;
      case 'exit':
        if (msg.cwd) setCwd(msg.cwd, true);
        if (msg.timedOut) printLine('命令执行超时，已被终止', 'meta error');
        else if (msg.truncated) printLine('输出超过上限，已截断', 'meta');
        finishCommand(typeof msg.c === 'number' ? msg.c : 0, typeof msg.ms === 'number' ? msg.ms : null, false);
        break;
      case 'cwd':
        setCwd(msg.d || '', true);
        break;
      case 'error':
        emit(`${msg.message || msg.d || '服务端执行出错'}\n`, true);
        break;
      case 'pong':
        break;
      default:
        break;
    }
  }

  /* ===================================================================
     命令执行
     =================================================================== */

  function pushHistory(cmd) {
    if (!cmd) return;
    if (state.history[state.history.length - 1] !== cmd) state.history.push(cmd);
    if (state.history.length > 200) state.history.shift();
    state.histIndex = state.history.length;
    state.draft = '';
  }

  function clearCancelGuard() {
    if (cancelGuard) { clearTimeout(cancelGuard); cancelGuard = 0; }
  }

  function finishCommand(code, ms, force) {
    clearCancelGuard();
    if (typeof code === 'number') {
      const parts = [`退出码 ${code}`];
      if (typeof ms === 'number' && ms >= 0) parts.push(`${Math.round(ms)} ms`);
      printLine(parts.join(' · '), code === 0 && !force ? 'meta' : 'meta error');
    }
    state.running = false;
    updateRunUI();
    els.input.focus();
  }

  function isSimpleCd(cmd) {
    return /^cd(?:\s+\S+)?\s*$/.test(cmd);
  }

  function cdTarget(cmd) {
    const rest = cmd.replace(/^cd\s*/, '').trim();
    return rest || '.';
  }

  function execute(rawCmd) {
    const cmd = String(rawCmd || '').trim();
    if (!cmd) return;
    if (state.running) {
      LD.toast('请等待当前命令执行完成', 'error');
      return;
    }
    pushHistory(cmd);
    printLine(`${state.cwd} $ ${cmd}`, 'echo');

    if (isSimpleCd(cmd)) {
      runCd(cdTarget(cmd));
      return;
    }

    state.running = true;
    updateRunUI();

    if (state.degraded) {
      runFallback(cmd);
      return;
    }
    if (socket && socket.readyState === 1) {
      try {
        socket.send(JSON.stringify({ t: 'exec', d: cmd }));
      } catch (e) {
        state.running = false;
        updateRunUI();
        emit(`发送失败：${e.message}\n`, true);
      }
      return;
    }
    state.running = false;
    updateRunUI();
    emit('尚未连接到终端服务，请点击「重连」重试。\n', true);
  }

  function runCd(target) {
    if (state.degraded) {
      // 单命令模式没有长连接会话，用 cd && pwd 取得真实路径
      runFallback(`cd ${target} && pwd`, true);
      return;
    }
    if (!socket || socket.readyState !== 1) {
      printLine('尚未连接到终端服务，请稍后重试。', 'meta error');
      return;
    }
    try {
      socket.send(JSON.stringify({ t: 'cd', d: target }));
    } catch (e) {
      printLine(`切换目录失败：${e.message}`, 'meta error');
    }
  }

  async function runFallback(cmd, isCd) {
    const controller = new AbortController();
    fallbackAbort = controller;
    state.running = true;
    updateRunUI();
    try {
      const res = await LD.post('/api/term/exec',
        { cmd, cwd: state.cwd, timeoutMs: 30000 },
        { signal: controller.signal });
      if (res.stdout) emit(res.stdout, false);
      if (res.stderr) emit(res.stderr, true);
      if (res.cwd) setCwd(res.cwd, true);
      if (isCd && !res.cwd && res.stdout) setCwd(res.stdout.trim(), true);
      if (res.ok === false && !res.stdout && !res.stderr) {
        emit('命令执行失败或被终止。\n', true);
      }
      finishCommand(typeof res.code === 'number' ? res.code : -1, res.ms, res.ok === false);
    } catch (e) {
      if (e && e.name === 'AbortError') {
        printLine('^C 已取消（服务端可能仍在执行该命令）', 'meta');
      } else if (!e || e.status !== 401) {
        emit(`${e && e.message ? e.message : '执行失败'}\n`, true);
      }
      finishCommand(-1, 0, true);
    } finally {
      fallbackAbort = null;
      state.running = false;
      updateRunUI();
    }
  }

  function cancel() {
    if (!state.running) {
      LD.toast('当前没有正在执行的命令');
      return;
    }
    if (state.degraded) {
      if (fallbackAbort) {
        try { fallbackAbort.abort(); } catch (_) { /* 忽略 */ }
      }
      LD.post('/api/term/cancel', {}).catch(() => { /* 服务端可能已自行结束 */ });
      return;
    }
    if (socket && socket.readyState === 1) {
      try { socket.send(JSON.stringify({ t: 'cancel' })); } catch (_) { /* 忽略 */ }
    }
    // 服务端若没有回 exit，4 秒后强制恢复输入，避免界面卡在“执行中”
    clearCancelGuard();
    cancelGuard = LD.later(() => {
      cancelGuard = 0;
      if (state.running) finishCommand(-1, 0, true);
    }, 4000);
  }

  function clearScreen() {
    if (!state.degraded && socket && socket.readyState === 1) {
      try { socket.send(JSON.stringify({ t: 'clear' })); } catch (_) { /* 忽略 */ }
    }
    els.lines.innerHTML = '';
    els.cur.innerHTML = '';
    buffer.clear();
    updateRunUI();
  }

  /* ===================================================================
     输入交互
     =================================================================== */

  function historyUp() {
    if (!state.history.length) return;
    if (state.histIndex === state.history.length) state.draft = els.input.value;
    state.histIndex = Math.max(0, state.histIndex - 1);
    els.input.value = state.history[state.histIndex] || '';
    els.input.setSelectionRange(els.input.value.length, els.input.value.length);
  }

  function historyDown() {
    if (state.histIndex >= state.history.length) return;
    state.histIndex = Math.min(state.history.length, state.histIndex + 1);
    els.input.value = state.histIndex === state.history.length
      ? state.draft
      : (state.history[state.histIndex] || '');
    els.input.setSelectionRange(els.input.value.length, els.input.value.length);
  }

  function focusInput() {
    if (document.activeElement !== els.input) els.input.focus();
  }

  function bind() {
    LD.on(els.form, 'submit', (event) => {
      event.preventDefault();
      const value = els.input.value;
      els.input.value = '';
      execute(value);
    });

    LD.on(els.input, 'keydown', (event) => {
      if (event.isComposing) return;
      if (event.key === 'ArrowUp' && !event.shiftKey && !event.altKey) {
        event.preventDefault();
        historyUp();
        return;
      }
      if (event.key === 'ArrowDown' && !event.shiftKey && !event.altKey) {
        event.preventDefault();
        historyDown();
        return;
      }
      if (event.ctrlKey && (event.key === 'l' || event.key === 'L')) {
        event.preventDefault();
        clearScreen();
        return;
      }
      if (event.ctrlKey && (event.key === 'c' || event.key === 'C')) {
        event.preventDefault();
        els.input.value = '';
        if (state.running) cancel();
        else printLine(`${state.cwd} $ ^C`, 'meta');
      }
    });

    LD.on(document, 'keydown', (event) => {
      if (event.ctrlKey && (event.key === 'l' || event.key === 'L')) {
        const tag = (event.target && event.target.tagName) || '';
        if (tag === 'INPUT' || tag === 'TEXTAREA') return;
        event.preventDefault();
        clearScreen();
      }
    });

    LD.on(els.stop, 'click', () => cancel());

    LD.on(document, 'click', (event) => {
      const actBtn = event.target.closest('[data-term-act]');
      if (actBtn) {
        const act = actBtn.dataset.termAct;
        if (act === 'clear') clearScreen();
        else if (act === 'reconnect') reconnect();
        else if (act === 'font-up') applyFont(1);
        else if (act === 'font-down') applyFont(-1);
        focusInput();
        return;
      }
      const quick = event.target.closest('[data-quick]');
      if (quick) {
        if (state.running) { LD.toast('请等待当前命令执行完成', 'error'); return; }
        execute(quick.dataset.quick);
        focusInput();
      }
    });

    LD.on(els.body, 'click', () => {
      // 点击终端区聚焦输入框，但不要打断文本选择
      const selection = window.getSelection();
      if (selection && String(selection).length) return;
      focusInput();
    });
  }

  function renderQuick() {
    els.quick.innerHTML = QUICK_COMMANDS.map((cmd) => (
      `<button class="term-chip" type="button" data-quick="${LD.esc(cmd)}" title="执行 ${LD.esc(cmd)}">${LD.esc(cmd)}</button>`
    )).join('');
  }

  /* ===================================================================
     初始化
     =================================================================== */

  async function initSession() {
    try {
      const session = await LD.get('/api/term/session');
      if (session && session.cwd) setCwd(session.cwd, true);
      if (session && Array.isArray(session.history) && session.history.length) {
        state.history = session.history.slice(-200);
        state.histIndex = state.history.length;
      }
      if (session && session.shell) els.prompt.title = `${session.shell} · ${state.cwd}`;
    } catch (e) {
      if (e && e.status === 401) {
        // 登录闸门已经显示，等用户验证后刷新页面
        setStatus('offline');
        return;
      }
      // 接口不可用时仍然尝试建立 WS；WS 失败会再降级
    }
    connect();
  }

  function init() {
    LD.nav.mount('terminal');
    readFont();
    renderQuick();
    bind();
    LD.hydrate(document);

    printLine('LanDrop Web 终端 · 命令在手机本机执行，支持管道、重定向与 &&', 'meta');
    printLine('快捷键：↑/↓ 历史命令，Ctrl+L 清屏，Ctrl+C 取消当前命令。', 'meta');
    printLine('', 'meta');

    updateRunUI();
    setStatus('connecting');
    initSession();

    LD.onUnload(() => {
      state.unloading = true;
      clearCancelGuard();
      if (reconnectTimer) { clearTimeout(reconnectTimer); reconnectTimer = 0; }
      stopPing();
      const ws = socket;
      socket = null;
      if (ws) { try { ws.close(); } catch (_) { /* 已关闭 */ } }
      if (fallbackAbort) { try { fallbackAbort.abort(); } catch (_) { /* 忽略 */ } }
    });
  }

  LD.ready(init);
})();
