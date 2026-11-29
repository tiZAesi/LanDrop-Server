/**
 * LanDrop Server 的 DSH 宿主插件。
 *
 * 做两件事，都只使用本机 DSH 真实存在的扩展点（见 references/practices.md、
 * references/host-plugin.md，以及 dsh-system-prompt / dsh-skill 的 README）：
 *
 * 1. `ctx.systemPrompt.section()`：向系统提示注入一段固定文本，让任意会话一开始
 *    就知道这台设备上有 LanDrop Server、工具怎么调、MCP 不通时怎么降级。
 *    section 的注册由 `ctx.effect()` 持有，插件卸载时自动撤销。
 * 2. `ctx.inject(['skills'], ...)` + `ctx.skills.register()`：把 skills/landrop/SKILL.md
 *    注册成内存 skill（runtime provider）。registry 缺失时（极简 preset）只是没有
 *    skill，提示注入照常工作。
 *
 * 这里不注册自定义工具：工具由 `@deepseek-ai/dsh-mcp-client` 以
 * `mcp__landrop__*` 形式提供，另起一套会造成同名重复与两套参数。
 *
 * @module @tizaesi/dsh-landrop
 */

import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

/** Cordis 插件名。 */
export const name = 'landrop-context'

/** 需要 systemPrompt；skills 走可选的 ctx.inject，不写进 inject。 */
export const inject = ['systemPrompt']

/** 提示段落名（与第一方段落名一样使用 `域:用途` 形式）。 */
const SECTION = 'landrop:server'

/**
 * 段落顺序：紧跟 mcp-client 的 MCP_SERVERS(3100)，早于 TOOLS_SDK(5000)。
 * 外部插件允许使用任意有限 order（见 dsh-system-prompt README「Contribute a prompt section」）。
 */
const SECTION_ORDER = 3200

/** skill 目录（相对本文件，随包一起安装）。 */
const SKILL_ROOT = new URL('./skills/landrop/', import.meta.url)
const SKILL_FILE = new URL('SKILL.md', SKILL_ROOT)
const TOOLS_FILE = new URL('references/tools.md', SKILL_ROOT)

const PROMPT = `这台 Android 设备上运行着 LanDrop Server（局域网文件站 + 内置终端 / 运行环境 / 项目 / 接口调试 / 内置 AI）。默认地址 http://127.0.0.1:8080，端口可在 App 设置里改；鉴权用请求头 X-LanDrop-Token（App 设置 → API 令牌，或环境变量 LANDROP_TOKEN）。令牌只出现在命令里，绝不写进回复、提交或日志。

调用路径，从优到劣：
1. MCP 已连接时，工具名形如 mcp__landrop__<tool>，包括 server_status、server_start、server_stop、server_restart、fs_list、fs_read、fs_write、fs_mkdir、fs_delete、fs_move、fs_search、term_exec、term_cd、run_code、http_request、env_runtimes、project_list、project_create、ai_chat。参数与返回见 LanDrop 仓库 docs/API.md 第 8 节。
2. MCP 工具不存在或调用报错时走 HTTP 降级：用 curl -s -H "X-LanDrop-Token: $LANDROP_TOKEN" http://127.0.0.1:8080/api/status 先确认服务在线，再用对应 REST 路径（/api/list、/api/text、/api/term/exec、/api/run、/api/env/runtimes、/api/http/request、/api/project/*）。
3. 服务没起来时，请用户在 App 首页启动文件站，或检查端口是否被占用；不要反复重试同一条命令，也不要假设工具一定可用。

LanDrop 只在 127.0.0.1 与可信局域网可达，且是明文 HTTP。写操作在只读模式下返回 403，改文件前先看 server_status 的 readOnly 字段。要操作 LanDrop App 自身的界面（启动服务、看令牌、改设置）时用本机 DSHA / DSH Go 的无障碍工具：先 android_control begin，再读 android_get_state 取节点后 android_node 语义点击；需要坐标时先 android_screenshot，每一步都重新观察，不重放 UNKNOWN 动作。

任务涉及 LanDrop、手机文件站、手机服务器，或在手机上构建 APK 时，加载 landrop skill：里面有工具选择决策树、Android 无障碍操作流程、排障步骤和安全边界。`

/** 去掉 YAML frontmatter，只保留模型可见的正文。 */
function stripFrontmatter(markdown) {
  if (!markdown.startsWith('---')) return markdown
  const end = markdown.indexOf('\n---', 3)
  if (end < 0) return markdown
  const after = markdown.slice(end + 4)
  return after.startsWith('\n') ? after.slice(1) : after
}

/** 读取 skill 正文，附加参考文件的绝对路径；读不到时返回 undefined。 */
function readSkillBody(logger) {
  let markdown
  try {
    markdown = readFileSync(SKILL_FILE, 'utf8')
  } catch (error) {
    logger?.warn?.(`landrop skill 未注册，无法读取 ${fileURLToPath(SKILL_FILE)}：${error?.message ?? error}`)
    return undefined
  }
  const body = stripFrontmatter(markdown).trim()
  if (body === '') {
    logger?.warn?.(`landrop skill 未注册，${fileURLToPath(SKILL_FILE)} 正文为空`)
    return undefined
  }
  const toolsPath = fileURLToPath(TOOLS_FILE)
  return `${body}\n\n---\n\n本机参考文件：${toolsPath}（工具清单与调用示例）。\n`
}

/**
 * 注册系统提示段落与 landrop skill。
 * @param {import('@deepseek-ai/cordis').Context} ctx 已注入 systemPrompt 的插件上下文。
 */
export function apply(ctx) {
  ctx.effect(() =>
    ctx.systemPrompt.section({
      name: SECTION,
      order: SECTION_ORDER,
      // 文本是固定的，不做 {{变量}} 插值，避免未来改动引入无法解析的引用。
      interpolate: false,
      text: PROMPT,
    }),
  )

  ctx.inject(['skills'], (scope) => {
    const content = readSkillBody(scope.logger ?? ctx.logger)
    if (content === undefined) return
    scope.effect(() =>
      scope.skills.register({
        name: 'landrop',
        description:
          '与这台 Android 手机上的 LanDrop Server 协作：文件站、内置终端、运行环境、项目、MCP 工具，以及在手机上构建 APK。',
        whenToUse:
          '任务涉及 LanDrop / 手机文件站 / 手机服务器 / 在手机上跑命令或构建 APK，或需要操作 LanDrop App 界面时。',
        content,
        source: 'plugin:@tizaesi/dsh-landrop',
        invocation: { modelInvocable: true, userInvocable: true },
      }),
    )
  })
}
