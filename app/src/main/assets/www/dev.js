/* =========================================================================
   LanDrop · 开发页 /dev
   A 运行环境 · B 代码速测 · C 接口调试台 · D 项目 · E 站点
   所有数据均来自 docs/API.md 中定义的真实接口。
   ========================================================================= */
(() => {
  'use strict';

  const LD = window.LD;
  const $ = (sel, root = document) => root.querySelector(sel);
  const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));

  const els = {
    // 运行环境
    envSummary: $('#envSummary'),
    envGrid: $('#envGrid'),
    envPaths: $('#envPaths'),
    envRefresh: $('#envRefresh'),
    // 代码速测
    runLang: $('#runLang'),
    runLangHint: $('#runLangHint'),
    runCode: $('#runCode'),
    runStdin: $('#runStdin'),
    runTimeout: $('#runTimeout'),
    runCwd: $('#runCwd'),
    runGo: $('#runGo'),
    runCancelBtn: $('#runCancelBtn'),
    runResult: $('#runResult'),
    // 接口调试
    httpMethod: $('#httpMethod'),
    httpUrl: $('#httpUrl'),
    httpSend: $('#httpSend'),
    hdrRows: $('#hdrRows'),
    hdrAdd: $('#hdrAdd'),
    httpBody: $('#httpBody'),
    httpResult: $('#httpResult'),
    httpHistory: $('#httpHistory'),
    histRefresh: $('#histRefresh'),
    // 项目
    projSummary: $('#projSummary'),
    projName: $('#projName'),
    projKind: $('#projKind'),
    projCreate: $('#projCreate'),
    projRefresh: $('#projRefresh'),
    projList: $('#projList'),
    projRunning: $('#projRunning'),
    preview: $('#devPreview'),
    previewName: $('#previewName'),
    previewUrl: $('#previewUrl'),
    previewOpen: $('#previewOpen'),
    previewFrame: $('#previewFrame'),
    previewClose: $('#previewClose'),
    // 站点
    siteSummary: $('#siteSummary'),
    siteList: $('#siteList'),
    siteRefresh: $('#siteRefresh'),
    siteCreate: $('#siteCreate'),
    siteUpload: $('#siteUpload'),
    siteZipInput: $('#siteZipInput'),
    siteEditor: $('#siteEditor'),
    siteEditorName: $('#siteEditorName'),
    siteEditorHint: $('#siteEditorHint'),
    siteEditorClose: $('#siteEditorClose'),
    siteFiles: $('#siteFiles'),
    siteFilePath: $('#siteFilePath'),
    siteFileSize: $('#siteFileSize'),
    siteFileReload: $('#siteFileReload'),
    siteFileSave: $('#siteFileSave'),
    siteText: $('#siteText'),
  };

  const state = {
    envLoading: false,
    runtimes: null,
    runAbort: null,
    runBusy: false,
    httpBusy: false,
    lastRequest: null,
    lastResponse: null,
    history: [],
    projects: [],
    projectStatus: new Map(),
    previewName: '',
    // 站点
    sites: [],
    sitesLoading: false,
    siteEdit: null,
    siteUploadXhr: null,
    uploadingZip: false,
  };

  /* ------------------------------------------------------------ 小工具 */

  function asArray(data, keys) {
    if (Array.isArray(data)) return data;
    if (data && typeof data === 'object') {
      for (let i = 0; i < keys.length; i += 1) {
        if (Array.isArray(data[keys[i]])) return data[keys[i]];
      }
    }
    return [];
  }

  function textOf(value) {
    return value == null ? '' : String(value);
  }

  function byteLength(str) {
    try { return new TextEncoder().encode(str).length; } catch (_) { return str.length; }
  }

  function emptyBlock(message, iconName) {
    return `<div class="ld-empty">${LD.icon(iconName || 'info')}<div>${LD.esc(message)}</div></div>`;
  }

  function scrollToSection(id) {
    const el = document.getElementById(id);
    if (!el) return;
    el.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  /* ===================================================================
     A · 运行环境
     =================================================================== */

  async function loadEnv(refresh) {
    if (state.envLoading) return;
    state.envLoading = true;
    els.envRefresh.disabled = true;
    els.envSummary.textContent = refresh ? '正在重新探测…' : '正在探测…';
    try {
      const data = await LD.get(`/api/env/runtimes${refresh ? '?refresh=1' : ''}`);
      state.runtimes = data || {};
      renderEnv();
      if (refresh) LD.toast('已完成运行时探测', 'success');
    } catch (e) {
      if (e.status !== 401) {
        els.envSummary.textContent = '探测失败';
        els.envGrid.innerHTML = emptyBlock(e.message, 'warning');
      }
    } finally {
      state.envLoading = false;
      els.envRefresh.disabled = false;
    }
  }

  function renderEnv() {
    const items = asArray(state.runtimes, ['items']);
    const found = items.filter((item) => item && item.found).length;
    els.envSummary.textContent = items.length
      ? `${found}/${items.length} 个运行时可用`
      : '没有返回运行时信息';

    if (!items.length) {
      els.envGrid.innerHTML = emptyBlock('未获取到运行时列表', 'computer');
      return;
    }

    els.envGrid.innerHTML = items.map(renderRuntimeCard).join('');

    const paths = asArray(state.runtimes, ['searchPaths']);
    els.envPaths.textContent = paths.length
      ? `搜索路径：${paths.join('、')}`
      : '';
  }

  function renderRuntimeCard(item) {
    const id = textOf(item.id);
    const label = textOf(item.label) || id;
    const found = !!item.found;
    const version = textOf(item.version);
    const hint = textOf(item.hint);
    const path = textOf(item.path);
    const builtin = !!item.builtin;

    const pathForm = found || builtin ? '' : `
      <div class="rt-path">
        <input class="ld-input" type="text" spellcheck="false"
               data-rt-input="${LD.esc(id)}" placeholder="解释器路径">
        <button class="ld-btn sm" type="button" data-rt-save="${LD.esc(id)}">保存</button>
      </div>`;

    return `<div class="rt-card ${found || builtin ? '' : 'missing'}">
      <div class="rt-head">
        <span class="rt-name">${LD.esc(label)}</span>
        ${builtin ? '<span class="ld-badge accent">内置</span>' : ''}
        <span class="ld-badge ${found || builtin ? 'ok' : 'err'}">${found || builtin ? '可用' : '未找到'}</span>
      </div>
      ${version ? `<div class="rt-meta">${LD.esc(version)}</div>` : ''}
      ${path ? `<div class="rt-meta">${LD.esc(path)}</div>` : ''}
      ${!found && hint ? `<div class="rt-hint">${LD.esc(hint)}</div>` : ''}
      ${pathForm}
    </div>`;
  }

  async function saveInterpreter(id, rawPath) {
    const path = String(rawPath || '').trim();
    if (!path) {
      LD.toast('请先填写解释器路径', 'error');
      return;
    }
    try {
      await LD.post('/api/env/interpreter', { id, path });
      LD.toast('已保存解释器路径', 'success');
      await loadEnv(true);
    } catch (e) {
      if (e.status !== 401) LD.toast(e.message, 'error');
    }
  }

  /* ===================================================================
     B · 代码速测
     =================================================================== */

  const RUN_HINTS = {
    sh: 'Shell 由系统提供，无需安装',
    js: '内置 Rhino 引擎，无需安装',
    python: '需要 Python 解释器；未探测到可在「运行环境」填写路径',
    node: '需要 Node.js 解释器；未探测到可在「运行环境」填写路径',
    html: 'HTML 只生成预览，不在手机上执行',
  };

  const RUN_PLACEHOLDERS = {
    sh: 'echo "hello from LanDrop"\nuname -a\ndf -h',
    js: 'print("hello from Rhino");\nconsole.log(1 + 1);',
    python: 'print("hello")',
    node: "console.log('hello');",
    html: '<h1>Hello</h1>\n<p>本地预览，不执行脚本</p>',
  };

  function currentLang() {
    return els.runLang.value;
  }

  function syncRunLang() {
    const lang = currentLang();
    els.runLangHint.textContent = RUN_HINTS[lang] || '';
    els.runCode.placeholder = RUN_PLACEHOLDERS[lang] || '在此输入代码';
  }

  function setRunBusy(busy) {
    state.runBusy = busy;
    els.runGo.disabled = busy;
    els.runCancelBtn.classList.toggle('hidden', !busy);
  }

  async function runCode() {
    if (state.runBusy) return;
    const code = els.runCode.value;
    if (!code.trim()) {
      LD.toast('请先输入代码', 'error');
      els.runCode.focus();
      return;
    }
    const lang = currentLang();
    const timeoutRaw = parseInt(els.runTimeout.value, 10);
    const timeoutMs = Math.max(1000, Math.min(120000, Number.isFinite(timeoutRaw) ? timeoutRaw : 30000));
    const cwd = els.runCwd.value.trim();
    const stdin = els.runStdin.value;

    state.runAbort = new AbortController();
    setRunBusy(true);
    els.runResult.innerHTML = '<div class="ld-hint">正在运行…</div>';

    const started = (window.performance && performance.now) ? performance.now() : Date.now();
    try {
      const payload = { lang, code, stdin, timeoutMs };
      if (cwd) payload.cwd = cwd;
      const res = await LD.post('/api/run', payload, { signal: state.runAbort.signal });
      const cost = ((window.performance && performance.now) ? performance.now() : Date.now()) - started;
      renderRunResult(res || {}, lang, code, cost);
    } catch (e) {
      if (e && e.name === 'AbortError') {
        els.runResult.innerHTML = `<div class="ld-hint" style="color:var(--pdf)">已取消运行请求（服务端可能仍在执行该代码）</div>`;
      } else if (!e || e.status !== 401) {
        els.runResult.innerHTML = `<div class="ld-hint" style="color:var(--pdf)">${LD.esc(e && e.message ? e.message : '运行失败')}</div>`;
      }
    } finally {
      state.runAbort = null;
      setRunBusy(false);
    }
  }

  function outputBlock(label, content, isErr) {
    if (!content) return '';
    return `<div class="out-block">
      <div class="out-head">${LD.esc(label)}<span class="ld-badge">${LD.fmt.bytes(byteLength(content))}</span></div>
      <pre class="ld-code wrap"${isErr ? ' style="color:var(--pdf)"' : ''}>${LD.esc(content)}</pre>
    </div>`;
  }

  function renderRunResult(res, lang, code, costMs) {
    const exitCode = typeof res.code === 'number' ? res.code : null;
    const ok = res.ok !== false && (exitCode === null ? true : exitCode === 0);
    const badges = [
      `<span class="ld-badge ${ok ? 'ok' : 'err'}">${exitCode === null ? '完成' : `退出码 ${exitCode}`}</span>`,
      `<span class="ld-badge">耗时 ${LD.fmt.ms(typeof res.ms === 'number' ? res.ms : costMs)}</span>`,
      res.engine ? `<span class="ld-badge accent">${LD.esc(res.engine)}</span>` : '',
      res.truncated ? '<span class="ld-badge warn">输出已截断</span>' : '',
    ].filter(Boolean).join('');

    const stdout = textOf(res.stdout);
    const stderr = textOf(res.stderr);
    const previewSlot = lang === 'html' ? '<div class="out-block" id="htmlPreviewSlot"></div>' : '';

    els.runResult.innerHTML = `
      <div class="run-status">${badges}</div>
      ${previewSlot}
      ${outputBlock('标准输出', stdout, false)}
      ${outputBlock('标准错误', stderr, true)}
      ${!stdout && !stderr ? '<div class="ld-hint">没有输出</div>' : ''}
      ${res.note ? `<div class="ld-hint" style="margin-top:8px">${LD.esc(res.note)}</div>` : ''}`;

    if (lang === 'html') {
      const slot = $('#htmlPreviewSlot', els.runResult);
      if (slot) {
        slot.innerHTML = '<div class="out-head">本地预览<span class="ld-badge">sandbox</span></div>';
        const frame = document.createElement('iframe');
        frame.className = 'html-preview';
        frame.setAttribute('sandbox', 'allow-scripts allow-forms allow-modals');
        frame.setAttribute('title', 'HTML 预览');
        frame.srcdoc = code;
        slot.appendChild(frame);
      }
    }
  }

  /* ===================================================================
     C · 接口调试台
     =================================================================== */

  function addHeaderRow(key = '', value = '') {
    const row = document.createElement('div');
    row.className = 'hdr-row';
    row.innerHTML = `
      <input class="ld-input" type="text" data-hdr-key placeholder="名称" value="${LD.esc(key)}"
             spellcheck="false" aria-label="请求头名称">
      <input class="ld-input" type="text" data-hdr-val placeholder="值" value="${LD.esc(value)}"
             spellcheck="false" aria-label="请求头值">
      <button class="hdr-del" type="button" aria-label="删除该请求头">${LD.icon('close')}</button>`;
    els.hdrRows.appendChild(row);
  }

  function collectHeaders() {
    const headers = {};
    $$('.hdr-row', els.hdrRows).forEach((row) => {
      const key = $('[data-hdr-key]', row).value.trim();
      const value = $('[data-hdr-val]', row).value;
      if (key) headers[key] = value;
    });
    return headers;
  }

  function ensureMethodOption(method) {
    const exists = Array.from(els.httpMethod.options).some((opt) => opt.value === method);
    if (!exists) {
      const opt = document.createElement('option');
      opt.value = method;
      opt.textContent = method;
      els.httpMethod.appendChild(opt);
    }
  }

  async function sendHttpRequest() {
    if (state.httpBusy) return;
    const url = els.httpUrl.value.trim();
    if (!url) {
      LD.toast('请填写请求地址', 'error');
      els.httpUrl.focus();
      return;
    }
    const method = els.httpMethod.value;
    const headers = collectHeaders();
    const body = (method === 'GET' || method === 'HEAD') ? '' : els.httpBody.value;

    state.httpBusy = true;
    els.httpSend.disabled = true;
    els.httpResult.innerHTML = '<div class="ld-hint" style="margin-top:12px">请求中…</div>';

    state.lastRequest = { method, url, headers, body };
    try {
      const res = await LD.post('/api/http/request', {
        method, url, headers, body, timeoutMs: 20000,
      });
      state.lastResponse = res || {};
      renderHttpResponse(state.lastResponse);
      loadHttpHistory();
    } catch (e) {
      if (!e || e.status !== 401) {
        els.httpResult.innerHTML = `
          <div class="resp-meta"><span class="ld-badge err">请求失败</span></div>
          <div class="ld-hint">${LD.esc(e && e.message ? e.message : '未知错误')}</div>`;
      }
    } finally {
      state.httpBusy = false;
      els.httpSend.disabled = false;
    }
  }

  function renderHttpResponse(res) {
    const status = Number(res.status) || 0;
    const statusCls = status >= 200 && status < 300 ? 'ok' : (status >= 300 && status < 400 ? 'warn' : 'err');
    const bodyText = textOf(res.body);
    let parsed = null;
    let isJson = false;
    if (bodyText.trim()) {
      try { parsed = JSON.parse(bodyText); isJson = true; } catch (_) { isJson = false; }
    }

    const headerEntries = Object.entries(res.headers || {});
    const headerHtml = headerEntries.length
      ? `<dl class="ld-kv">${headerEntries.map(([key, value]) => (
        `<dt>${LD.esc(key)}</dt><dd>${LD.esc(textOf(value))}</dd>`
      )).join('')}</dl>`
      : '<div class="ld-hint">没有返回响应头</div>';

    const bodyHtml = isJson
      ? `<div class="json">${jsonTreeHtml(parsed, 4)}</div>`
      : `<pre class="ld-code wrap">${LD.esc(bodyText || '（空响应体）')}</pre>`;

    els.httpResult.innerHTML = `
      <div class="resp-meta">
        <span class="ld-badge ${statusCls}">${status} ${LD.esc(textOf(res.statusText))}</span>
        <span class="ld-badge">${LD.fmt.ms(res.ms)}</span>
        <span class="ld-badge">${LD.fmt.bytes(Number(res.size) || byteLength(bodyText))}</span>
        ${res.truncated ? '<span class="ld-badge warn">响应体已截断</span>' : ''}
        <button class="ld-btn xs outline" type="button" data-copy-curl>复制为 curl</button>
      </div>
      <div class="resp-tabs">
        <button class="resp-tab active" type="button" data-resp-tab="body">响应体${isJson ? '（JSON）' : ''}</button>
        <button class="resp-tab" type="button" data-resp-tab="headers">响应头 ${headerEntries.length}</button>
      </div>
      <div class="resp-body" data-pane="body">${bodyHtml}</div>
      <div class="resp-body hidden" data-pane="headers">${headerHtml}</div>`;
  }

  /** JSON 折叠树：对象/数组可展开，深层默认收起 */
  function jsonTreeHtml(value, depth) {
    if (value === null) return '<span class="j-null">null</span>';
    if (Array.isArray(value)) {
      if (!value.length) return '<span>[]</span>';
      if (depth <= 0) return `<span>[${value.length} 项]</span>`;
      const slice = value.slice(0, 200);
      const rows = slice.map((item) => `<div class="j-line">${jsonTreeHtml(item, depth - 1)}</div>`).join('');
      const more = value.length > slice.length
        ? `<div class="j-line j-null">… 还有 ${value.length - slice.length} 项</div>` : '';
      return `<details open><summary>[${value.length} 项]</summary><div class="j-children">${rows}${more}</div></details>`;
    }
    if (typeof value === 'object') {
      const keys = Object.keys(value);
      if (!keys.length) return '<span>{}</span>';
      if (depth <= 0) return `<span>{${keys.length} 个字段}</span>`;
      const slice = keys.slice(0, 200);
      const rows = slice.map((key) => (
        `<div class="j-line"><span class="j-key">${LD.esc(key)}</span>: ${jsonTreeHtml(value[key], depth - 1)}</div>`
      )).join('');
      const more = keys.length > slice.length
        ? `<div class="j-line j-null">… 还有 ${keys.length - slice.length} 个字段</div>` : '';
      return `<details ${depth >= 3 ? 'open' : ''}><summary>{${keys.length} 个字段}</summary><div class="j-children">${rows}${more}</div></details>`;
    }
    if (typeof value === 'string') return `<span class="j-str">"${LD.esc(value)}"</span>`;
    if (typeof value === 'number') return `<span class="j-num">${String(value)}</span>`;
    if (typeof value === 'boolean') return `<span class="j-bool">${String(value)}</span>`;
    return `<span>${LD.esc(String(value))}</span>`;
  }

  function buildCurl(req) {
    if (!req) return '';
    const quote = (value) => `'${String(value).replace(/'/g, "'\\''")}'`;
    const parts = [`curl -X ${req.method} ${quote(req.url)}`];
    Object.entries(req.headers || {}).forEach(([key, value]) => {
      parts.push(`-H ${quote(`${key}: ${value}`)}`);
    });
    if (req.body) parts.push(`--data-raw ${quote(req.body)}`);
    return parts.join(' \\\n  ');
  }

  async function copyCurl() {
    if (!state.lastRequest) {
      LD.toast('还没有发送过请求', 'error');
      return;
    }
    await LD.copy(buildCurl(state.lastRequest), '已复制 curl 命令');
  }

  async function loadHttpHistory() {
    try {
      const data = await LD.get('/api/http/history');
      state.history = asArray(data, ['items', 'history']).slice(0, 20);
      renderHttpHistory();
    } catch (e) {
      if (e.status !== 401) {
        els.httpHistory.innerHTML = emptyBlock(e.message, 'schedule');
      }
    }
  }

  function renderHttpHistory() {
    if (!state.history.length) {
      els.httpHistory.innerHTML = '<div class="ld-hint">暂无历史记录，发送请求后会出现在这里。</div>';
      return;
    }
    els.httpHistory.innerHTML = state.history.map((item, index) => {
      const status = Number(item.status) || 0;
      const cls = status >= 200 && status < 300 ? 'ok' : (status >= 300 && status < 400 ? 'warn' : 'err');
      return `<button class="hist-row" type="button" data-hist="${index}" title="回填该请求">
        <span class="ld-badge">${LD.esc(textOf(item.method) || 'GET')}</span>
        <span class="hist-url">${LD.esc(textOf(item.url))}</span>
        <span class="hist-meta">${status ? `<span class="ld-badge ${cls}">${status}</span>` : ''}
          ${typeof item.ms === 'number' ? LD.fmt.ms(item.ms) : ''}</span>
        <span class="hist-meta">${item.at ? LD.fmt.time(item.at) : ''}</span>
      </button>`;
    }).join('');
  }

  function fillFromHistory(index) {
    const item = state.history[index];
    if (!item) return;
    const method = textOf(item.method || 'GET').toUpperCase();
    ensureMethodOption(method);
    els.httpMethod.value = method;
    els.httpUrl.value = textOf(item.url);
    LD.toast('已回填方法与地址，可重新发送');
  }

  /* ===================================================================
     D · 项目
     =================================================================== */

  const KIND_LABEL = { static: '静态', node: 'Node 服务', python: 'Python 服务', api: '内置 API' };

  function projectPreviewUrl(name) {
    return `/p/${encodeURIComponent(name)}/`;
  }

  /** 服务端返回本机回环地址时，换成当前访问所用的主机名 */
  function normalizeLocalUrl(url) {
    if (!url) return '';
    try {
      const parsed = new URL(url, location.href);
      if ((parsed.hostname === '127.0.0.1' || parsed.hostname === 'localhost')
        && location.hostname && location.hostname !== parsed.hostname) {
        parsed.hostname = location.hostname;
      }
      return parsed.toString();
    } catch (_) {
      return url;
    }
  }

  async function loadProjects() {
    try {
      const list = await LD.get('/api/project/list');
      state.projects = asArray(list, ['items', 'projects']);
      try {
        const status = await LD.get('/api/project/status');
        state.projectStatus = new Map(
          asArray(status, ['running', 'items', 'projects'])
            .filter((item) => item && (item.name || item.id))
            .map((item) => [textOf(item.name || item.id), item]),
        );
      } catch (_) {
        state.projectStatus = new Map();
      }
      renderProjects();
    } catch (e) {
      if (e.status !== 401) {
        els.projSummary.textContent = '读取失败';
        els.projList.innerHTML = emptyBlock(e.message, 'warning');
      }
    }
  }

  function formatUptime(sec) {
    const n = Number(sec);
    if (!Number.isFinite(n) || n <= 0) return '';
    if (n < 60) return `${Math.round(n)} 秒`;
    if (n < 3600) return `${Math.round(n / 60)} 分钟`;
    return `${(n / 3600).toFixed(1)} 小时`;
  }

  function renderProjects() {
    const runningCount = state.projectStatus.size;
    els.projSummary.textContent = runningCount
      ? `${runningCount} 个项目运行中`
      : '暂无运行中的项目';
    renderRunningProjects();

    if (!state.projects.length) {
      els.projList.innerHTML = '<div class="ld-hint">还没有项目。填写名称并选择类型即可创建。</div>';
      return;
    }

    els.projList.innerHTML = state.projects.map((item) => {
      const isName = typeof item === 'string';
      const record = isName ? {} : (item || {});
      const name = textOf(isName ? item : (record.name || record.id));
      const kind = textOf(isName ? 'static' : (record.kind || record.type || 'static'));
      const run = state.projectStatus.get(name);
      // /api/project/list 自身也带 running/url/port，node/python 之外的静态项目只会出现在这里
      const isRunning = !!run || record.running === true;
      const port = (run && run.port) || record.port || 0;
      const url = (run && run.url) || textOf(record.url);
      const uptime = run ? formatUptime(run.uptimeSec) : '';
      const files = typeof record.files === 'number' ? `${record.files} 个文件` : '';
      return `<div class="proj-row">
        <span class="proj-name">${LD.icon('folder')}<b>${LD.esc(name)}</b></span>
        <span class="ld-badge">${LD.esc(KIND_LABEL[kind] || kind)}</span>
        ${isRunning ? `<span class="ld-badge ok">运行中${port ? ` :${LD.esc(textOf(port))}` : ''}</span>` : ''}
        ${uptime ? `<span class="ld-badge">${LD.esc(uptime)}</span>` : ''}
        ${files ? `<span class="ld-badge">${LD.esc(files)}</span>` : ''}
        <span class="proj-actions">
          <button class="ld-btn xs outline" type="button" data-proj="preview" data-name="${LD.esc(name)}">预览</button>
          ${isRunning
    ? `<button class="ld-btn xs danger" type="button" data-proj="stop" data-name="${LD.esc(name)}">停止</button>`
    : `<button class="ld-btn xs" type="button" data-proj="start" data-name="${LD.esc(name)}">启动</button>`}
          <button class="ld-btn xs danger" type="button" data-proj="delete" data-name="${LD.esc(name)}">删除</button>
        </span>
      </div>`;
    }).join('');
  }

  /** 运行中项目的端口与可访问地址 */
  function renderRunningProjects() {
    const entries = Array.from(state.projectStatus.values());
    if (!entries.length) {
      els.projRunning.innerHTML = '';
      return;
    }
    els.projRunning.innerHTML = `<div class="ld-hint" style="margin-bottom:8px">运行中：${entries.map((item) => {
      const name = LD.esc(textOf(item.name || item.id));
      const port = item.port ? ` :${LD.esc(textOf(item.port))}` : '';
      const url = normalizeLocalUrl(textOf(item.url));
      const link = url
        ? ` <a class="proj-url" href="${LD.esc(url)}" target="_blank" rel="noopener">${LD.esc(url)}</a>`
        : '';
      return `<span class="proj-live">${name}${port}${link}</span>`;
    }).join(' · ')}</div>`;
  }

  async function createProject() {
    const name = els.projName.value.trim();
    const kind = els.projKind.value;
    if (!/^[A-Za-z0-9][A-Za-z0-9._-]{0,39}$/.test(name)) {
      LD.toast('项目名需以字母或数字开头，只能包含字母、数字、点、下划线与连字符', 'error');
      els.projName.focus();
      return;
    }
    els.projCreate.disabled = true;
    try {
      await LD.post('/api/project/create', { name, kind });
      els.projName.value = '';
      LD.toast('项目已创建', 'success');
      await loadProjects();
    } catch (e) {
      if (e.status !== 401) LD.toast(e.message, 'error');
    } finally {
      els.projCreate.disabled = false;
    }
  }

  async function startProject(name) {
    try {
      const res = await LD.post('/api/project/start', { name });
      const info = (res && res.project) || res || {};
      await loadProjects();
      const url = normalizeLocalUrl(info.url || projectPreviewUrl(name));
      openPreview(name, url);
      LD.toast(info.port ? `已启动 ${name}（端口 ${info.port}）` : `已启动 ${name}`, 'success');
    } catch (e) {
      if (e.status !== 401) LD.toast(e.message, 'error');
    }
  }

  async function stopProject(name) {
    try {
      await LD.post('/api/project/stop', { name });
      LD.toast(`已停止 ${name}`, 'success');
      await loadProjects();
      if (state.previewName === name) closePreview();
    } catch (e) {
      if (e.status !== 401) LD.toast(e.message, 'error');
    }
  }

  async function deleteProject(name) {
    const ok = await LD.confirm({
      title: '删除项目',
      message: `确定删除项目「${name}」？项目目录及其中的文件会一并删除，且无法恢复。`,
      confirmText: '删除',
      danger: true,
    });
    if (!ok) return;
    try {
      await LD.post('/api/project/delete', { name });
      LD.toast('项目已删除', 'success');
      if (state.previewName === name) closePreview();
      await loadProjects();
    } catch (e) {
      if (e.status !== 401) LD.toast(e.message, 'error');
    }
  }

  function openPreview(name, url) {
    const target = normalizeLocalUrl(url || projectPreviewUrl(name));
    state.previewName = name;
    els.previewName.textContent = name;
    els.previewUrl.textContent = target;
    els.previewUrl.title = target;
    els.previewOpen.href = target;
    els.previewFrame.src = target;
    els.preview.classList.add('on');
    els.preview.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
  }

  function closePreview() {
    state.previewName = '';
    els.previewFrame.src = 'about:blank';
    els.preview.classList.remove('on');
  }

  /* ===================================================================
     E · 站点
     站点目录：<共享目录>/.landrop/sites/<名字>/，由内置服务器以 /s/<名字>/ 提供。
     源码包先 PUT 到 /.landrop/tmp，再由 /api/site/deploy 解压部署。
     =================================================================== */

  const SITE_TEMPLATES = [
    { id: 'landing', label: '单页介绍' },
    { id: 'docs', label: '文档站' },
    { id: 'playground', label: 'Playground' },
    { id: 'blank', label: '空白页' },
  ];

  // 与 Sites.sanitizeName 保持一致：字母、数字、汉字、点、下划线、短横线，且不能以点开头
  const SITE_NAME_RE = /^[A-Za-z0-9\u4e00-\u9fa5][A-Za-z0-9._\-\u4e00-\u9fa5]{0,47}$/;

  const SITE_UPLOAD_HINT = {
    403: '服务器处于只读模式，或权限不足',
    409: '临时目录里已有同名压缩包，请重试',
    411: '上传缺少长度信息',
    413: '压缩包超过服务端限制',
    507: '设备存储空间不足',
  };

  function parseJson(text) {
    try { return JSON.parse(text); } catch (_) { return null; }
  }

  /** 请求失败统一提示；401 由 LD.showAuth 弹登录闸门，不重复提示 */
  function notifyRequestError(e, fallback) {
    if (e && e.status === 401) return;
    LD.toast((e && e.message) || fallback, 'error');
  }

  function siteUrlOf(record) {
    const url = textOf(record && record.url);
    if (url) return url;
    const name = textOf(record && record.name);
    return `/s/${encodeURIComponent(name)}/`;
  }

  /** 相对时间：不显示裸时间戳 */
  function siteRelativeTime(value) {
    const ts = Number(value);
    if (!Number.isFinite(ts) || ts <= 0) return '';
    const diff = Date.now() - ts;
    if (diff < 60 * 1000) return '刚刚';
    if (diff < 3600 * 1000) return `${Math.floor(diff / 60000)} 分钟前`;
    if (diff < 86400 * 1000) return `${Math.floor(diff / 3600000)} 小时前`;
    return `${Math.floor(diff / 86400000)} 天前`;
  }

  /** 临时站点剩余时间（expiresAt 是毫秒时间戳） */
  function siteStatusText(record) {
    if (!record || record.ephemeral !== true) return '长期';
    const expiresAt = Number(record.expiresAt);
    if (!Number.isFinite(expiresAt) || expiresAt <= 0) return '临时';
    const left = expiresAt - Date.now();
    if (left <= 0) return '即将清理';
    const minutes = Math.ceil(left / 60000);
    if (minutes <= 1) return '剩余不到 1 分钟';
    return `剩余 ${minutes} 分钟`;
  }

  function siteNameProblem(name) {
    if (!name) return '请填写站点名字';
    if (!SITE_NAME_RE.test(name)) {
      return '名字需以字母、数字或汉字开头，只能包含字母、数字、汉字、点、下划线与短横线（最多 48 字）';
    }
    return '';
  }

  /** 由 zip 文件名推导默认站点名 */
  function siteDefaultName(fileName) {
    const base = textOf(fileName).replace(/\.zip$/i, '').trim();
    const cleaned = base
      .replace(/[^A-Za-z0-9._\-\u4e00-\u9fa5]+/g, '-')
      .replace(/^[.\-]+/, '')
      .slice(0, 48);
    return cleaned || 'site';
  }

  async function loadSites() {
    if (state.sitesLoading) return;
    state.sitesLoading = true;
    if (els.siteRefresh) els.siteRefresh.disabled = true;
    try {
      const data = await LD.get('/api/site/list');
      state.sites = asArray(data, ['sites']);
      renderSites();
    } catch (e) {
      notifyRequestError(e, '读取站点列表失败');
      els.siteSummary.textContent = '读取站点列表失败';
      els.siteList.innerHTML = emptyBlock((e && e.message) || '读取站点列表失败', 'warning');
    } finally {
      state.sitesLoading = false;
      if (els.siteRefresh) els.siteRefresh.disabled = false;
    }
  }

  /** 创建 / 删除 / 部署的响应里都带最新的 sites 列表，直接复用 */
  function applySitesPayload(res) {
    if (res && Array.isArray(res.sites)) {
      state.sites = res.sites;
      renderSites();
      return;
    }
    loadSites();
  }

  function renderSites() {
    const sites = state.sites.filter((item) => item && typeof item === 'object');
    const ephemeralCount = sites.filter((item) => item.ephemeral === true).length;
    els.siteSummary.textContent = sites.length
      ? `共 ${sites.length} 个站点${ephemeralCount ? `，其中 ${ephemeralCount} 个临时站点` : ''}`
      : '';

    if (!sites.length) {
      els.siteList.innerHTML = emptyBlock('还没有站点。用模板新建，或上传 zip 源码包。', 'folder_zip');
      return;
    }
    els.siteList.innerHTML = sites.map(renderSiteRow).join('');
  }

  function renderSiteRow(site) {
    const name = textOf(site.name);
    const url = siteUrlOf(site);
    const files = Number(site.files);
    const ephemeral = site.ephemeral === true;
    const updated = siteRelativeTime(site.updated);
    return `<div class="site-row">
      <span class="site-name">${LD.icon('language')}<b>${LD.esc(name)}</b></span>
      ${Number.isFinite(files) ? `<span class="ld-badge">${files} 个文件</span>` : ''}
      <span class="ld-badge">${LD.esc(LD.fmt.bytes(Number(site.bytes)))}</span>
      <span class="ld-badge ${ephemeral ? 'warn' : 'ok'}">${LD.esc(siteStatusText(site))}</span>
      ${updated ? `<span class="site-meta">更新于 ${LD.esc(updated)}</span>` : ''}
      <span class="site-actions">
        <a class="ld-btn xs outline" href="${LD.esc(url)}" target="_blank" rel="noopener"
           title="在新标签打开 ${LD.esc(url)}">${LD.icon('open_in_new')}预览</a>
        <button class="ld-btn xs outline" type="button" data-site="edit" data-name="${LD.esc(name)}">${LD.icon('edit')}编辑</button>
        <button class="ld-btn xs danger" type="button" data-site="delete" data-name="${LD.esc(name)}">${LD.icon('delete')}删除</button>
      </span>
    </div>`;
  }

  /* ---------------------------------------------------------- 新建 / 删除 */

  function openCreateSiteDialog() {
    const options = SITE_TEMPLATES.map(
      (item) => `<option value="${item.id}">${LD.esc(item.label)}</option>`,
    ).join('');
    LD.dialog({
      title: '新建站点',
      content: `
        <label class="ld-field">
          <span>站点名字</span>
          <input class="ld-input" data-site-name type="text" placeholder="例如 blog"
                 spellcheck="false" autocomplete="off" autocapitalize="off" aria-label="站点名字">
        </label>
        <label class="ld-field">
          <span>模板</span>
          <select class="ld-select" data-site-template aria-label="模板">${options}</select>
        </label>
        <label class="ld-check" style="margin-top:10px">
          <input type="checkbox" data-site-ephemeral>
          临时站点（2 小时后自动清理）
        </label>
        <p class="ld-hint" style="margin-top:8px">创建后可通过 <code>/s/名字/</code> 访问，也可以直接在这里编辑文件。</p>`,
      actions: [
        { label: '取消', value: null },
        {
          label: '创建',
          primary: true,
          value: async (dialog) => {
            const nameInput = $('[data-site-name]', dialog);
            const name = (nameInput.value || '').trim();
            const template = $('[data-site-template]', dialog).value || 'landing';
            const ephemeral = $('[data-site-ephemeral]', dialog).checked;
            const problem = siteNameProblem(name);
            if (problem) {
              LD.toast(problem, 'error');
              nameInput.focus();
              return undefined;
            }
            try {
              const res = await LD.post('/api/site/create', { name, template, ephemeral });
              applySitesPayload(res);
              LD.toast(`站点 ${textOf(res && res.name) || name} 已创建`, 'success');
              return true;
            } catch (e) {
              if (e && e.status === 401) return false; // 登录闸门已弹出，关掉弹窗避免遮挡
              LD.toast((e && e.message) || '创建站点失败', 'error');
              return undefined; // 保持弹窗，改名后可重试
            }
          },
        },
      ],
      onOpen: (dialog) => {
        const nameInput = $('[data-site-name]', dialog);
        nameInput.focus();
        nameInput.addEventListener('keydown', (event) => {
          if (event.key !== 'Enter' || event.isComposing) return;
          event.preventDefault();
          const submit = $$('.ld-dialog-foot .ld-btn', dialog).pop();
          if (submit) submit.click();
        });
      },
    });
  }

  async function deleteSite(name) {
    const ok = await LD.confirm({
      title: '删除站点',
      message: `确定删除站点「${name}」？站点目录及其中的文件会一并删除，且无法恢复。`,
      confirmText: '删除',
      danger: true,
    });
    if (!ok) return;
    try {
      const res = await LD.post('/api/site/delete', { name });
      applySitesPayload(res);
      if (state.siteEdit && state.siteEdit.name === name) closeSiteEditor(true);
      LD.toast(`站点 ${name} 已删除`, 'success');
    } catch (e) {
      notifyRequestError(e, '删除站点失败');
    }
  }

  /* ---------------------------------------------------------- 上传并部署 */

  function pickZip() {
    if (!els.siteZipInput) return;
    els.siteZipInput.value = '';
    els.siteZipInput.click();
  }

  function handleZipPicked() {
    const input = els.siteZipInput;
    const file = input && input.files && input.files[0];
    if (!file) return;
    // 允许再次选择同一个文件
    input.value = '';
    if (!/\.zip$/i.test(file.name)) {
      LD.toast('请选择 .zip 源码包', 'error');
      return;
    }
    openDeployDialog(file);
  }

  function openDeployDialog(file) {
    const defaultName = siteDefaultName(file.name);
    const done = LD.dialog({
      title: '上传源码包',
      content: `
        <div class="ld-hint" style="margin-bottom:10px">${LD.esc(file.name)} · ${LD.esc(LD.fmt.bytes(file.size))}</div>
        <label class="ld-field">
          <span>站点名字</span>
          <input class="ld-input" data-site-name type="text" value="${LD.esc(defaultName)}"
                 spellcheck="false" autocomplete="off" autocapitalize="off" aria-label="站点名字">
        </label>
        <label class="ld-check" style="margin-top:10px">
          <input type="checkbox" data-site-ephemeral checked>
          临时站点（2 小时后自动清理）
        </label>
        <p class="ld-hint" style="margin-top:8px">先上传到 <code>/.landrop/tmp</code>，再解压部署；同名站点会被拒绝。</p>
        <div class="site-progress hidden" data-site-progress>
          <div class="site-progress-bar"><i data-site-bar></i></div>
          <div class="site-progress-text" data-site-progress-text>准备上传…</div>
        </div>`,
      actions: [
        { label: '取消', value: null },
        { label: '上传并部署', primary: true, value: (dialog) => deployZip(file, dialog) },
      ],
      onOpen: (dialog) => {
        const nameInput = $('[data-site-name]', dialog);
        nameInput.focus();
        nameInput.select();
      },
    });

    // 弹窗被取消或直接关闭时中断仍在进行的上传
    done.then((value) => {
      if (value !== null || !state.siteUploadXhr) return;
      try { state.siteUploadXhr.abort(); } catch (_) { /* 忽略 */ }
    });
  }

  function setSiteProgress(scope, percent, message, failed) {
    const box = $('[data-site-progress]', scope);
    const bar = $('[data-site-bar]', scope);
    const label = $('[data-site-progress-text]', scope);
    if (box) box.classList.remove('hidden');
    if (bar) {
      bar.style.width = `${Math.max(0, Math.min(100, percent))}%`;
      bar.classList.toggle('fail', !!failed);
    }
    if (label) label.textContent = message;
  }

  /** 压缩包在临时目录里用唯一名字，避免上一次失败残留导致 409 */
  function uniqueZipName(name) {
    const stamp = Date.now().toString(36);
    return `${name}-${stamp}.zip`;
  }

  /** PUT /api/upload 原始字节，需要 X-LanDrop-Token 或 Cookie；用 XHR 才能拿到上传进度 */
  function uploadZip(file, zipName, onProgress) {
    return new Promise((resolve, reject) => {
      let xhr;
      try {
        xhr = new XMLHttpRequest();
      } catch (_) {
        reject(new LD.ApiError('当前浏览器不支持带进度的上传', 0));
        return;
      }
      state.siteUploadXhr = xhr;

      const path = encodeURIComponent('/.landrop/tmp');
      const url = `/api/upload?path=${path}&name=${encodeURIComponent(zipName)}`;
      xhr.open('PUT', url, true);
      xhr.withCredentials = true;
      // 与文件站的上传保持一致：原始字节 + Cookie / X-LanDrop-Token
      const headers = LD.authHeaders({ 'Content-Type': 'application/octet-stream' });
      Object.keys(headers).forEach((key) => {
        const value = headers[key];
        if (value == null || value === '') return;
        try { xhr.setRequestHeader(key, String(value)); } catch (_) { /* 个别头名不合法时忽略 */ }
      });

      if (xhr.upload) {
        xhr.upload.onprogress = (event) => {
          if (!event.lengthComputable || !event.total) return;
          const percent = Math.round((event.loaded / event.total) * 100);
          onProgress(Math.max(0, Math.min(100, percent)));
        };
      }

      xhr.onload = () => {
        state.siteUploadXhr = null;
        const data = parseJson(xhr.responseText);
        if (xhr.status >= 200 && xhr.status < 300 && (!data || data.ok !== false)) {
          resolve(data || {});
          return;
        }
        if (xhr.status === 401) LD.showAuth((data && data.error) || '');
        const message = (data && data.error) || SITE_UPLOAD_HINT[xhr.status]
          || `上传失败（HTTP ${xhr.status}）`;
        reject(new LD.ApiError(message, xhr.status, data));
      };
      xhr.onerror = () => {
        state.siteUploadXhr = null;
        reject(new LD.ApiError('上传中断，请确认手机上的 LanDrop 服务仍在运行', 0));
      };
      xhr.onabort = () => {
        state.siteUploadXhr = null;
        reject(new LD.ApiError('已取消上传', 0));
      };

      try {
        xhr.send(file);
      } catch (e) {
        state.siteUploadXhr = null;
        reject(new LD.ApiError((e && e.message) || '上传失败', 0));
      }
    });
  }

  async function deployZip(file, dialog) {
    if (state.uploadingZip) return undefined;
    const nameInput = $('[data-site-name]', dialog);
    const name = (nameInput.value || '').trim();
    const ephemeral = $('[data-site-ephemeral]', dialog).checked;
    const problem = siteNameProblem(name);
    if (problem) {
      LD.toast(problem, 'error');
      nameInput.focus();
      return undefined;
    }

    state.uploadingZip = true;
    const zipName = uniqueZipName(name);
    let percent = 0;
    setSiteProgress(dialog, 0, `上传中… 0%（${LD.fmt.bytes(file.size)}）`, false);
    try {
      await uploadZip(file, zipName, (value) => {
        percent = value;
        setSiteProgress(dialog, value, `上传中… ${value}%（共 ${LD.fmt.bytes(file.size)}）`, false);
      });
      setSiteProgress(dialog, 100, '正在解压部署…', false);
      const res = await LD.post('/api/site/deploy', {
        zip: `/.landrop/tmp/${zipName}`,
        name,
        ephemeral,
      });
      applySitesPayload(res);
      const files = Number(res && res.files);
      LD.toast(
        `已部署 ${textOf(res && res.name) || name}${Number.isFinite(files) ? `（${files} 个文件）` : ''}`,
        'success',
      );
      return true;
    } catch (e) {
      if (e && e.status === 401) return false;
      const message = (e && e.message) || '部署失败';
      setSiteProgress(dialog, percent, `失败：${message}`, true);
      LD.toast(message, 'error');
      return undefined; // 保持弹窗，改名后可重试
    } finally {
      state.uploadingZip = false;
    }
  }

  /* ---------------------------------------------------------- 文件编辑 */

  async function editSite(name) {
    if (state.siteEdit && state.siteEdit.name === name) {
      els.siteEditor.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
      return;
    }
    if (!(await confirmDiscardEdit())) return;
    openSiteEditor(name);
  }

  function openSiteEditor(name) {
    state.siteEdit = { name, files: [], path: '', dirty: false, loading: false, saving: false };
    els.siteEditorName.textContent = name;
    els.siteEditorHint.textContent = '正在读取文件列表…';
    els.siteFiles.innerHTML = '<div class="ld-hint">正在读取文件…</div>';
    els.siteFilePath.textContent = '未选择文件';
    els.siteFileSize.textContent = '';
    els.siteText.value = '';
    els.siteText.disabled = true;
    els.siteText.placeholder = '选择左侧文件后在这里编辑，Ctrl/⌘ + S 保存';
    els.siteFileSave.disabled = true;
    els.siteFileReload.disabled = true;
    els.siteEditor.classList.remove('hidden');
    els.siteEditor.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
    loadSiteTree(name);
  }

  async function loadSiteTree(name) {
    try {
      const data = await LD.get(`/api/site/tree?name=${encodeURIComponent(name)}`);
      if (!state.siteEdit || state.siteEdit.name !== name) return; // 用户已切换站点
      state.siteEdit.files = asArray(data, ['files']);
      renderSiteFiles();
      els.siteEditorHint.textContent = state.siteEdit.files.length
        ? `${state.siteEdit.files.length} 个文件，点选后在右侧编辑`
        : '这个站点目录是空的';
    } catch (e) {
      notifyRequestError(e, '读取文件列表失败');
      if (!state.siteEdit || state.siteEdit.name !== name) return;
      els.siteFiles.innerHTML = emptyBlock((e && e.message) || '读取文件列表失败', 'warning');
      els.siteEditorHint.textContent = '读取失败';
    }
  }

  function renderSiteFiles() {
    const edit = state.siteEdit;
    if (!edit) return;
    const files = edit.files;
    if (!files.length) {
      els.siteFiles.innerHTML = '<div class="ld-hint">没有可编辑的文件</div>';
      return;
    }
    els.siteFiles.innerHTML = files.map((item, index) => {
      const record = item || {};
      const path = textOf(record.path);
      const active = !!path && path === edit.path;
      const size = Number(record.size);
      return `<button class="site-file ${active ? 'on' : ''}" type="button" data-file="${index}"
        title="${LD.esc(path)}" aria-label="编辑 ${LD.esc(path)}"${active ? ' aria-current="true"' : ''}>
        ${LD.icon('description')}
        <span class="sf-path">${LD.esc(path)}</span>
        <span class="sf-size">${Number.isFinite(size) ? LD.esc(LD.fmt.bytes(size)) : ''}</span>
      </button>`;
    }).join('');
  }

  async function pickSiteFile(index) {
    const edit = state.siteEdit;
    if (!edit) return;
    const record = edit.files[index];
    if (!record) return;
    const path = textOf(record.path);
    if (!path || path === edit.path) return;
    if (!(await confirmDiscardEdit())) return;
    loadSiteFile(path);
  }

  async function loadSiteFile(path) {
    const edit = state.siteEdit;
    if (!edit) return;
    const name = edit.name;
    edit.path = path;
    edit.dirty = false;
    edit.loading = true;
    els.siteFilePath.textContent = path;
    els.siteFilePath.title = path;
    els.siteFileSize.textContent = '';
    els.siteFileSave.disabled = true;
    els.siteFileReload.disabled = true;
    els.siteText.value = '';
    els.siteText.disabled = true;
    els.siteText.placeholder = '正在读取…';
    renderSiteFiles();
    try {
      const data = await LD.get(
        `/api/site/file?name=${encodeURIComponent(name)}&path=${encodeURIComponent(path)}`,
      );
      if (!state.siteEdit || state.siteEdit.name !== name || state.siteEdit.path !== path) return;
      const content = textOf(data && data.content);
      const size = siteFileSizeOf(path);
      els.siteText.value = content;
      els.siteText.placeholder = '文件为空，直接输入内容即可';
      els.siteText.disabled = false;
      els.siteFileSave.disabled = false;
      els.siteFileReload.disabled = false;
      els.siteFileSize.textContent = Number.isFinite(size) ? LD.fmt.bytes(size) : LD.fmt.bytes(byteLength(content));
    } catch (e) {
      if (!state.siteEdit || state.siteEdit.name !== name || state.siteEdit.path !== path) return;
      // 后端会拒绝超过 512KB 或二进制的文件，原样显示它的错误信息
      const message = (e && e.message) || '读取文件失败';
      els.siteText.placeholder = message;
      els.siteFileReload.disabled = false;
      notifyRequestError(e, '读取文件失败');
    } finally {
      if (state.siteEdit && state.siteEdit.name === name) state.siteEdit.loading = false;
    }
  }

  function siteFileSizeOf(path) {
    const edit = state.siteEdit;
    if (!edit) return NaN;
    const record = edit.files.find((item) => textOf(item && item.path) === path);
    const size = Number(record && record.size);
    return Number.isFinite(size) ? size : NaN;
  }

  async function confirmDiscardEdit() {
    if (!state.siteEdit || !state.siteEdit.dirty) return true;
    return LD.confirm({
      title: '放弃修改',
      message: `「${state.siteEdit.path}」还有未保存的修改，确定放弃？`,
      confirmText: '放弃修改',
      danger: true,
    });
  }

  async function saveSiteFile() {
    const edit = state.siteEdit;
    if (!edit || !edit.path || edit.saving) return;
    const name = edit.name;
    const path = edit.path;
    const content = els.siteText.value;
    edit.saving = true;
    els.siteFileSave.disabled = true;
    try {
      await LD.post('/api/site/save', { name, path, content });
      if (state.siteEdit !== edit) return;
      edit.dirty = false;
      const record = edit.files.find((item) => textOf(item && item.path) === path);
      if (record) record.size = byteLength(content);
      renderSiteFiles();
      els.siteFileSize.textContent = LD.fmt.bytes(byteLength(content));
      LD.toast(`已保存 ${path}`, 'success');
      loadSites(); // 文件数与大小、更新时间都会变，刷新列表
    } catch (e) {
      notifyRequestError(e, '保存失败');
    } finally {
      edit.saving = false;
      if (state.siteEdit === edit) els.siteFileSave.disabled = false;
    }
  }

  async function reloadSiteFile() {
    const edit = state.siteEdit;
    if (!edit || !edit.path || edit.loading) return;
    const path = edit.path;
    if (!(await confirmDiscardEdit())) return;
    loadSiteFile(path);
  }

  async function closeSiteEditor(force) {
    if (!state.siteEdit) return;
    if (!force && !(await confirmDiscardEdit())) return;
    state.siteEdit = null;
    els.siteEditor.classList.add('hidden');
    els.siteEditorName.textContent = '';
    els.siteEditorHint.textContent = '点选文件后在右侧编辑';
    els.siteFiles.innerHTML = '';
    els.siteFilePath.textContent = '未选择文件';
    els.siteFilePath.title = '';
    els.siteFileSize.textContent = '';
    els.siteText.value = '';
    els.siteText.disabled = true;
    els.siteText.placeholder = '选择左侧文件后在这里编辑，Ctrl/⌘ + S 保存';
    els.siteFileSave.disabled = true;
    els.siteFileReload.disabled = true;
  }

  /* ===================================================================
     事件绑定
     =================================================================== */

  function bind() {
    // 分区跳转
    LD.on(document, 'click', (event) => {
      const jump = event.target.closest('[data-jump]');
      if (jump) scrollToSection(jump.dataset.jump);
    });

    // A 运行环境
    LD.on(els.envRefresh, 'click', () => loadEnv(true));
    LD.on(els.envGrid, 'click', (event) => {
      const btn = event.target.closest('[data-rt-save]');
      if (!btn) return;
      const card = btn.closest('.rt-card');
      const input = card ? $('[data-rt-input]', card) : null;
      saveInterpreter(btn.dataset.rtSave, input ? input.value : '');
    });
    LD.on(els.envGrid, 'keydown', (event) => {
      if (event.key !== 'Enter') return;
      const input = event.target.closest('[data-rt-input]');
      if (!input) return;
      event.preventDefault();
      const card = input.closest('.rt-card');
      const btn = card ? $('[data-rt-save]', card) : null;
      if (btn) saveInterpreter(btn.dataset.rtSave, input.value);
    });

    // B 代码速测
    LD.on(els.runLang, 'change', syncRunLang);
    LD.on(els.runGo, 'click', runCode);
    LD.on(els.runCancelBtn, 'click', () => {
      if (state.runAbort) {
        try { state.runAbort.abort(); } catch (_) { /* 忽略 */ }
      }
    });
    LD.on(els.runCode, 'keydown', (event) => {
      if (event.key !== 'Tab' || event.ctrlKey || event.metaKey || event.altKey) return;
      event.preventDefault();
      const el = els.runCode;
      const start = el.selectionStart;
      const end = el.selectionEnd;
      el.value = `${el.value.slice(0, start)}  ${el.value.slice(end)}`;
      el.selectionStart = start + 2;
      el.selectionEnd = start + 2;
    });
    LD.on(els.runCwd, 'keydown', (event) => {
      if (event.key === 'Enter') { event.preventDefault(); runCode(); }
    });

    // C 接口调试
    LD.on(els.hdrAdd, 'click', () => addHeaderRow());
    LD.on(els.hdrRows, 'click', (event) => {
      const del = event.target.closest('.hdr-del');
      if (!del) return;
      const row = del.closest('.hdr-row');
      if (!row) return;
      if (els.hdrRows.childElementCount > 1) row.remove();
      else {
        $('[data-hdr-key]', row).value = '';
        $('[data-hdr-val]', row).value = '';
      }
    });
    LD.on(els.httpSend, 'click', sendHttpRequest);
    LD.on(els.httpUrl, 'keydown', (event) => {
      if (event.key === 'Enter') { event.preventDefault(); sendHttpRequest(); }
    });
    LD.on(els.httpResult, 'click', (event) => {
      const tab = event.target.closest('[data-resp-tab]');
      if (tab) {
        $$('.resp-tab', els.httpResult).forEach((el) => el.classList.toggle('active', el === tab));
        $$('[data-pane]', els.httpResult).forEach((pane) => {
          pane.classList.toggle('hidden', pane.dataset.pane !== tab.dataset.respTab);
        });
        return;
      }
      if (event.target.closest('[data-copy-curl]')) copyCurl();
    });
    LD.on(els.histRefresh, 'click', loadHttpHistory);
    LD.on(els.httpHistory, 'click', (event) => {
      const row = event.target.closest('[data-hist]');
      if (row) fillFromHistory(Number(row.dataset.hist));
    });

    // D 项目
    LD.on(els.projRefresh, 'click', loadProjects);
    LD.on(els.projCreate, 'click', createProject);
    LD.on(els.projName, 'keydown', (event) => {
      if (event.key === 'Enter') { event.preventDefault(); createProject(); }
    });
    LD.on(els.projList, 'click', (event) => {
      const btn = event.target.closest('[data-proj]');
      if (!btn) return;
      const name = btn.dataset.name;
      const action = btn.dataset.proj;
      if (action === 'preview') {
        const run = state.projectStatus.get(name);
        const record = state.projects.find((item) => textOf(item && item.name) === name) || {};
        openPreview(name, (run && run.url) || textOf(record.url) || projectPreviewUrl(name));
      } else if (action === 'start') startProject(name);
      else if (action === 'stop') stopProject(name);
      else if (action === 'delete') deleteProject(name);
    });
    LD.on(els.previewClose, 'click', closePreview);

    // E 站点
    LD.on(els.siteRefresh, 'click', loadSites);
    LD.on(els.siteCreate, 'click', openCreateSiteDialog);
    LD.on(els.siteUpload, 'click', pickZip);
    LD.on(els.siteZipInput, 'change', handleZipPicked);
    LD.on(els.siteList, 'click', (event) => {
      // 「预览」是普通链接，交给浏览器在新标签打开
      if (event.target.closest('a[href]')) return;
      const btn = event.target.closest('[data-site]');
      if (!btn) return;
      const name = btn.dataset.name;
      const action = btn.dataset.site;
      if (action === 'edit') editSite(name);
      else if (action === 'delete') deleteSite(name);
    });
    LD.on(els.siteFiles, 'click', (event) => {
      const row = event.target.closest('[data-file]');
      if (row) pickSiteFile(Number(row.dataset.file));
    });
    LD.on(els.siteText, 'input', () => {
      if (state.siteEdit) state.siteEdit.dirty = true;
    });
    LD.on(els.siteText, 'keydown', (event) => {
      if (event.key !== 's' && event.key !== 'S') return;
      if (!event.ctrlKey && !event.metaKey) return;
      event.preventDefault();
      saveSiteFile();
    });
    LD.on(els.siteFileSave, 'click', saveSiteFile);
    LD.on(els.siteFileReload, 'click', reloadSiteFile);
    LD.on(els.siteEditorClose, 'click', () => closeSiteEditor(false));

    // 上传中的 XHR 在离开页面时中断（服务端可能仍在接收该请求）
    LD.onUnload(() => {
      if (state.siteUploadXhr) {
        try { state.siteUploadXhr.abort(); } catch (_) { /* 忽略 */ }
      }
    });

    LD.onUnload(() => {
      if (state.runAbort) {
        try { state.runAbort.abort(); } catch (_) { /* 忽略 */ }
      }
      els.previewFrame.src = 'about:blank';
    });
  }

  /* ===================================================================
     初始化
     =================================================================== */

  function init() {
    LD.nav.mount('dev');
    LD.hydrate(document);
    bind();
    syncRunLang();
    addHeaderRow();
    els.httpUrl.value = `${location.origin}/api/status`;

    loadEnv(false);
    loadHttpHistory();
    loadProjects();
    loadSites();
  }

  LD.ready(init);
})();
