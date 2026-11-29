package com.tizaesi.landropserver.server

/**
 * Android 的 java.lang.Process 没有 Java 9 的 pid()/descendants()，
 * 这里用反射兼容：拿不到就退化为 -1 / 只结束主进程。
 */
object ProcessUtil {

    fun pidOf(process: Process?): Int {
        if (process == null) return -1
        return try {
            val method = process.javaClass.getMethod("pid")
            (method.invoke(process) as? Long)?.toInt() ?: -1
        } catch (_: Throwable) {
            -1
        }
    }

    fun isAlive(process: Process?): Boolean = try {
        process?.isAlive == true
    } catch (_: Throwable) {
        false
    }

    /** 先尝试结束子进程，再结束主进程。 */
    fun destroyTree(process: Process?) {
        if (process == null) return
        try {
            val method = process.javaClass.getMethod("descendants")
            val stream = method.invoke(process)
            if (stream is java.util.stream.Stream<*>) {
                stream.forEach { handle ->
                    try {
                        handle?.javaClass?.getMethod("destroy")?.invoke(handle)
                    } catch (_: Throwable) {
                    }
                }
            }
        } catch (_: Throwable) {
        }
        try {
            process.destroy()
        } catch (_: Throwable) {
        }
    }
}
