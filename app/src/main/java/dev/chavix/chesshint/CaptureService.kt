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
    @Volatile private var arrowShown = false

    private var frameBmp: Bitmap? = null
    private var pixels: IntArray? = null
    private var pendingKey: String? = null
    private var pendingCount = 0
    private var stableKey: String? = null
    private var stableBoard: CharArray? = null

    /** Forget the position history; the next stable reading is taken as-is without flipping the turn. */
    private fun resetTracking() { stableKey = null; stableBoard = null; pendingKey = null }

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
            .setSmallIcon(android.R.drawable.ic_menu_view)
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
        // Start below the status bar: with FLAG_LAYOUT_NO_LIMITS a panel at y=0 sits under it and the system
        // swallows the touches (notification shade), so the handle could not be dragged.
        pp.width = screenW - 32
        pp.x = 16; pp.y = statusBarHeight() + 8
        val p = PanelView(this, pp, wm, this)
        wm.addView(p, pp)
        panel = p; panelParams = pp
        refreshButtons()
    }

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 100
    }

    // ---------------------------------------------------------------- prefs

    private fun loadPrefs() {
        val sp = getSharedPreferences("chesshint", MODE_PRIVATE)
        whiteAtBottom = sp.getBoolean("whiteAtBottom", true)
        val side = sp.getInt("side", 0)
        if (side > 0) rect = BoardRect(sp.getInt("left", 0), sp.getInt("top", 0), side)
        recognizer.load(templateFile)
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
            panel?.bottomButton?.text = if (whiteAtBottom) "Abajo: Blancas" else "Abajo: Negras"
            panel?.turnButton?.text = if (sideWhite) "Turno: Blancas" else "Turno: Negras"
            panel?.pauseButton?.text = if (paused) "Reanudar" else "Pausa"
        }
    }

    private fun clearArrow() {
        arrowShown = false
        main.post { arrow?.clear() }
    }

    // ---------------------------------------------------------------- panel callbacks (main thread)

    override fun onAutoDetect() {
        detectRequested = true
        status("Buscando el tablero en la pantalla…")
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
                saveRect(r)
                resetTracking()
                status("Tablero: x=${r.left} y=${r.top} lado=${r.side}. " + nextStepHint())
            } else {
                status("Marcado cancelado o demasiado pequeño.")
            }
        }
        calibration = v
        wm.addView(v, overlayParams(true, WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT))
    }

    override fun onLearn() {
        learnRequested = true
        status("Aprendiendo piezas de la próxima captura…")
    }

    override fun onToggleBottom() {
        whiteAtBottom = !whiteAtBottom
        saveBottom()
        resetTracking()
        clearArrow(); refreshButtons()
    }

    override fun onToggleTurn() {
        sideWhite = !sideWhite
        resetTracking()
        clearArrow(); refreshButtons()
    }

    override fun onTogglePause() {
        paused = !paused
        if (paused) clearArrow()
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
        val pw = p.measuredWidth
        val ph = p.measuredHeight
        if (pw == 0 || ph == 0) return false
        return pp.x < r.left + r.side && pp.x + pw > r.left && pp.y < r.top + r.side && pp.y + ph > r.top
    }

    private fun doTick() {
        if (paused || calibrating) return
        if (detectRequested) { detectRequested = false; detectBoard(); return }
        val r = rect
        if (r == null) { status(nextStepHint()); return }
        if (!learnRequested && !recognizer.isReady) { status(nextStepHint()); return }
        if (r.left < 0 || r.top < 0 || r.left + r.side > screenW || r.top + r.side > screenH) {
            status("El recuadro del tablero queda fuera de la pantalla: vuelve a marcarlo."); return
        }

        val px = capturePixels(r) ?: return

        if (learnRequested) {
            learnRequested = false
            val err = recognizer.learn(px, r.side, whiteAtBottom)
            if (err == null) {
                recognizer.save(templateFile)
                sideWhite = true; resetTracking()
                refreshButtons()
                status("Piezas aprendidas. Se asume que juegan blancas (botón Turno para corregir).")
            } else {
                status(err)
            }
            return
        }

        val board = recognizer.readBoard(px, r.side, whiteAtBottom)
        val problem = Chess.validate(board)
        if (problem != null) { status("Lectura inválida: $problem"); clearArrow(); return }

        // A position must be identical in two consecutive frames before it is trusted (piece animations).
        val key = String(board)
        if (key != pendingKey) { pendingKey = key; pendingCount = 1; return }
        pendingCount++
        if (pendingCount < 2 || key == stableKey) return

        val prev = stableBoard
        if (prev != null) {
            // Prefer who actually moved (pieces that arrived); fall back to "each change flips the turn".
            val mover = Chess.inferMover(prev, board)
            sideWhite = if (mover != null) !mover else !sideWhite
        }
        stableKey = key
        stableBoard = board.copyOf()
        refreshButtons()
        clearArrow()

        if (sideWhite != whiteAtBottom) { status("Turno del rival."); return }

        val err = engine.start()
        if (err != null) { status(err); return }
        status("Calculando…")
        val fen = Chess.toFen(board, sideWhite)
        val move = engine.bestMove(fen, MOVETIME_MS)?.let { Chess.parseMove(it) }
        if (move == null) { status("El motor no devolvió jugada para: $fen"); return }
        arrowShown = true
        val showRect = r
        val bottom = whiteAtBottom
        main.post { arrow?.show(showRect, move, bottom) }
        status("Mejor jugada: ${squareName(move.from)}${squareName(move.to)}")
    }

    private fun squareName(i: Int): String = "${'a' + i % 8}${'1' + i / 8}"

    /** Grabs the whole screen (arrow and panel hidden) and looks for the checkerboard. */
    private fun detectBoard() {
        val rd = reader ?: return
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
        if (bmp == null) { status("No pude capturar la pantalla. Prueba otra vez."); return }

        val h = bmp.height
        val stride = bmp.width
        val full = IntArray(stride * h)
        bmp.getPixels(full, 0, stride, 0, 0, stride, h)
        val found = BoardFinder.find(full, stride, minOf(screenW, stride), h)
        if (found == null) {
            status("No encontré el tablero. Usa Tablero y márcalo a mano.")
            return
        }
        rect = found
        saveRect(found)
        resetTracking()
        clearArrow()
        main.post { arrow?.showOutline(found) }
        status("Tablero: x=${found.left} y=${found.top} lado=${found.side} (marco verde). " + nextStepHint())
    }

    /** Captures the board region. Hides the arrow first because the capture would otherwise include it. */
    private fun capturePixels(r: BoardRect): IntArray? {
        val rd = reader ?: return null
        // The panel is only hidden when it actually covers the board; otherwise it stays visible (no flicker).
        val hidePanel = panelOverlaps(r)
        val hide = arrowShown || hidePanel
        if (hide) {
            while (true) { val stale = rd.acquireLatestImage() ?: break; stale.close() }
            main.post {
                arrow?.visibility = View.INVISIBLE
                if (hidePanel) panel?.visibility = View.INVISIBLE
            }
            SystemClock.sleep(HIDE_WAIT_MS)
        }
        var grabbed: Bitmap? = null
        try {
            grabbed = grabFrame(rd, requireFresh = hide)
        } finally {
            if (hide) main.post {
                arrow?.visibility = View.VISIBLE
                panel?.visibility = View.VISIBLE
            }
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
        if (::engine.isInitialized) engine.close()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "data"
        private const val TAG = "ChessHint"
        private const val CHANNEL = "chesshint"
        private const val NOTIF_ID = 1
        private const val TICK_MS = 450L
        private const val MOVETIME_MS = 900
        private const val HIDE_WAIT_MS = 150L
        private const val FRESH_FRAME_TIMEOUT_MS = 450L
    }
}
