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
class UciEngine(private val exe: File) : Analyser {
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

    /** Sends strength/MultiPV options before a search and waits until the engine has applied them. */
    private fun configure(multiPv: Int, elo: Int?): Boolean {
        send("setoption name MultiPV value ${multiPv.coerceIn(1, 40)}")
        if (elo != null) {
            send("setoption name UCI_LimitStrength value true")
            send("setoption name UCI_Elo value ${elo.coerceIn(ELO_MIN, ELO_MAX)}")
        } else {
            send("setoption name UCI_LimitStrength value false")
        }
        send("isready")
        return waitFor("readyok", 3000)
    }

    /** Reads engine output until "bestmove", keeping the deepest non-bound line of every MultiPV index. */
    private fun readSearch(r: BufferedReader): SearchResult? {
        val byIndex = HashMap<Int, Uci.Info>()
        var line = r.readLine()
        while (line != null) {
            if (line.startsWith("bestmove")) {
                val best = line.split(' ').getOrNull(1)?.takeIf { it != "(none)" }
                val lines = byIndex.entries.sortedBy { it.key }.map { Candidate(it.value.move, it.value.cp) }
                return SearchResult(best, lines)
            }
            val info = Uci.parseInfo(line)
            if (info != null && !info.bound) {
                val old = byIndex[info.multipv]
                if (old == null || info.depth >= old.depth) byIndex[info.multipv] = info
            }
            line = r.readLine()
        }
        return null
    }

    @Synchronized
    override fun search(fen: String, movetimeMs: Int, multiPv: Int, elo: Int?): SearchResult? {
        if (start() != null) return null
        val r = reader ?: return null
        return try {
            if (!configure(multiPv, elo)) { // a reader stuck on the old wait would eat the next answer: restart
                proc?.destroy(); proc = null
                return null
            }
            send("position fen $fen")
            send("go movetime $movetimeMs")
            runWithTimeout(r, movetimeMs + 3000L)
        } catch (e: Exception) {
            proc?.destroy(); proc = null
            null
        }
    }

    @Synchronized
    override fun hasLegalMoves(fen: String): Boolean? {
        if (start() != null) return null
        val r = reader ?: return null
        return try {
            send("position fen $fen")
            send("go depth 1")
            val res = runWithTimeout(r, 4000L) ?: return null
            res.best != null
        } catch (e: Exception) {
            proc?.destroy(); proc = null
            null
        }
    }

    private fun runWithTimeout(r: BufferedReader, timeoutMs: Long): SearchResult? {
        val task = pool.submit(Callable<SearchResult?> { readSearch(r) })
        return try {
            task.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            task.cancel(true)
            proc?.destroy(); proc = null // restarted on the next call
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
        // Stockfish 16/17 range for UCI_Elo. Older builds clamp the value themselves.
        const val ELO_MIN = Elo.MIN
        const val ELO_MAX = Elo.MAX
    }
}
