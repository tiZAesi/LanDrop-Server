package com.tizaesi.landropserver.server

/**
 * 服务器与 App 之间的回调：让 HTTP 层能启动/停止服务，而不直接依赖 Android 上下文。
 */
class HostHooks(
    val version: String,
    val deviceName: String,
    val isRunning: () -> Boolean,
    val start: () -> Boolean,
    val stop: () -> Unit,
    val restart: () -> Unit,
    val lastError: () -> String?
)
