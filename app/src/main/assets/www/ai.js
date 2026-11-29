/* =========================================================================
   LanDrop · 内置 AI 助手 /ai
   - 兼容 OpenAI Chat Completions 的服务端 Agent（SSE 流式）
   - 自研轻量 Markdown 渲染、工具调用卡片、SSE 增量解析
   ========================================================================= */
(() => {
  'use strict';

  const LD = window.LD;
  const $ = (sel, root = document) => root.querySelector(sel);
  const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));

  const MSG_KEY = 'landrop.ai.messages';
  const MAX_MESSAGES = 20;

  const els = {
    main: $('#aiMain'),
    model: $('#aiModel'),
    meta: $('#aiMeta'),
    setup: $('#aiSetup'),
    list: $('#aiList'),
    prompts: $('#aiPrompts'),
    input: $('#aiInput'),
    form: $('#aiForm'),
    send: $('#aiSend'),
    foot: $('#aiFoot'),
  };

  const state = {
    config: null,
    configError: '',
    prompts: [],
    messages: loadMessages(),
    streaming: false,
    controller: null,
    userStopped: false,
  };

  // 每次渲染重建，代码块的「复制」按钮通过这些 id 取回内容
  let codeStore = new Map();
  let codeSeq = 0;
  let rafId = 0;

  /* ===================================================================
     消息持久化
     =================================================================== */

  function loadMessages() {
    try {
      const raw = localStorage.getItem(MSG_KEY);
      if (!raw) return [];
      const parsed = JSON.parse(raw);
      if (!Array.isArray(parsed)) return [];
      return parsed
        .filter((msg) => msg && (msg.role === 'user' || msg.role === 'assistant') && typeof msg.content === 'string')
        .slice(-MAX_MESSAGES);
    } catch (_) {
      return [];
    }
  }

  function saveMessages() {
    try {
      const slim = state.messages
        .filter((msg) => msg.role === 'user' || (msg.role === 'assistant' && !!msg.content))
        .slice(-MAX_MESSAGES)
        .map((msg) => ({ role: msg.role, content: msg.content || '' }));
      localStorage.setItem(MSG_KEY, JSON.stringify(slim));
    } catch (_) {
      /* 隐私模式或存储已满时忽略，不影响对话 */
    }
  }

  function trimMessages() {
    while (state.messages.length > MAX_MESSAGES) state.messages.shift();
  }

  /* ===================================================================
     Markdown 渲染（先转义，再按块 / 行内规则还原）
     =================================================================== */

  function mdToHtml(source) {
    const codeBlocks = [];
    let text = String(source || '');

    // 1. 先摘出围栏代码块，避免在代码内容上做行内替换；未闭合时吃到结尾
    text = text.replace(/```([\w+#.-]*)[ \t]*\r?\n?([\s\S]*?)(?:\r?\n?```|$)/g, (match, lang, body) => {
      codeBlocks.push({ lang: String(lang || ''), code: String(body || '').replace(/\r?\n$/, '') });
      return `\u0000${codeBlocks.length - 1}\u0000`;
    });

    const lines = text.split(/\r?\n/);
    const out = [];
    let para = [];
    let list = null;

    const flushPara = () => {
      if (!para.length) return;
      out.push(`<p>${para.map(inline).join('<br>')}</p>`);
      para = [];
    };
    const flushList = () => {
      if (!list) return;
      const items = list.items.map((item) => `<li>${inline(item)}</li>`).join('');
      out.push(`<${list.type}>${items}</${list.type}>`);
      list = null;
    };
    const flushAll = () => { flushPara(); flushList(); };

    lines.forEach((rawLine) => {
      const line = rawLine.replace(/\s+$/, '');
      const placeholder = line.match(/^\u0000(\d+)\u0000$/);
      if (placeholder) {
        flushAll();
        const block = codeBlocks[Number(placeholder[1])];
        if (block) out.push(renderCodeBlock(block));
        return;
      }
      if (!line.trim()) {
        flushAll();
        return;
      }
      const heading = line.match(/^(#{1,6})\s+(.*)$/);
      if (heading) {
        flushAll();
        const level = heading[1].length;
        const tag = level <= 1 ? 'h4' : (level === 2 ? 'h5' : 'h6');
        out.push(`<${tag}>${inline(heading[2])}</${tag}>`);
        return;
      }
      if (/^\s*(?:-{3,}|\*{3,}|_{3,})\s*$/.test(line)) {
        flushAll();
        out.push('<hr>');
        return;
      }
      const bullet = line.match(/^\s*[-*+]\s+(.*)$/);
      if (bullet) {
        flushPara();
        if (!list || list.type !== 'ul') { flushList(); list = { type: 'ul', items: [] }; }
        list.items.push(bullet[1]);
        return;
      }
      const ordered = line.match(/^\s*\d+[.)]\s+(.*)$/);
      if (ordered) {
        flushPara();
        if (!list || list.type !== 'ol') { flushList(); list = { type: 'ol', items: [] }; }
        list.items.push(ordered[1]);
        return;
      }
      const quote = line.match(/^>\s?(.*)$/);
      if (quote) {
        flushAll();
        out.push(`<blockquote>${inline(quote[1])}</blockquote>`);
        return;
      }
      if (list) flushList();
      para.push(line);
    });

    flushAll();
    return out.join('');
  }

  function inline(raw) {
    let text = LD.esc(raw);
    const codes = [];

    // 行内代码先占位，避免其中的 ** 或 [] 被继续解析
    text = text.replace(/`([^`]+)`/g, (match, code) => {
      codes.push(code);
      return `\u0001${codes.length - 1}\u0001`;
    });

    text = text.replace(/\[([^\]]+)\]\(([^)\s]+)\)/g, (match, label, href) => {
      const url = href.replace(/&amp;/g, '&');
      const safe = /^(https?:\/\/|\/|#|\.{1,2}\/|mailto:)/i.test(url);
      if (!safe) return label;
      return `<a href="${LD.esc(url)}" target="_blank" rel="noopener noreferrer">${label}</a>`;
    });

    text = text.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>');
    text = text.replace(/__([^_]+)__/g, '<strong>$1</strong>');

    text = text.replace(/\u0001(\d+)\u0001/g, (match, index) => {
      const code = codes[Number(index)];
      return code == null ? '' : `<code>${code}</code>`;
    });

    return text;
  }

  function renderCodeBlock(block) {
    const id = `code-${codeSeq}`;
    codeSeq += 1;
    codeStore.set(id, block.code);
    const lang = block.lang ? LD.esc(block.lang) : 'text';
    return `<div class="md-code">
      <div class="md-code-bar"><span>${lang}</span>
        <button class="md-copy" type="button" data-copy-code="${id}">复制</button>
      </div>
      <pre><code>${LD.esc(block.code)}</code></pre>
    </div>`;
  }

  /* ===================================================================
     消息渲染
     =================================================================== */

  const TOOL_ICON = {
    fs_list: 'folder_open',
    fs_read: 'description',
    fs_write: 'save',
    fs_delete: 'delete',
    fs_search: 'search',
    run_terminal: 'terminal',
    run_code: 'code',
    http_request: 'language',
    server_status: 'speed',
    project_list: 'folder_special',
  };

  function truncate(value, max) {
    const str = String(value == null ? '' : value);
    return str.length > max ? `${str.slice(0, max)}…` : str;
  }

  function firstLine(value) {
    return String(value == null ? '' : value).split('\n').find((line) => line.trim()) || '';
  }

  function argsText(args) {
    if (args == null) return '';
    if (typeof args === 'string') return args;
    try {
      const entries = Object.entries(args);
      if (!entries.length) return '';
      return entries.map(([key, value]) => {
        const val = typeof value === 'string' ? value : JSON.stringify(value);
        return `${key}=${truncate(val, 60)}`;
      }).join(' ');
    } catch (_) {
      return '';
    }
  }

  function resultText(result) {
    if (result == null) return '';
    if (typeof result === 'string') return result;
    try { return JSON.stringify(result, null, 2); } catch (_) { return String(result); }
  }

  function renderTool(tool) {
    const running = tool.state === 'running';
    const failed = tool.state === 'error';
    const result = resultText(tool.result);
    const args = argsText(tool.args);
    const preview = running ? args : (truncate(firstLine(result), 90) || args);
    const stateText = running ? '正在执行' : (failed ? '失败' : '完成');

    return `<details class="ai-tool" data-state="${running ? 'running' : (failed ? 'error' : 'done')}">
      <summary>
        ${LD.icon(TOOL_ICON[tool.name] || 'info')}
        <span class="ai-tool-name">${LD.esc(tool.name || 'tool')}</span>
        <span class="ai-tool-arg">${LD.esc(preview)}</span>
        <span class="ai-tool-state">${stateText}</span>
      </summary>
      ${args ? `<pre class="ai-tool-out">参数：${LD.esc(args)}</pre>` : ''}
      ${result ? `<pre class="ai-tool-out">${LD.esc(result)}</pre>` : ''}
    </details>`;
  }

  function renderMessage(msg, index) {
    if (msg.role === 'user') {
      return `<div class="ai-msg user">
        <div class="ai-who">你</div>
        <div class="ai-bubble">${LD.esc(msg.content)}</div>
      </div>`;
    }

    const parts = [];
    if (msg.reasoning) {
      parts.push(`<details class="ai-reason"><summary>推理过程</summary><pre>${LD.esc(msg.reasoning)}</pre></details>`);
    }
    if (msg.tools && msg.tools.length) {
      parts.push(`<div class="ai-tools">${msg.tools.map(renderTool).join('')}</div>`);
    }
    if (msg.content) {
      parts.push(`<div class="md">${mdToHtml(msg.content)}</div>`);
    } else if (state.streaming && index === state.messages.length - 1) {
      parts.push('<div class="ld-hint">正在生成…</div>');
    }
    if (msg.error) parts.push(`<div class="ai-error">${LD.esc(msg.error)}</div>`);
    if (msg.usage) {
      parts.push(`<div class="ai-usage">令牌用量 ${Number(msg.usage.promptTokens) || 0} / ${Number(msg.usage.completionTokens) || 0}</div>`);
    }

    const streamingHere = state.streaming && index === state.messages.length - 1;
    return `<div class="ai-msg assistant">
      <div class="ai-who">AI 助手${streamingHere ? ' · 生成中' : ''}</div>
      <div class="ai-bubble">${parts.join('') || '<div class="ld-hint">（空回复）</div>'}</div>
    </div>`;
  }

  function emptyState() {
    return `<div class="ld-empty">
      ${LD.icon('spark')}
      <div>还没有对话。可以直接提问，或使用上方快捷指令。</div>
      <div class="ld-hint" style="max-width:420px">开启工具后，助手会在手机上读取文件、执行命令或发起请求。</div>
    </div>`;
  }

  function nearBottom() {
    const el = els.main;
    return el.scrollHeight - el.scrollTop - el.clientHeight < 90;
  }

  function render() {
    const stick = nearBottom();
    codeStore = new Map();
    codeSeq = 0;
    els.list.innerHTML = state.messages.length
      ? state.messages.map(renderMessage).join('')
      : emptyState();
    if (stick) els.main.scrollTop = els.main.scrollHeight;
  }

  function scheduleRender() {
    if (rafId) return;
    rafId = window.requestAnimationFrame(() => {
      rafId = 0;
      render();
    });
  }

  /* ===================================================================
     配置
     =================================================================== */

  function providerLabel() {
    const cfg = state.config || {};
    const list = Array.isArray(cfg.providers) ? cfg.providers : [];
    const hit = list.find((item) => item && item.id === cfg.provider);
    return (hit && hit.label) || cfg.provider || '';
  }

  function renderConfigHeader() {
    const cfg = state.config || {};
    const provider = providerLabel();
    const model = cfg.model || '';
    renderConfigMeta(cfg, provider, model);
    if (!provider && !model) {
      els.model.textContent = '未配置模型';
      els.model.title = '';
      return;
    }
    els.model.textContent = [provider, model].filter(Boolean).join(' · ')
      + (cfg.hasKey ? '' : ' · 未配置 Key');
    els.model.title = [cfg.baseUrl, cfg.hasKey ? '已配置 Key' : '未配置 Key'].filter(Boolean).join('\n');
  }

  /** 页面顶部的完整模型信息：服务商 / 模型 / 接口地址 / Key 状态 */
  function renderConfigMeta(cfg, provider, model) {
    if (!els.meta) return;
    if (!cfg || (!provider && !model)) {
      els.meta.innerHTML = '';
      return;
    }
    const parts = [
      provider ? `<span>服务商 <b>${LD.esc(provider)}</b></span>` : '',
      model ? `<span>模型 <b>${LD.esc(model)}</b></span>` : '',
      cfg.baseUrl ? `<span>地址 <code>${LD.esc(cfg.baseUrl)}</code></span>` : '',
      `<span>${cfg.hasKey ? 'Key 已配置' : 'Key 未配置'}</span>`,
      cfg.toolsEnabled === false ? '<span>工具已关闭</span>' : '',
    ].filter(Boolean);
    els.meta.innerHTML = parts.join('<span class="ai-meta-sep">·</span>');
  }

  function renderSetup() {
    const cfg = state.config;
    if (!cfg) { els.setup.innerHTML = ''; return; }
    if (cfg.hasKey) { els.setup.innerHTML = ''; return; }

    els.setup.innerHTML = `<div class="ai-setup">
      <h2>${LD.icon('spark')}先填写模型 API Key</h2>
      <p>默认使用 DeepSeek（兼容 OpenAI Chat Completions 协议），Key 只保存在手机上的 App 配置中，不会上传到别处。</p>
      <ol>
        <li>打开 <a href="https://platform.deepseek.com/api_keys" target="_blank" rel="noopener noreferrer">platform.deepseek.com</a> 创建一个 API Key</li>
        <li>点击下方按钮粘贴 Key，保存后即可开始对话</li>
      </ol>
      <button class="ld-btn primary" type="button" data-ai-act="settings">填写 API Key</button>
    </div>`;
  }

  async function loadConfig() {
    try {
      const cfg = await LD.get('/api/ai/config');
      state.config = cfg || {};
      state.configError = '';
      renderConfigHeader();
      renderSetup();
    } catch (e) {
      if (e.status === 401) return;
      state.configError = (e && e.message) || '配置读取失败';
      els.model.textContent = '配置读取失败';
      els.model.title = state.configError;
    }
  }

  async function loadPrompts() {
    try {
      const data = await LD.get('/api/ai/prompts');
      state.prompts = normalizePrompts(data);
    } catch (e) {
      if (e.status === 401) return;
      state.prompts = [];
    }
    renderPrompts();
  }

  function normalizePrompts(data) {
    const list = Array.isArray(data)
      ? data
      : (data && (data.presets || data.prompts || data.items || data.list)) || [];
    if (!Array.isArray(list)) return [];
    return list.map((item) => {
      if (typeof item === 'string') return { label: truncate(item, 16), text: item };
      if (!item || typeof item !== 'object') return null;
      const text = String(item.body || item.prompt || item.text || item.content || item.template || '');
      if (!text) return null;
      const label = String(item.title || item.label || item.name || text);
      return { label: truncate(label, 14), text };
    }).filter(Boolean).slice(0, 12);
  }

  function renderPrompts() {
    els.prompts.innerHTML = state.prompts.map((item, index) => (
      `<button class="ld-chip" type="button" data-prompt="${index}" title="${LD.esc(item.text)}">${LD.esc(item.label)}</button>`
    )).join('');
  }

  function openSettings() {
    const cfg = state.config || {};
    const providers = Array.isArray(cfg.providers) ? cfg.providers : [];
    const providerOptions = providers.length
      ? providers.map((item) => `<option value="${LD.esc(item.id)}"${item.id === cfg.provider ? ' selected' : ''}>${LD.esc(item.label || item.id)}</option>`).join('')
      : `<option value="${LD.esc(cfg.provider || 'deepseek')}" selected>${LD.esc(cfg.provider || 'deepseek')}</option>`;

    const temperature = Number.isFinite(Number(cfg.temperature)) ? Number(cfg.temperature) : 0.3;

    const content = `
      <label class="ld-field">
        <span>服务商</span>
        <select class="ld-select" data-f="provider">${providerOptions}</select>
      </label>
      <label class="ld-field">
        <span>API 地址（Base URL）</span>
        <input class="ld-input mono" data-f="baseUrl" type="text" spellcheck="false"
               value="${LD.esc(cfg.baseUrl || '')}" placeholder="https://api.deepseek.com/v1">
      </label>
      <label class="ld-field">
        <span>模型</span>
        <input class="ld-input mono" data-f="model" type="text" spellcheck="false"
               value="${LD.esc(cfg.model || '')}" placeholder="deepseek-chat">
      </label>
      <label class="ld-field">
        <span>API Key</span>
        <input class="ld-input mono" data-f="apiKey" type="password" spellcheck="false" autocomplete="off"
               value="" placeholder="${cfg.hasKey ? '已保存，留空则不修改' : 'sk-…'}">
      </label>
      <label class="ld-field">
        <span>温度（0 – 2）</span>
        <input class="ld-input" data-f="temperature" type="number" min="0" max="2" step="0.1" value="${temperature}">
      </label>
      <label class="ld-field">
        <span>系统提示词（可选）</span>
        <textarea class="ld-textarea" data-f="systemPrompt" rows="3"
                  placeholder="留空则使用服务端默认提示词">${LD.esc(cfg.systemPrompt || '')}</textarea>
      </label>
      <label class="ld-check" style="margin-top:10px">
        <input type="checkbox" data-f="toolsEnabled"${cfg.toolsEnabled === false ? '' : ' checked'}>
        允许调用工具（读写文件、执行命令、发起请求）
      </label>
      <p class="ld-hint" style="margin-top:8px">开启后助手可以在手机本机执行命令与读写文件，请自行确认风险。</p>
      ${cfg.hasKey ? '<button class="ld-btn xs danger" type="button" data-clear-key style="margin-top:10px">清除已保存的 Key</button>' : ''}`;

    LD.dialog({
      title: '模型设置',
      content,
      wide: true,
      actions: [
        { label: '取消', value: null },
        { label: '保存', primary: true, value: (dialog) => saveSettings(dialog) },
      ],
      onOpen: (dialog) => {
        const providerSelect = $('[data-f="provider"]', dialog);
        if (providerSelect) {
          providerSelect.addEventListener('change', () => {
            const preset = providers.find((item) => item.id === providerSelect.value);
            if (!preset) return;
            const baseInput = $('[data-f="baseUrl"]', dialog);
            const modelInput = $('[data-f="model"]', dialog);
            if (preset.baseUrl) baseInput.value = preset.baseUrl;
            if (preset.model) modelInput.value = preset.model;
          });
        }
        const clearBtn = $('[data-clear-key]', dialog);
        if (clearBtn) clearBtn.addEventListener('click', () => clearKey(dialog));
        const keyInput = $('[data-f="apiKey"]', dialog);
        if (keyInput) keyInput.focus();
      },
    });
  }

  async function saveSettings(dialog) {
    const read = (name) => {
      const el = $(`[data-f="${name}"]`, dialog);
      return el ? el.value : '';
    };
    const tools = $('[data-f="toolsEnabled"]', dialog);
    const payload = {
      provider: read('provider').trim(),
      baseUrl: read('baseUrl').trim(),
      model: read('model').trim(),
      temperature: Number(read('temperature')),
      systemPrompt: read('systemPrompt'),
      toolsEnabled: !!(tools && tools.checked),
    };

    if (!payload.baseUrl) { LD.toast('请填写 API 地址', 'error'); return undefined; }
    if (!payload.model) { LD.toast('请填写模型名称', 'error'); return undefined; }
    if (!Number.isFinite(payload.temperature) || payload.temperature < 0 || payload.temperature > 2) {
      LD.toast('温度需在 0 到 2 之间', 'error');
      return undefined;
    }

    const apiKey = read('apiKey').trim();
    if (apiKey) payload.apiKey = apiKey;

    try {
      await LD.post('/api/ai/config', payload);
      await loadConfig();
      LD.toast(apiKey ? '设置已保存' : '设置已保存（Key 未修改）', 'success');
      return true;
    } catch (e) {
      if (e.status !== 401) LD.toast(e.message, 'error');
      return undefined;
    }
  }

  async function clearKey(dialog) {
    try {
      await LD.post('/api/ai/config', { clearKey: true });
      await loadConfig();
      LD.toast('已清除保存的 Key', 'success');
      const closeBtn = dialog ? $('[data-dialog-close]', dialog) : null;
      if (closeBtn) closeBtn.click();
    } catch (e) {
      if (e.status !== 401) LD.toast(e.message, 'error');
    }
  }

  /* ===================================================================
     SSE 解析
     =================================================================== */

  function handleSseLine(line, onEvent) {
    if (!line || line.startsWith(':')) return;
    if (!line.startsWith('data:')) return;
    const payload = line.slice(5).trim();
    if (!payload || payload === '[DONE]') return;
    let event;
    try {
      event = JSON.parse(payload);
    } catch (_) {
      return; // 非 JSON 行直接忽略，保持流不中断
    }
    if (event && typeof event === 'object') onEvent(event);
  }

  /** 处理缓冲区中的完整行，返回剩余的不完整半行 */
  function drainSseBuffer(buffer, onEvent, flushRemainder) {
    let rest = buffer;
    let index = rest.indexOf('\n');
    while (index >= 0) {
      const line = rest.slice(0, index).replace(/\r$/, '');
      rest = rest.slice(index + 1);
      handleSseLine(line, onEvent);
      index = rest.indexOf('\n');
    }
    if (flushRemainder) {
      const tail = rest.replace(/\r$/, '');
      if (tail) handleSseLine(tail, onEvent);
      return '';
    }
    return rest;
  }

  async function readEventStream(stream, onEvent) {
    const reader = stream.getReader();
    const decoder = new TextDecoder('utf-8');
    let buffer = '';
    try {
      for (;;) {
        const chunk = await reader.read();
        if (chunk.done) break;
        buffer += decoder.decode(chunk.value, { stream: true });
        buffer = drainSseBuffer(buffer, onEvent, false);
      }
      buffer += decoder.decode();
      drainSseBuffer(buffer, onEvent, true);
    } finally {
      try { reader.releaseLock(); } catch (_) { /* 已经释放 */ }
    }
  }

  function applyEvent(assistant, event) {
    switch (event.type) {
      case 'delta':
        assistant.content = (assistant.content || '') + String(event.content || '');
        scheduleRender();
        break;
      case 'reasoning':
        assistant.reasoning = (assistant.reasoning || '') + String(event.content || '');
        scheduleRender();
        break;
      case 'tool_start':
        assistant.tools.push({
          name: String(event.name || 'tool'),
          args: event.args == null ? null : event.args,
          state: 'running',
          result: '',
        });
        scheduleRender();
        break;
      case 'tool_end': {
        const tools = assistant.tools;
        let tool = null;
        for (let i = tools.length - 1; i >= 0; i -= 1) {
          if (tools[i].name === event.name && tools[i].state === 'running') { tool = tools[i]; break; }
        }
        if (!tool) {
          tool = { name: String(event.name || 'tool'), args: null, state: 'running', result: '' };
          tools.push(tool);
        }
        tool.state = event.ok === false ? 'error' : 'done';
        tool.result = resultText(event.result);
        scheduleRender();
        break;
      }
      case 'usage':
        assistant.usage = {
          promptTokens: Number(event.promptTokens) || 0,
          completionTokens: Number(event.completionTokens) || 0,
        };
        scheduleRender();
        break;
      case 'error':
        // 用户主动停止时服务端也会回一条「已取消」，不必当成错误再提示一次
        if (!state.userStopped) {
          assistant.error = String(event.message || '模型返回错误');
          LD.toast(assistant.error, 'error');
        }
        scheduleRender();
        break;
      default:
        break;
    }
  }

  /* ===================================================================
     发送 / 停止 / 清空
     =================================================================== */

  function updateComposer() {
    const streaming = state.streaming;
    els.send.classList.toggle('stop', streaming);
    els.send.textContent = streaming ? '停止' : '发送';
    els.send.setAttribute('aria-label', streaming ? '停止生成' : '发送消息');
    els.foot.textContent = streaming ? '正在生成，点击「停止」可中断' : 'Enter 发送 · Shift+Enter 换行';
  }

  function autoGrow() {
    const el = els.input;
    el.style.height = 'auto';
    el.style.height = `${Math.min(el.scrollHeight, 156)}px`;
  }

  function stopStreaming() {
    if (!state.streaming) return;
    state.userStopped = true;
    if (state.controller) {
      try { state.controller.abort(); } catch (_) { /* 忽略 */ }
    }
    // 让服务端 Agent 循环尽快结束，避免继续消耗令牌
    LD.post('/api/ai/cancel', {}).catch(() => { /* 服务端可能已结束 */ });
  }

  async function sendMessage(raw) {
    const content = String(raw || '').trim();
    if (!content || state.streaming) return;

    if (!state.config) {
      LD.toast(state.configError ? `无法读取 AI 配置：${state.configError}` : '正在读取模型配置，请稍候重试', 'error');
      return;
    }
    if (!state.config.hasKey) {
      renderSetup();
      if (els.setup.firstElementChild) els.setup.firstElementChild.scrollIntoView({ behavior: 'smooth', block: 'start' });
      LD.toast('请先填写 API Key', 'error');
      return;
    }

    const history = state.messages
      .filter((msg) => (msg.role === 'user' || msg.role === 'assistant') && msg.content)
      .slice(-MAX_MESSAGES)
      .map((msg) => ({ role: msg.role, content: msg.content }));
    history.push({ role: 'user', content });

    state.messages.push({ role: 'user', content });
    const assistant = {
      role: 'assistant',
      content: '',
      reasoning: '',
      tools: [],
      usage: null,
      error: '',
    };
    state.messages.push(assistant);
    trimMessages();
    saveMessages();

    els.input.value = '';
    autoGrow();
    state.streaming = true;
    state.userStopped = false;
    state.controller = new AbortController();
    updateComposer();
    render();
    els.main.scrollTop = els.main.scrollHeight;

    try {
      const response = await fetch('/api/ai/chat', {
        method: 'POST',
        credentials: 'same-origin',
        headers: LD.authHeaders({
          'Content-Type': 'application/json',
          Accept: 'text/event-stream',
        }),
        body: JSON.stringify({
          messages: history,
          tools: state.config.toolsEnabled !== false,
        }),
        signal: state.controller.signal,
      });

      if (!response.ok) {
        if (response.status === 401) LD.showAuth();
        let message = '';
        try {
          const data = await response.json();
          message = (data && data.error) || '';
        } catch (_) { /* 非 JSON 错误响应 */ }
        throw new LD.ApiError(message || `请求失败（HTTP ${response.status}）`, response.status);
      }

      const type = response.headers.get('content-type') || '';
      if (!type.includes('text/event-stream') || !response.body) {
        // 服务端偶尔会直接返回一次性 JSON，这里兼容处理
        const data = await response.json().catch(() => null);
        if (data && (data.reply || data.content)) {
          assistant.content = String(data.reply || data.content);
          scheduleRender();
        } else {
          throw new LD.ApiError((data && data.error) || '服务端没有返回内容', 0);
        }
        return;
      }

      await readEventStream(response.body, (event) => applyEvent(assistant, event));
    } catch (e) {
      if (e && e.name === 'AbortError') {
        if (!state.userStopped) {
          if (!assistant.content && !assistant.error) assistant.error = '已停止生成';
          LD.toast('已停止生成');
        }
      } else if (!e || e.status !== 401) {
        assistant.error = (e && e.message) || '请求失败';
        LD.toast(assistant.error, 'error');
      }
    } finally {
      state.streaming = false;
      state.controller = null;
      saveMessages();
      updateComposer();
      render();
      els.main.scrollTop = els.main.scrollHeight;
    }
  }

  async function clearConversation() {
    if (state.streaming) {
      LD.toast('请先停止当前生成', 'error');
      return;
    }
    if (!state.messages.length) {
      LD.toast('当前没有对话');
      return;
    }
    const ok = await LD.confirm({
      title: '清空对话',
      message: '确定清空当前对话？本机保存的最近记录会一并删除。',
      confirmText: '清空',
      danger: true,
    });
    if (!ok) return;
    state.messages = [];
    saveMessages();
    render();
    LD.toast('对话已清空', 'success');
  }

  /* ===================================================================
     事件绑定
     =================================================================== */

  function fillPrompt(index) {
    const item = state.prompts[index];
    if (!item) return;
    els.input.value = item.text;
    autoGrow();
    els.input.focus();
    els.input.setSelectionRange(item.text.length, item.text.length);
  }

  function bind() {
    LD.on(document, 'click', (event) => {
      const act = event.target.closest('[data-ai-act]');
      if (act) {
        if (act.dataset.aiAct === 'settings') openSettings();
        else if (act.dataset.aiAct === 'clear') clearConversation();
        return;
      }
      const prompt = event.target.closest('[data-prompt]');
      if (prompt) fillPrompt(Number(prompt.dataset.prompt));
    });

    // 代码块复制
    LD.on(els.list, 'click', (event) => {
      const btn = event.target.closest('[data-copy-code]');
      if (!btn) return;
      const code = codeStore.get(btn.dataset.copyCode);
      if (code == null) {
        LD.toast('代码已失效，请重新展开', 'error');
        return;
      }
      LD.copy(code, '代码已复制');
    });

    LD.on(els.form, 'submit', (event) => {
      event.preventDefault();
      if (state.streaming) return;
      sendMessage(els.input.value);
    });

    LD.on(els.send, 'click', () => {
      if (state.streaming) stopStreaming();
      else sendMessage(els.input.value);
    });

    LD.on(els.input, 'input', autoGrow);
    LD.on(els.input, 'keydown', (event) => {
      if (event.isComposing || event.keyCode === 229) return;
      if (event.key === 'Enter' && !event.shiftKey) {
        event.preventDefault();
        if (state.streaming) {
          LD.toast('正在生成回复，请先停止');
          return;
        }
        sendMessage(els.input.value);
      }
    });

    LD.onUnload(() => {
      if (rafId) { cancelAnimationFrame(rafId); rafId = 0; }
      if (state.controller) {
        try { state.controller.abort(); } catch (_) { /* 忽略 */ }
        state.controller = null;
      }
      state.streaming = false;
    });
  }

  /* ===================================================================
     初始化
     =================================================================== */

  function init() {
    LD.nav.mount('ai');
    LD.hydrate(document);
    bind();
    updateComposer();
    render();
    autoGrow();
    loadConfig().then(loadPrompts);
  }

  LD.ready(init);
})();
