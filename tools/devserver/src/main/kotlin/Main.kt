import com.tizaesi.landropserver.server.FileServer
import java.io.File

/**
 * Desktop harness for the LanDrop HTTP core: serves the real web assets so the
 * UI can be exercised without an Android device.
 */
fun main(args: Array<String>) {
    val project = File(System.getProperty("user.dir")).canonicalFile
    val app = project.parentFile.parentFile
    val assets = File(app, "app/src/main/assets")
    val root = File(args.getOrNull(0) ?: "/tmp/landrop-root")
    val port = args.getOrNull(1)?.toIntOrNull() ?: 8099
    root.mkdirs()
    val server = FileServer(
        port = port,
        rootDir = root,
        password = System.getenv("LANDROP_PASSWORD")?.takeIf { it.isNotBlank() },
        readOnly = System.getenv("LANDROP_READONLY") == "1",
        deviceName = "JVM Harness",
        publicUrl = "http://127.0.0.1:$port",
        accentColor = System.getenv("LANDROP_ACCENT") ?: "#00696D",
        darkTheme = false,
        cacheDir = File("/tmp/landrop-cache").apply { mkdirs() },
        assetLoader = { name ->
            val file = File(assets, name)
            if (file.isFile) file.readBytes() else null
        }
    )
    server.start()
    println("LanDrop harness listening on http://127.0.0.1:$port  root=${root.absolutePath}")
    Runtime.getRuntime().addShutdownHook(Thread { server.stop() })
    Thread.sleep(Long.MAX_VALUE)
}
