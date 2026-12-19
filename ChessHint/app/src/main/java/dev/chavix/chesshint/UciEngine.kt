package dev.chavix.chesshint

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Minimal UCI wrapper around an engine executable (Stockfish packaged as libstockfish.so). */
class UciEngine(private val exe: File) {
    private var proc: Process? = null
    private var reader: BufferedReader? = null
    private var writer: OutputStreamWriter? = null
    private val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "uci").apply { isDaemon = true } }

    /** Returns null on success, otherwise a human-readable error. */
    @Synchronized
    fun start(): String? {
        if (proc?.isAlive == true) return null
        if (!exe.exists()) return "no existe ${exe.absolutePath} (falta libstockfish.so en jniLibs/arm64-v8a)"
        return try {
            val p = ProcessBuilder(exe.absolutePath).redirectErrorStream(true).start()
            proc = p
            reader = BufferedReader(InputStreamReader(p.inputStream))
            writer = OutputStreamWriter(p.outputStream)
            send("uci")
            if (!waitFor("uciok", 5000)) return fail("el motor no respondió uciok")
            send("setoption name Threads value $THREADS")
            send("setoption name Hash value $HASH_MB")
            send("isready")
            if (!waitFor("readyok", 5000)) return fail("el motor no respondió readyok")
            null
        } catch (e: Exception) {
            fail("no se pudo ejecutar el motor: ${e.message}")
        }
    }

    private fun fail(msg: String): String {
        proc?.destroy(); proc = null
        return msg
    }

    private fun send(cmd: String) {
        val w = writer ?: return
        w.write(cmd); w.write("\n"); w.flush()
    }

    private fun waitFor(token: String, timeoutMs: Long): Boolean {
        val r = reader ?: return false
        val task = pool.submit(Callable<Boolean> {
            var line = r.readLine()
            while (line != null) {
                if (line.startsWith(token)) return@Callable true
                line = r.readLine()
            }
            false
        })
        return try {
            task.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            task.cancel(true); false
        } catch (e: Exception) {
            false
        }
    }

    /** Best move in UCI notation ("e2e4"), or null if the engine failed or found none. */
    @Synchronized
    fun bestMove(fen: String, movetimeMs: Int): String? {
        if (start() != null) return null
        val r = reader ?: return null
        return try {
            send("position fen $fen")
            send("go movetime $movetimeMs")
            val task = pool.submit(Callable<String?> {
                var line = r.readLine()
                while (line != null) {
                    if (line.startsWith("bestmove")) {
                        return@Callable line.split(' ').getOrNull(1)?.takeIf { it != "(none)" }
                    }
                    line = r.readLine()
                }
                null
            })
            try {
                task.get(movetimeMs + 3000L, TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                task.cancel(true)
                proc?.destroy(); proc = null // restarted on the next call
                null
            }
        } catch (e: Exception) {
            proc?.destroy(); proc = null
            null
        }
    }

    @Synchronized
    fun close() {
        try { send("quit") } catch (_: Exception) {}
        proc?.destroy(); proc = null
        pool.shutdownNow()
    }

    companion object {
        const val THREADS = 2
        const val HASH_MB = 64
    }
}
