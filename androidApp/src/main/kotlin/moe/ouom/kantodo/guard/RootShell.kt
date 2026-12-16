package moe.ouom.kantodo.guard

import java.io.BufferedReader
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 常驻的 root shell，避免每秒读状态都新开 su。命令只由常量和整数拼成，不含用户输入。 */
internal class RootShell(private val command: List<String>) {
    private class Session(val process: Process, val reader: BufferedReader)

    private val mutex = Mutex()
    private val watchdog = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "root-shell-watchdog").apply { isDaemon = true } }
    private var session: Session? = null

    /** 返回输出，无 root 或超时返回 null。 */
    suspend fun run(line: String): String? = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                exec(line)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                closeSession()
                null
            }
        }
    }

    suspend fun close() = mutex.withLock { closeSession() }

    private fun exec(line: String): String? {
        val s = session?.takeIf { it.process.isAlive } ?: open().also { session = it }
        // 超时后结束进程，使阻塞的读取返回
        val timeout = watchdog.schedule({ s.process.destroyForcibly() }, 10, TimeUnit.SECONDS)
        try {
            s.process.outputStream.run {
                write("$line\necho $END\n".toByteArray())
                flush()
            }
            val out = StringBuilder()
            while (true) {
                val read = s.reader.readLine() ?: throw IOException("shell 已退出")
                if (read == END) return out.toString()
                out.append(read).append('\n')
            }
        } finally {
            timeout.cancel(false)
        }
    }

    private fun open(): Session {
        val p = ProcessBuilder(command).redirectErrorStream(true).start()
        return Session(p, p.inputStream.bufferedReader())
    }

    private fun closeSession() {
        session?.process?.destroy()
        session = null
    }

    private companion object {
        const val END = "__kantodo_end__"
    }
}
