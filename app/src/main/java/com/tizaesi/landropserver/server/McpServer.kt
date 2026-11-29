package com.tizaesi.landropserver.server

import org.json.JSONArray
import org.json.JSONObject

/**
 * 极简 MCP 服务端（Streamable HTTP，JSON 响应）。
 *
 * DSH / DSHA / DSH Go 只要把 MCP 地址填成 `http://<手机IP>:<端口>/mcp`，
 * 并在请求头带上 `X-LanDrop-Token`，就能拿到 LanDrop 的全部工具。
 * 这里只实现 initialize / tools/list / tools/call / ping 四个必要方法。
 */
object McpServer {

    const val PROTOCOL_VERSION = "2024-11-05"

    class Result(val status: Int, val body: String, val notification: Boolean = false)

    fun handle(payload: String): Result {
        val request = try {
            JSONObject(payload)
        } catch (e: Exception) {
            return Result(400, errorResponse(null, -32700, "JSON 解析失败"))
        }
        val method = request.optString("method")
        val id = if (request.has("id") && !request.isNull("id")) request.get("id") else null
        if (id == null || method.startsWith("notifications/")) {
            // 通知类消息不需要回复
            return Result(202, "", notification = true)
        }
        return when (method) {
            "initialize" -> Result(
                200,
                ok(id, initializeResult(request.optJSONObject("params")?.optString("protocolVersion")))
            )
            "tools/list" -> Result(200, ok(id, toolsList()))
            "tools/call" -> Result(200, callTool(id, request.optJSONObject("params")))
            "ping" -> Result(200, ok(id, JSONObject()))
            "resources/list" -> Result(200, ok(id, JSONObject().put("resources", JSONArray())))
            "prompts/list" -> Result(200, ok(id, JSONObject().put("prompts", JSONArray())))
            else -> Result(200, errorResponse(id, -32601, "不支持的方法：$method"))
        }
    }

    /**
     * 协商协议版本：客户端传来的版本形如 2025-06-18 时原样回显，
     * 避免不同版本的 MCP SDK（DSH 用官方 SDK）握手失败。
     */
    private fun initializeResult(requested: String?): JSONObject = JSONObject()
        .put(
            "protocolVersion",
            requested?.takeIf { it.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$")) } ?: PROTOCOL_VERSION
        )
        .put(
            "capabilities", JSONObject()
                .put("tools", JSONObject().put("listChanged", false))
        )
        .put(
            "serverInfo", JSONObject()
                .put("name", "landrop-server")
                .put("version", "2.0.0")
        )
        .put(
            "instructions",
            "LanDrop Server 是一台 Android 手机上的局域网服务器。工具覆盖：文件读写（fs_*）、" +
                "shell 命令（term_exec）、代码运行（run_code）、HTTP 调试（http_request）、" +
                "项目与服务器控制。返回值为 JSON 文本，ok=false 时看 error 字段。"
        )

    private fun toolsList(): JSONObject {
        val array = JSONArray()
        AgentTools.schemas().forEach { schema ->
            @Suppress("UNCHECKED_CAST")
            val fn = (schema as Map<String, Any?>)["function"] as Map<*, *>
            val properties = (fn["parameters"] as Map<*, *>)["properties"] as Map<*, *>
            val inputSchema = JSONObject()
                .put("type", "object")
            val propsJson = JSONObject()
            properties.forEach { (key, value) ->
                @Suppress("UNCHECKED_CAST")
                val map = value as Map<String, Any?>
                val propJson = JSONObject().put("type", map["type"].toString())
                map["description"]?.let { propJson.put("description", it.toString()) }
                if (map["items"] != null) {
                    @Suppress("UNCHECKED_CAST")
                    val items = map["items"] as Map<String, Any?>
                    propJson.put("items", JSONObject().put("type", items["type"].toString()))
                }
                propsJson.put(key.toString(), propJson)
            }
            inputSchema.put("properties", propsJson)
            val required = (fn["parameters"] as Map<*, *>)["required"]
            if (required is List<*> && required.isNotEmpty()) {
                inputSchema.put("required", JSONArray(required))
            }
            array.put(
                JSONObject()
                    .put("name", fn["name"].toString())
                    .put("description", fn["description"].toString())
                    .put("inputSchema", inputSchema)
            )
        }
        return JSONObject().put("tools", array)
    }

    private fun callTool(id: Any?, params: JSONObject?): String {
        if (params == null) return errorResponse(id, -32602, "缺少 params")
        val name = params.optString("name")
        if (name.isBlank()) return errorResponse(id, -32602, "缺少工具名")
        val argsJson = params.optJSONObject("arguments") ?: JSONObject()
        val args = LinkedHashMap<String, Any?>()
        argsJson.keys().forEach { key -> args[key] = argsJson.opt(key) }
        val result = AgentTools.execute(name, args)
        val text = MiniJson.write(result)
        val isError = result["ok"] == false
        val content = JSONArray().put(
            JSONObject().put("type", "text").put("text", text)
        )
        val body = JSONObject()
            .put("content", content)
            .put("isError", isError)
        if (result["error"] != null) {
            body.put("structuredContent", JSONObject().put("ok", false).put("error", result["error"].toString()))
        }
        return ok(id, body)
    }

    private fun ok(id: Any?, result: JSONObject): String = JSONObject()
        .put("jsonrpc", "2.0")
        .put("id", id)
        .put("result", result)
        .toString()

    private fun errorResponse(id: Any?, code: Int, message: String): String = JSONObject()
        .put("jsonrpc", "2.0")
        .put("id", id ?: JSONObject.NULL)
        .put("error", JSONObject().put("code", code).put("message", message))
        .toString()

    /** 供 App 内「MCP 接入说明」使用。 */
    fun sampleConfig(url: String, token: String): String = """
        {
          "mcpServers": {
            "landrop": {
              "type": "streamable-http",
              "url": "$url/mcp",
              "headers": { "X-LanDrop-Token": "$token" }
            }
          }
        }
    """.trimIndent()
}
