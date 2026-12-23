package dev.chavix.chesshint

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Foreground service: screen capture (MediaProjection) -> board reading -> Stockfish -> arrow overlay.
 * All capture/recognition/engine work runs on one worker thread; views are touched only on the main thread.
 */
class CaptureService : Service(), PanelView.Callbacks {

    private lateinit var wm: WindowManager
    private val main = Handler(Looper.getMainLooper())
    private lateinit var workerThread: HandlerThread
    private lateinit var worker: Handler

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var arrow: ArrowView? = null
    private var panel: PanelView? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var calibration: CalibrationView? = null

    private val recognizer = Recognizer()
    private lateinit var engine: UciEngine
    private lateinit var advisor: Advisor
    private lateinit var templateFile: File

    private var screenW = 0
    private var screenH = 0

    @Volatile private var rect: BoardRect? = null
    @Volatile private var whiteAtBottom = true
    @Volatile private var sideWhite = true
    @Volatile private var paused = false
    @Volatile private var running = false
    @Volatile private var calibrating = false
    @Volatile private var learnRequested = false
    @Volatile private var detectRequested = false
    @Volatile private var snapshotRequested = false
    @Volatile private var config = Config()
    /** Bumped whenever the answer on screen is outdated (settings, orientation, turn or board changed). */
    private val epoch = AtomicInteger()
    @Volatile private var resetRequested = false
    private var invalidStreak = 0
    private var lastAutoAttempt = 0L
    private var adviceKey: String? = null
    private var adviceRetryAt = 0L
    private var nextCaptureAt = 0L
    /** Castling rights still possible; a right never comes back once the king or rook has left its square. */
    private var castling = "KQkq"
    @Volatile private var manualRect = false
    @Volatile private var arrowShown = false
    /** Coarse picture of the board taken while the arrow is shown; a change in it triggers a clean read. */
    private var arrowSig: IntArray? = null
    private var overlapNoted = false

    private var frameBmp: Bitmap? = null
    private var pixels: IntArray? = null
    private var pendingKey: String? = null
    private var pendingCount = 0
    private var stableKey: String? = null
    private var stableBoard: CharArray? = null

    /**
     * Forget the position history; the next stable reading is taken as-is without flipping the turn. Safe from any
     * thread: the worker applies it at the start of its next tick, and an answer being computed is dropped.
     */
    private fun resetTracking() {
        resetRequested = true
        epoch.incrementAndGet()
        clearArrow()
    }

    private fun applyPendingReset() {
        if (!resetRequested) return
        resetRequested = false
        stableKey = null; stableBoard = null; pendingKey = null; pendingCount = 0; adviceKey = null
        invalidStreak = 0
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        if (running) return START_NOT_STICKY
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION") intent?.getParcelableExtra(EXTRA_DATA)
        }
        if (data == null || resultCode == 0) { stopSelf(); return START_NOT_STICKY }

        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        templateFile = File(filesDir, "templates.bin")
        engine = UciEngine(File(applicationInfo.nativeLibraryDir, "libstockfish.so"))
        advisor = Advisor(engine)
        workerThread = HandlerThread("chesshint-loop").also { it.start() }
        worker = Handler(workerThread.looper)

        loadPrefs()
        if (!startCapture(resultCode, data)) { stopSelf(); return START_NOT_STICKY }
        addOverlays()
        running = true

        worker.post {
            val err = engine.start()
            status(err ?: "Motor listo. " + nextStepHint())
        }
        worker.postDelayed({ tick() }, TICK_MS)
        return START_NOT_STICKY
    }

    private fun nextStepHint(): String = when {
        rect == null -> "Pulsa Auto (o Tablero para marcarlo a mano)."
        !recognizer.isReady -> "Pulsa Aprender con la posición inicial en pantalla."
        else -> "Listo."
    }

    // ---------------------------------------------------------------- setup

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "ChessHint", NotificationManager.IMPORTANCE_LOW))
        val n: Notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("ChessHint activo")
            .setSmallIcon(R.drawable.ic_stat_hint)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    @Suppress("DEPRECATION")
    private fun startCapture(resultCode: Int, data: Intent): Boolean {
        return try {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            val p = mpm.getMediaProjection(resultCode, data)
            p.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { main.post { stopSelf() } }
            }, main)
            projection = p

            val dm = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(dm)
            screenW = dm.widthPixels
            screenH = dm.heightPixels
            val r = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2)
            reader = r
            display = p.createVirtualDisplay(
                "chesshint", screenW, screenH, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null
            )
            true
        } catch (e: Exception) {
            Log.e(TAG, "capture setup failed", e)
            false
        }
    }

    private fun overlayParams(touchable: Boolean, w: Int, h: Int): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val lp = WindowManager.LayoutParams(
            w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return lp
    }

    private fun addOverlays() {
        val a = ArrowView(this)
        wm.addView(a, overlayParams(false, WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT))
        arrow = a

        val pp = overlayParams(true, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
        // Never above the status bar: with FLAG_LAYOUT_NO_LIMITS a panel at y=0 sits under it and the system
        // swallows the touches (notification shade), so the handle could not be dragged.
        pp.width = screenW - 32
        pp.x = 16
        val top = statusBarHeight() + 8
        val p = PanelView(this, pp, wm, screenH, top, navigationBarHeight(), this)
        p.setConfig(config, whiteAtBottom)
        p.setState(whiteAtBottom, sideWhite, paused)
        val known = rect
        // Next to the board when it is known (never over it); otherwise at the bottom: drag the header to move it.
        if (known == null || !p.fitAround(known, true)) p.placeAtBottom()
        wm.addView(p, pp)
        panel = p; panelParams = pp
    }

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 100
    }

    private fun navigationBarHeight(): Int {
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    // ---------------------------------------------------------------- prefs

    private fun loadPrefs() {
        val sp = getSharedPreferences("chesshint", MODE_PRIVATE)
        whiteAtBottom = sp.getBoolean("whiteAtBottom", true)
        val side = sp.getInt("side", 0)
        if (side > 0) rect = BoardRect(sp.getInt("left", 0), sp.getInt("top", 0), side)
        config = Config(
            mode = try { Mode.valueOf(sp.getString("mode", Mode.NORMAL.name) ?: Mode.NORMAL.name) } catch (_: Exception) { Mode.NORMAL },
            elo = sp.getInt("elo", 1900).coerceIn(Elo.MIN, Elo.MAX),
            personaIndex = sp.getInt("personaIndex", 0),
            strategyIndex = sp.getInt("strategyIndex", 0),
            gambitId = sp.getString("gambitId", null),
            analysisMs = sp.getInt("analysisMs", 1200).coerceIn(200, 10_000)
        )
        recognizer.load(templateFile)
    }

    private fun saveConfig(c: Config) {
        getSharedPreferences("chesshint", MODE_PRIVATE).edit()
            .putString("mode", c.mode.name).putInt("elo", c.elo)
            .putInt("personaIndex", c.personaIndex).putInt("strategyIndex", c.strategyIndex)
            .putString("gambitId", c.gambitId).putInt("analysisMs", c.analysisMs).apply()
    }

    private fun saveRect(r: BoardRect) {
        getSharedPreferences("chesshint", MODE_PRIVATE).edit()
            .putInt("left", r.left).putInt("top", r.top).putInt("side", r.side).apply()
    }

    private fun saveBottom() {
        getSharedPreferences("chesshint", MODE_PRIVATE).edit().putBoolean("whiteAtBottom", whiteAtBottom).apply()
    }

    // ---------------------------------------------------------------- UI helpers

    private fun status(text: String) {
        Log.i(TAG, text)
        main.post { panel?.setStatus(text) }
    }

    private fun refreshButtons() {
        main.post {
            panel?.setState(whiteAtBottom, sideWhite, paused)
        }
    }

    private fun clearArrow() {
        arrowShown = false
        arrowSig = null
        main.post { arrow?.clear() }
    }

    // ---------------------------------------------------------------- panel callbacks (main thread)

    override fun onAutoDetect() {
        detectRequested = true
        status("\uD83D\uDD0E Buscando el tablero en la pantalla\u2026")
    }

    override fun onSnapshot() {
        if (rect == null) { status("Primero necesito el tablero: pulsa Auto o Tablero."); return }
        snapshotRequested = true
        status("\uD83D\uDCF8 Guardando foto del tablero\u2026")
    }

    override fun onPanelResized() {
        val r = rect ?: return
        panel?.fitAround(r, false) // a size change the user made: move it aside if possible, never fold it
    }

    override fun onConfigChanged(config: Config) {
        this.config = config
        saveConfig(config)
        resetTracking()
        status("Modo: ${config.normalized(whiteAtBottom).describe()}. Recalculando\u2026")
    }

    override fun onCalibrate() {
        if (calibrating) return
        calibrating = true
        clearArrow()
        val v = CalibrationView(this) { r ->
            calibration?.let { try { wm.removeView(it) } catch (_: Exception) {} }
            calibration = null
            calibrating = false
            if (r != null) {
                rect = r
                manualRect = true
                saveRect(r)
                panel?.fitAround(r, true)
                resetTracking()
                status("Tablero: x=${r.left} y=${r.top} lado=${r.side}. " + nextStepHint())
            } else {
                resetTracking() // the arrow was cleared when the drag started
                status("Marcado cancelado o demasiado pequeño.")
            }
        }
        calibration = v
        wm.addView(v, overlayParams(true, WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT))
    }

    override fun onLearn() {
        learnRequested = true
        status("\uD83E\uDDE0 Aprendiendo piezas de la pr\u00F3xima captura\u2026")
    }

    override fun onToggleBottom() {
        whiteAtBottom = !whiteAtBottom
        saveBottom()
        resetTracking()
        refreshButtons()
    }

    override fun onToggleTurn() {
        sideWhite = !sideWhite
        resetTracking()
        refreshButtons()
    }

    override fun onTogglePause() {
        paused = !paused
        resetTracking() // drops any answer in flight and recomputes the arrow on resume
        refreshButtons()
    }

    override fun onQuit() { stopSelf() }

    // ---------------------------------------------------------------- worker loop

    private fun tick() {
        if (!running) return
        try {
            doTick()
        } catch (e: Exception) {
            Log.e(TAG, "tick failed", e)
            status("error: ${e.message}")
        } finally {
            if (running) worker.postDelayed({ tick() }, TICK_MS)
        }
    }

    private fun panelOverlaps(r: BoardRect): Boolean {
        val p = panel ?: return false
        val pp = panelParams ?: return false
        val pw = if (p.width > 0) p.width else p.measuredWidth // what is really on screen
        val ph = if (p.height > 0) p.height else p.measuredHeight
        if (pw == 0 || ph == 0) return false
        return pp.x < r.left + r.side && pp.x + pw > r.left && pp.y < r.top + r.side && pp.y + ph > r.top
    }

    private fun doTick() {
        val ver = epoch.get() // read before anything else: an answer built from older state is dropped at the end
        applyPendingReset()
        if (paused || calibrating) return
        if (detectRequested) { detectRequested = false; detectBoard(); return }
        val r = rect
        if (r == null) {
            // No board yet: look for it on the whole screen by itself (at most every 10 s), no button needed.
            val now = SystemClock.uptimeMillis()
            if (now - lastAutoAttempt > AUTO_RETRY_MS) {
                lastAutoAttempt = now
                if (!detectBoard() && learnRequested) {
                    learnRequested = false
                    status("No encontr\u00E9 el tablero, as\u00ED que no puedo aprender. Usa Tablero y m\u00E1rcalo a mano.")
                }
            } else {
                status(nextStepHint())
            }
            return
        }
        if (!learnRequested && !snapshotRequested && !recognizer.isReady) { status(nextStepHint()); return }
        if (r.left < 0 || r.top < 0 || r.left + r.side > screenW || r.top + r.side > screenH) {
            status("El recuadro del tablero queda fuera de la pantalla: vuelve a marcarlo."); return
        }

        // The panel must never be over the board: the capture would read the panel instead of the pieces.
        if (panelOverlaps(r)) {
            if (learnRequested || snapshotRequested) {
                // The player asked for a capture: make the panel small / move it aside, then capture next tick.
                main.post { panel?.fitAround(r, true) }
                return
            }
            if (!overlapNoted) {
                overlapNoted = true
                status("\uD83D\uDCD0 El panel tapa el tablero: pl\u00EDegalo (toca el t\u00EDtulo) o arr\u00E1stralo fuera del tablero.")
            }
            return
        }
        overlapNoted = false

        val now = SystemClock.uptimeMillis()
        if (arrowShown && !learnRequested && !snapshotRequested) {
            // The arrow is on screen: look at the board without hiding it (no blinking) and only do a clean read
            // when the picture actually changed.
            if (now < nextCaptureAt) return
            nextCaptureAt = now + ARROW_POLL_MS
            val quick = capturePixels(r, hideArrow = false) ?: return
            val sig = BoardSignature.of(quick, r.side)
            val last = arrowSig
            arrowSig = sig
            if (last == null || !BoardSignature.changed(last, sig)) return
        }
        val px = capturePixels(r, hideArrow = true) ?: return

        if (snapshotRequested) {
            snapshotRequested = false
            saveSnapshot(px, r)
            main.post { panel?.restoreIfFits(r) }
            return
        }

        if (learnRequested) {
            learnRequested = false
            val res = recognizer.learn(px, r.side, whiteAtBottom)
            val error = res.error
            if (error == null) {
                if (res.whiteAtBottom != whiteAtBottom) { whiteAtBottom = res.whiteAtBottom; saveBottom() }
                recognizer.save(templateFile)
                main.post { panel?.restoreIfFits(r) }
                sideWhite = true
                castling = "KQkq"
                resetTracking()
                refreshButtons()
                val who = if (whiteAtBottom) "blancas" else "negras"
                status(
                    if (res.autoDetected) "\uD83E\uDDE0 Piezas aprendidas. Detect\u00E9 que juegas con $who (abajo). Se asume turno de blancas (bot\u00F3n Turno para corregir)."
                    else "\uD83E\uDDE0 Piezas aprendidas, pero no pude deducir tu color por la imagen: us\u00E9 \u00ABAbajo: ${if (whiteAtBottom) "Blancas" else "Negras"}\u00BB. Si es al rev\u00E9s, c\u00E1mbialo y vuelve a Aprender."
                )
            } else {
                status(error)
            }
            return
        }

        val board = recognizer.readBoard(px, r.side, whiteAtBottom, stableBoard)
        val problem = Chess.validate(board)
        if (problem != null) {
            invalidStreak++
            status("\u26A0\uFE0F Lectura inv\u00E1lida ($invalidStreak): $problem | " + Chess.toFen(board, true).substringBefore(' '))
            clearArrow()
            // Keeps trying every tick; after ~2 s of bad frames the board may have moved, so look for it again.
            if (!manualRect && (invalidStreak == 4 || (invalidStreak > 4 && (invalidStreak - 4) % 12 == 0))) detectRequested = true
            return
        }
        if (invalidStreak > 0) {
            status("\u2705 Lectura recuperada tras $invalidStreak intentos fallidos.")
            invalidStreak = 0
        }

        // A position must be identical in two consecutive frames before it is trusted (piece animations).
        val key = String(board)
        if (key != stableKey && arrowShown) clearArrow() // the position moved on: drop the old arrow, poll fast again
        if (key != pendingKey) { pendingKey = key; pendingCount = 1; return }
        pendingCount++
        if (pendingCount < 2) return

        if (key != stableKey) {
            val prev = stableBoard
            if (prev != null) {
                // Prefer who actually moved (pieces that arrived); fall back to "each change flips the turn".
                sideWhite = Chess.nextTurn(prev, board, sideWhite)
            }
            castling = Chess.updateCastling(castling, board)
            stableKey = key
            stableBoard = board.copyOf()
            adviceKey = null
            refreshButtons()
            clearArrow()
        }
        // The side that is NOT to move can never be in check. If it is, the turn is wrong: fix it instead of
        // advising the wrong side (e.g. a pawn move for a king that is in check).
        val otherInCheck = Chess.inCheck(board, !sideWhite)
        if (otherInCheck) {
            if (Chess.inCheck(board, sideWhite)) {
                if (adviceKey != key) {
                    adviceKey = key
                    status("\u26A0\uFE0F Lectura imposible: los dos reyes est\u00E1n en jaque. Pulsa Foto y m\u00E1ndamela.")
                }
                return
            }
            sideWhite = !sideWhite
            adviceKey = null
            refreshButtons()
        }
        if (adviceKey == key) return

        if (sideWhite != whiteAtBottom) {
            adviceKey = key
            status("\u23F3 Turno del rival.")
            return
        }
        if (SystemClock.uptimeMillis() < adviceRetryAt) return

        val err = engine.start()
        if (err != null) { adviceRetryAt = SystemClock.uptimeMillis() + RETRY_MS; status(err); return }
        val cfg = config.normalized(whiteAtBottom)
        status("\uD83E\uDD14 Pensando\u2026 (${cfg.describe()})")
        val advice = advisor.advise(board, sideWhite, whiteAtBottom, cfg, castling)
        if (ver != epoch.get()) return // settings or position changed meanwhile; the next tick recomputes

        val move = advice?.let { Chess.parseMove(it.uci) }
        if (advice == null || move == null) {
            val fen = Chess.toFen(board, sideWhite, castling)
            if (engine.hasLegalMoves(fen) == false) {
                adviceKey = key
                status("\uD83C\uDFC1 No hay jugadas legales: la partida termin\u00F3 (o la lectura es incorrecta).")
            } else {
                adviceRetryAt = SystemClock.uptimeMillis() + RETRY_MS
                status("El motor no devolvi\u00F3 jugada para: $fen")
            }
            return
        }
        val piece = board[move.from]
        if (piece == ' ' || piece.isUpperCase() != sideWhite) {
            adviceKey = key
            status("\u26A0\uFE0F La jugada ${advice.uci} no encaja con el tablero le\u00EDdo (\u00BFlectura equivocada o turno mal puesto?). Prueba Foto y Turno.")
            return
        }
        adviceKey = key
        val showRect = r
        val bottom = whiteAtBottom
        val brilliantMove = advice.brilliant
        main.post {
            if (ver == epoch.get()) {
                arrowShown = true
                arrow?.show(showRect, move, bottom, brilliantMove)
            }
        }
        status("${Chess.symbol(piece)} ${Chess.squareName(move.from)} \u2192 ${Chess.squareName(move.to)}\n${advice.note}")
    }

    /** Saves a PNG of the board crop and a text file with what the app understood, to help find reading problems. */
    private fun saveSnapshot(px: IntArray, r: BoardRect) {
        val dir = getExternalFilesDir(null) ?: filesDir
        try {
            val bmp = Bitmap.createBitmap(px, r.side, r.side, Bitmap.Config.ARGB_8888)
            File(dir, "chesshint-foto.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val info = StringBuilder()
            info.appendLine("ChessHint foto")
            info.appendLine("pantalla: ${screenW}x$screenH")
            info.appendLine("tablero: x=${r.left} y=${r.top} lado=${r.side}")
            info.appendLine("blancas abajo: $whiteAtBottom | turno blancas: $sideWhite | pausa: $paused")
            info.appendLine("modo: ${config.describe()}")
            if (recognizer.isReady) {
                val board = recognizer.readBoard(px, r.side, whiteAtBottom, null)
                info.appendLine("lectura: " + Chess.toFen(board, sideWhite))
                info.appendLine("validaci\u00F3n: " + (Chess.validate(board) ?: "ok"))
            } else {
                info.appendLine("lectura: sin plantillas aprendidas")
            }
            File(dir, "chesshint-foto.txt").writeText(info.toString())
            status("\uD83D\uDCF8 Guardado chesshint-foto.png y .txt en: ${dir.absolutePath}")
        } catch (e: Exception) {
            status("No pude guardar la foto: ${e.message}")
        }
    }

    /** Grabs the whole screen (arrow and panel hidden) and looks for the checkerboard. */
    private fun detectBoard(): Boolean {
        val rd = reader ?: return false
        while (true) { val stale = rd.acquireLatestImage() ?: break; stale.close() }
        main.post { arrow?.visibility = View.INVISIBLE; panel?.visibility = View.INVISIBLE }
        SystemClock.sleep(HIDE_WAIT_MS)
        var grabbed: Bitmap? = null
        try {
            grabbed = grabFrame(rd, requireFresh = true)
        } finally {
            main.post { arrow?.visibility = View.VISIBLE; panel?.visibility = View.VISIBLE }
        }
        val bmp = grabbed
        if (bmp == null) { status("No pude capturar la pantalla. Prueba otra vez."); return false }

        val h = bmp.height
        val stride = bmp.width
        val full = IntArray(stride * h)
        bmp.getPixels(full, 0, stride, 0, 0, stride, h)
        val found = BoardFinder.find(full, stride, minOf(screenW, stride), h)
        if (found == null) {
            status("No encontré el tablero. Usa Tablero y márcalo a mano.")
            return false
        }
        rect = found
        manualRect = false
        saveRect(found)
        resetTracking()
        main.post { arrow?.showOutline(found); panel?.fitAround(found, true) }
        status("Tablero: x=${found.left} y=${found.top} lado=${found.side} (marco verde). " + nextStepHint())
        return true
    }

    /**
     * Captures the board region. With [hideArrow] the arrow (and the board outline) are hidden for a moment first,
     * because the capture would otherwise include them. The panel is never hidden: it is kept off the board instead.
     */
    private fun capturePixels(r: BoardRect, hideArrow: Boolean): IntArray? {
        val rd = reader ?: return null
        val hide = hideArrow && (arrowShown || arrow?.hasOutline == true)
        if (hide) {
            while (true) { val stale = rd.acquireLatestImage() ?: break; stale.close() }
            main.post { arrow?.visibility = View.INVISIBLE }
            SystemClock.sleep(HIDE_WAIT_MS)
        }
        var grabbed: Bitmap? = null
        try {
            grabbed = grabFrame(rd, requireFresh = hide)
        } finally {
            if (hide) main.post { arrow?.visibility = View.VISIBLE }
        }
        val bmp = grabbed ?: return null

        var px = pixels
        if (px == null || px.size != r.side * r.side) { px = IntArray(r.side * r.side); pixels = px }
        bmp.getPixels(px, 0, r.side, r.left, r.top, r.side, r.side)
        return px
    }

    private fun grabFrame(rd: ImageReader, requireFresh: Boolean): Bitmap? {
        var img: Image? = rd.acquireLatestImage()
        if (img == null && requireFresh) {
            val deadline = SystemClock.uptimeMillis() + FRESH_FRAME_TIMEOUT_MS
            while (img == null && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(30)
                img = rd.acquireLatestImage()
            }
        }
        if (img == null) return if (requireFresh) null else frameBmp // static screen: no new frame is produced
        try {
            val plane = img.planes[0]
            val w = plane.rowStride / plane.pixelStride
            var bmp = frameBmp
            if (bmp == null || bmp.width != w || bmp.height != img.height) {
                bmp = Bitmap.createBitmap(w, img.height, Bitmap.Config.ARGB_8888)
                frameBmp = bmp
            }
            bmp.copyPixelsFromBuffer(plane.buffer)
            return bmp
        } finally {
            img.close()
        }
    }

    // ---------------------------------------------------------------- teardown

    override fun onDestroy() {
        running = false
        if (::worker.isInitialized) worker.removeCallbacksAndMessages(null)
        if (::workerThread.isInitialized) workerThread.quitSafely()
        for (v in listOf<View?>(arrow, panel, calibration)) {
            if (v != null) try { wm.removeView(v) } catch (_: Exception) {}
        }
        arrow = null; panel = null; calibration = null
        try { display?.release() } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        if (::engine.isInitialized) {
            val e = engine
            Thread({ e.close() }, "chesshint-close").start() // close() can wait for a running search
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "data"
        private const val TAG = "ChessHint"
        private const val CHANNEL = "chesshint"
        private const val NOTIF_ID = 1
        private const val TICK_MS = 450L
        private const val HIDE_WAIT_MS = 150L
        private const val FRESH_FRAME_TIMEOUT_MS = 450L
        private const val AUTO_RETRY_MS = 10_000L
        private const val RETRY_MS = 2_000L
        private const val ARROW_POLL_MS = 600L
    }
}
