package com.tizaesi.landropserver.server

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 路径沙箱是文件站、AI 工具、MCP 工具共用的边界，越界必须被拒绝。
 */
class SandboxTest {

    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("landrop-sandbox").toFile()
        File(root, "Download").mkdirs()
        File(root, "Download/demo.txt").writeText("hi")
        Sandbox.setRoot(root)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `根路径解析到共享目录`() {
        assertEquals(root.canonicalPath, Sandbox.resolve("/").canonicalPath)
        assertEquals(root.canonicalPath, Sandbox.resolve(null).canonicalPath)
    }

    @Test
    fun `普通子路径可以解析`() {
        assertEquals(
            File(root, "Download/demo.txt").canonicalPath,
            Sandbox.resolve("/Download/demo.txt").canonicalPath
        )
    }

    @Test
    fun `父目录穿越被拒绝`() {
        for (bad in listOf("../etc/passwd", "/../etc/passwd", "Download/../../etc", "/a/../../b")) {
            var rejected = false
            try {
                Sandbox.resolve(bad)
            } catch (e: Sandbox.AccessException) {
                rejected = true
                assertEquals(403, e.status)
            }
            assertTrue("未拒绝：$bad", rejected)
        }
    }

    @Test
    fun `相对路径与展示名`() {
        assertEquals("/", Sandbox.relative(root))
        assertEquals("/Download", Sandbox.relative(File(root, "Download")))
    }
}
