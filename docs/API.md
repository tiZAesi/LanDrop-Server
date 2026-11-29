# LanDrop Server · HTTP / WebSocket API

所有接口都是明文 HTTP（局域网内使用）。除标注 `public` 的接口外，都需要鉴权。

## 鉴权

两种互不等价的凭据：

| 方式 | 用法 | 适用 |
| --- | --- | --- |
| 会话 Cookie | `POST /api/login {"password":"..."}` 后由服务端下发 `landrop_sid` | 浏览器 / Web UI |
| API Token | 请求头 `X-LanDrop-Token: <token>`，或 `?token=<token>` | DSH 插件、MCP、脚本、AI Agent |

- Token 首次启动时随机生成，保存在应用私有 Prefs，可在 App「设置 → API 令牌」查看/重置。
- 关闭「允许远程 API」后，令牌不再被接受（只保留浏览器 Cookie 会话）；这是给「只想在本机用」的场景准备的开关。
- 未设置访问密码时，本机（127.0.0.1）与局域网请求默认放行；设置密码后必须提供 Cookie 或 Token。
- 任何写操作在「只读模式」下返回 `403 {"error":"服务器处于只读模式"}`。

统一错误格式：`{"error": "中文说明"}`，HTTP 状态码语义标准（400/401/403/404/405/409/413/429/500/501/507）。

## 1. 状态与配置

### `GET /api/status`
未通过鉴权且已设置访问密码时返回 `401 {"error":"需要登录","authRequired":true}`，不会泄露共享目录路径。
```json
{
  "app": "LanDrop Server", "version": "2.0.0", "running": true,
  "port": 8080, "url": "http://192.168.1.7:8080", "ip": "192.168.1.7",
  "deviceName": "Xiaomi 14", "root": "/storage/emulated/0", "readOnly": false,
  "authRequired": false, "uptimeSec": 128,
  "stats": { "requests": 42, "active": 1, "bytes": 1048576 },
  "ai": { "provider": "deepseek", "model": "deepseek-chat", "configured": true },
  "features": { "terminal": true, "run": true, "ai": true, "projects": true, "sandbox": true },
  "runtimes": [ { "id": "sh", "found": true, "version": "..." } ]
}
```

### `GET /api/config`（兼容 1.x）
`appName, version, deviceName, authRequired, authed, readOnly, rootName, rootPath, accent, dark, publicUrl, port, space{total,free}, quickLinks[], stats{}`

### `POST /api/login` · `POST /api/logout`
同 1.x。

### `GET /api/token` → `{ "token": "..." , "acl": "full" }`
### `POST /api/token/rotate` → `{ "token": "新令牌" }`

## 2. 文件（保留 1.x 全部能力）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/list?path=/&hidden=0` | 列目录 |
| GET | `/api/raw?path=` | 内联读取（支持 Range） |
| GET | `/api/download?path=` | 下载 |
| GET | `/api/text?path=` | 文本预览（≤1MB） |
| GET | `/api/zip?path=` | 目录流式打包 |
| GET | `/api/archive?path=` | 列 zip 条目 |
| GET | `/api/extract?path=&entry=` | 取 zip 内文件 |
| GET | `/api/search?path=&q=` | 递归搜索 |
| GET | `/api/space?path=` | 容量 |
| POST | `/api/mkdir` `{path,name}` | 建目录 |
| POST | `/api/mkfile` `{path,name,content}` | 建文件 |
| POST | `/api/save` `{path,content}` | 保存文本 |
| POST | `/api/rename` `{path,name}` | 重命名 |
| POST | `/api/delete` `{paths:[]}` | 删除 |
| POST | `/api/transfer` `{paths:[],dest,move}` | 复制/移动 |
| PUT | `/api/upload?path=&name=&overwrite=1` | 上传（body 为原始字节） |

## 3. 内置终端

终端是「逐条命令 + 流式输出」模型：保留 `cwd` 与 `env`，命令交给 `/system/bin/sh -c` 执行，
不依赖 TTY（Android 上没有 pty）。支持管道、重定向、`&&`。

### `GET /api/term/session` → `{ "cwd": "/sdcard", "shell": "/system/bin/sh", "history": ["ls -l"], "env": {"HOME":"/sdcard"} }`
### `POST /api/term/cd` `{ "path": "/sdcard/Download" }` → `{ "cwd": "..." }`
### `POST /api/term/exec`
```json
{ "cmd": "ls -l | head", "cwd": "/sdcard", "timeoutMs": 30000 }
```
→
```json
{ "ok": true, "code": 0, "stdout": "...", "stderr": "", "ms": 42, "cwd": "/sdcard", "truncated": false }
```
`ok=false` 且 `code=-1` 表示超时/被杀；输出上限 512KB。

### `POST /api/term/cancel` → 结束当前正在执行的命令
### `WS /ws/term?cwd=/sdcard`
握手后服务端先发 `{"t":"ready","shell":"/system/bin/sh","cwd":"/sdcard"}`，之后双向 JSON 文本帧：

| 方向 | 消息 |
| --- | --- |
| C→S | `{"t":"exec","d":"ls -l"}` `{"t":"cd","d":"/sdcard"}` `{"t":"cancel"}` `{"t":"ping"}` `{"t":"clear"}` |
| S→C | `{"t":"out","d":"..."}` `{"t":"err","d":"..."}` `{"t":"exit","c":0,"ms":12}` `{"t":"cwd","d":"/sdcard"}` `{"t":"pong"}` |

## 4. 运行环境 / 代码运行

### `GET /api/env/runtimes?refresh=1`
```json
{ "shell": "/system/bin/sh",
  "items": [
    { "id":"sh", "label":"Shell", "found":true, "path":"/system/bin/sh", "version":"toybox 0.8.10" },
    { "id":"js", "label":"内置 JS (Rhino)", "found":true, "builtin":true, "version":"1.7.15" },
    { "id":"node", "label":"Node.js", "found":false, "hint":"在 Termux 中安装后填写路径" },
    { "id":"python", "label":"Python", "found":false, "hint":"..." },
    { "id":"git", "label":"Git", "found":false, "hint":"..." }
  ],
  "searchPaths": ["/system/bin", "/data/data/com.termux/files/usr/bin", "/sdcard/.landrop/bin"] }
```

### `POST /api/run`
```json
{ "lang": "sh|js|python|node|html", "code": "echo hi", "stdin": "", "timeoutMs": 30000, "cwd": "/sdcard" }
```
→ `{ "ok": true, "code": 0, "stdout": "hi\n", "stderr": "", "ms": 8, "engine": "sh" }`
- `js` 走内置 Rhino 引擎（始终可用），支持 `console.log`、`print`，返回值为 JSON 时原样输出。
- `html` 不执行，直接返回用于预览的 data 预览说明。
- 解释器不存在时返回 `501 {"error":"未找到 node，可在此填写解释器路径"}`。

### `POST /api/env/interpreter` `{ "id": "node", "path": "/data/data/com.termux/files/usr/bin/node" }`
手动登记解释器路径。

## 5. 项目（前后端开发环境）

项目根目录：`<共享目录>/.landrop/projects/<name>/`。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/project/list` | 项目列表 |
| POST | `/api/project/create` `{name, kind}` | 脚手架：`static`(HTML/CSS/JS)、`node`(http 服务)、`python`(http 服务)、`api`(内置 JS API) |
| GET | `/api/project/tree?name=` | 文件树 |
| POST | `/api/project/delete` `{name}` | 删除 |
| GET | `/p/<project>/<file>` | **静态预览**：直接以 HTTP 提供项目内文件（默认 `index.html`） |
| POST | `/api/project/start` `{name}` | 启动项目：`node`/`python` 项目用解释器跑 `server.js`/`app.py`，`api` 项目用内置路由；返回 `{pid, port, url}` |
| POST | `/api/project/stop` `{name}` | 停止 |
| GET | `/api/project/status` | 运行中的项目 `[{name, port, url, pid, uptimeSec}]` |

## 5.5 站点（静态托管 / 临时部署）

站点目录：`<共享目录>/.landrop/sites/<名字>/`，对外路径 `/s/<名字>/`。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/site/list` | `{sites:[{name,url,files,bytes,updated,ephemeral,expiresAt}]}` |
| POST | `/api/site/create` `{name,template,ephemeral}` | template: `landing` / `docs` / `playground` / `blank` |
| POST | `/api/site/delete` `{name}` | 删除站点目录 |
| GET | `/api/site/tree?name=` | 文件列表 |
| GET | `/api/site/file?name=&path=` | 文本内容（≤512KB） |
| POST | `/api/site/save` `{name,path,content}` | 保存文件 |
| POST | `/api/site/deploy` `{zip,name?,ephemeral?}` | 解压 zip 部署；`zip` 是共享目录内的路径 |

部署 zip 的两步流程（浏览器上传）：

```http
PUT /api/upload?path=/.landrop/tmp&name=site.zip
Content-Type: application/octet-stream
<zip 原始字节>
```

```json
POST /api/site/deploy
{ "zip": "/.landrop/tmp/site.zip", "name": "demo", "ephemeral": true }
```

- `ephemeral=true` 的站点在创建 2 小时后由 `Sites.sweep()` 自动清理（`list()` 时顺带执行）。
- 解压限制：4000 个条目、解压后 256MB；拒绝绝对路径与 `..`。
- zip 只有一个顶层目录时会自动提平，`/s/名字/` 直接命中 `index.html`。

## 6. 接口调试台

### `POST /api/http/request`
```json
{ "method":"GET", "url":"http://127.0.0.1:8080/api/status",
  "headers": {"Accept":"application/json"}, "body": "", "timeoutMs": 20000 }
```
→
```json
{ "ok": true, "status": 200, "statusText": "OK", "ms": 12, "size": 512,
  "headers": {"content-type":"application/json"}, "body": "{...}", "truncated": false }
```
响应体上限 1MB；默认拒绝解析失败/非法 URL。请求会记入历史（最多 50 条）。

### `GET /api/http/history` → `[{id, method, url, status, ms, at}]`
### `GET|POST /api/http/saved` 保存的请求（`{id,name,method,url,headers,body}`）

## 7. 内置 AI Agent

兼容 OpenAI Chat Completions 协议（DeepSeek 默认）。支持服务端 Agent 循环与工具调用。

### `GET /api/ai/config`
```json
{ "provider":"deepseek", "baseUrl":"https://api.deepseek.com/v1", "model":"deepseek-chat",
  "temperature":0.3, "maxTokens":2048, "hasKey":true, "toolsEnabled":true,
  "systemPrompt":"...", "providers":[{"id":"deepseek","label":"DeepSeek","baseUrl":"...","model":"deepseek-chat","keyUrl":"..."}] }
```
### `POST /api/ai/config`
字段同上，`apiKey` 只在传入非空时覆盖；`apiKey:""` 不修改，`clearKey:true` 清除。

### `POST /api/ai/chat`（SSE，`text/event-stream`）
```json
{ "messages": [{"role":"user","content":"看看当前目录有什么"}], "tools": true, "systemPrompt": "可选覆盖" }
```
事件流（每行 `data: <json>`，结束 `data: [DONE]`）：
```json
{"type":"delta","content":"..."}
{"type":"reasoning","content":"..."}
{"type":"tool_start","name":"run_terminal","args":{"cmd":"ls"}}
{"type":"tool_end","name":"run_terminal","ok":true,"result":"..."}
{"type":"usage","promptTokens":10,"completionTokens":20}
{"type":"error","message":"..."}
```
Agent 工具（服务端执行，最多 6 轮）：
`fs_list`, `fs_read`, `fs_write`, `fs_delete`, `fs_search`, `run_terminal`, `run_code`, `http_request`, `server_status`, `project_list`。

### `POST /api/ai/cancel` · `GET /api/ai/prompts` · `POST /api/ai/prompts/save` · `GET /api/ai/models`

## 8. 统一工具入口（给 DSH 插件 / MCP）

### `POST /api/mcp/tool`（需 Token）

> `/mcp` 的 `initialize` 会**回显客户端请求的 `protocolVersion`**（形如 `2025-06-18`），只有客户端没带时才回落到 `2024-11-05`，以兼容不同版本的 MCP SDK。
```json
{ "name": "term_exec", "args": { "cmd": "ls -l", "cwd": "/sdcard" } }
```
→ `{ "ok": true, "result": { ... } }`；未知工具 → `404 {"error":"未知工具"}`。

工具名与参数：

| 工具 | 参数 | 结果 |
| --- | --- | --- |
| `server_status` | — | 同 `/api/status` |
| `server_start` / `server_stop` / `server_restart` | — | `{running}` |
| `fs_list` | `path`, `hidden?` | 同 `/api/list` |
| `fs_read` | `path`, `maxBytes?` | `{content, truncated}` |
| `fs_write` | `path`, `content` | `{ok, size}` |
| `fs_mkdir` | `path`, `name` | `{ok, path}` |
| `fs_delete` | `paths[]` | `{ok, deleted, failed[]}` |
| `fs_move` | `paths[]`, `dest`, `move?` | 同 `/api/transfer` |
| `fs_search` | `path`, `q` | 同 `/api/search` |
| `term_exec` | `cmd`, `cwd?`, `timeoutMs?` | 同 `/api/term/exec` |
| `term_cd` | `path` | `{cwd}` |
| `run_code` | `lang`, `code`, `timeoutMs?` | 同 `/api/run` |
| `http_request` | `method`, `url`, `headers?`, `body?` | 同 `/api/http/request` |
| `env_runtimes` | `refresh?` | 同 `/api/env/runtimes` |
| `project_list` / `project_create` | 同上 | 同上 |
| `ai_chat` | `messages[]` 或 `prompt` | `{reply}`（非流式） |

## 9. 静态预览路由

- `/` `/index.html` — 文件站 SPA
- `/terminal` — Web 终端页
- `/dev` — 开发环境 / 接口调试页
- `/ai` — AI 助手页
- `/static/*` — 内置静态资源
- `/p/<project>/<path>` — 项目静态预览
- `/s/<site>/<path>` — 站点（静态托管）
- 其它路径 → 文件站 SPA（前端路由）
