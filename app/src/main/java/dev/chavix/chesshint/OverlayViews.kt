package dev.chavix.chesshint

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Full-screen, untouchable layer that draws the best-move arrow. */
class ArrowView(context: Context) : View(context) {
    private var rect: BoardRect? = null
    private var move: Move? = null
    private var whiteAtBottom = true
    private val loc = IntArray(2)

    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 255, 255, 255); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = (Brand.PINK and 0x00FFFFFF) or (0xDD shl 24); style = Paint.Style.FILL
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = (Brand.PINK and 0x00FFFFFF) or (0xDD shl 24); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = (Brand.CYAN and 0x00FFFFFF) or (0xEE shl 24); style = Paint.Style.STROKE
    }

    val hasArrow: Boolean get() = move != null

    @Volatile private var outline: BoardRect? = null
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GREEN; style = Paint.Style.STROKE; strokeWidth = 6f
    }

    /** True while the green frame is visible; the service hides this view during captures in that case. */
    val hasOutline: Boolean get() = outline != null

    /** Draws a green frame just outside the detected board for a couple of seconds so the user can check it. */
    private val clearOutline = Runnable { outline = null; invalidate() }

    fun showOutline(r: BoardRect) {
        outline = r
        invalidate()
        removeCallbacks(clearOutline)
        postDelayed(clearOutline, 3000)
    }

    fun show(r: BoardRect, m: Move, whiteBottom: Boolean, brilliant: Boolean = false) {
        rect = r; move = m; whiteAtBottom = whiteBottom
        val main = (if (brilliant) Brand.GOLD else Brand.PINK) and 0x00FFFFFF or (0xDD shl 24)
        fill.color = main
        line.color = main
        invalidate()
    }

    fun clear() {
        move = null
        invalidate()
    }

    private fun center(r: BoardRect, index: Int): Pair<Float, Float> {
        val (col, row) = Chess.indexToCell(index, whiteAtBottom)
        val cell = r.side / 8f
        return (r.left + (col + 0.5f) * cell) to (r.top + (row + 0.5f) * cell)
    }

    override fun onDraw(canvas: Canvas) {
        getLocationOnScreen(loc)
        val ox = loc[0].toFloat()
        val oy = loc[1].toFloat()
        outline?.let { o ->
            val g = 8f // outside the board so the frame never covers a board pixel
            canvas.drawRect(
                o.left - ox - g, o.top - oy - g, (o.left + o.side) - ox + g, (o.top + o.side) - oy + g, outlinePaint
            )
        }
        val r = rect ?: return
        val m = move ?: return
        val cell = r.side / 8f
        val (sx, sy) = center(r, m.from)
        val (ex, ey) = center(r, m.to)
        val x1 = sx - ox; val y1 = sy - oy
        val x2 = ex - ox; val y2 = ey - oy

        val width = cell * 0.18f
        line.strokeWidth = width
        ring.strokeWidth = width * 0.5f
        halo.strokeWidth = width + 6f
        canvas.drawCircle(x1, y1, cell * 0.38f, ring)

        val len = hypot(x2 - x1, y2 - y1)
        if (len < 1f) return
        val ang = atan2(y2 - y1, x2 - x1)
        val head = cell * 0.42f
        val bx = x2 - cos(ang) * head * 0.8f
        val by = y2 - sin(ang) * head * 0.8f

        val p = Path()
        p.moveTo(x2, y2)
        p.lineTo(x2 - cos(ang - 0.45f) * head, y2 - sin(ang - 0.45f) * head)
        p.lineTo(x2 - cos(ang + 0.45f) * head, y2 - sin(ang + 0.45f) * head)
        p.close()

        canvas.drawLine(x1, y1, bx, by, halo)
        canvas.drawPath(p, halo)
        canvas.drawLine(x1, y1, bx, by, line)
        canvas.drawPath(p, fill)
    }
}

/** Full-screen touchable layer used once to drag a rectangle over the board. */
class CalibrationView(context: Context, private val onDone: (BoardRect?) -> Unit) : View(context) {
    private var sx = 0f; private var sy = 0f; private var ex = 0f; private var ey = 0f
    private var dragging = false
    private val loc = IntArray(2)
    private val box = Paint().apply { color = Color.GREEN; style = Paint.Style.STROKE; strokeWidth = 4f }
    private val shade = Paint().apply { color = Color.argb(90, 0, 0, 0) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 34f }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ex = sx; ey = sy; dragging = true }
            MotionEvent.ACTION_MOVE -> { ex = e.rawX; ey = e.rawY }
            MotionEvent.ACTION_UP -> {
                ex = e.rawX; ey = e.rawY; dragging = false
                val side = max(abs(ex - sx), abs(ey - sy)).toInt()
                val left = min(sx, ex).toInt()
                val top = min(sy, ey).toInt()
                onDone(if (side >= 64) BoardRect(left, top, side) else null)
            }
            MotionEvent.ACTION_CANCEL -> onDone(null)
        }
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        getLocationOnScreen(loc)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shade)
        canvas.drawText("Arrastra de la esquina sup. izquierda a la inf. derecha", 24f, 220f, text)
        if (dragging || (ex != sx || ey != sy)) {
            val side = max(abs(ex - sx), abs(ey - sy))
            val l = min(sx, ex) - loc[0]
            val t = min(sy, ey) - loc[1]
            canvas.drawRect(RectF(l, t, l + side, t + side), box)
        }
    }
}

/**
 * Styled, draggable control panel. Header: drag it (vertical only) or tap the title to collapse; the two small tabs
 * switch between the "Juego" page (board buttons) and the "Ajustes" page, where exactly one of the four sections
 * (Normal, ELO, Estrategia, Jugadores) is active at a time. It is part of what the screen capture sees: when it
 * overlaps the board the service hides it during each capture.
 */
class PanelView(
    context: Context,
    private val params: WindowManager.LayoutParams,
    private val wm: WindowManager,
    private val screenH: Int,
    private val topInset: Int,
    private val bottomInset: Int,
    private val callbacks: Callbacks
) : LinearLayout(context) {

    interface Callbacks {
        fun onAutoDetect()
        fun onCalibrate()
        fun onLearn()
        fun onToggleBottom()
        fun onToggleTurn()
        fun onTogglePause()
        fun onSnapshot()
        fun onQuit()
        fun onConfigChanged(config: Config)
        /** The panel changed size (page switched, folded, status text grew): the owner may need to re-place it. */
        fun onPanelResized()
    }

    private var config = Config()
    private var playerWhite = true
    private var page = PAGE_GAME
    /** True while the body is folded by [fitAround] (not by the user), so it can be unfolded again later. */
    private var autoFolded = false

    private val statusView = TextView(context)
    private val body = LinearLayout(context)
    private val gamePage = LinearLayout(context)
    private val settingsPage = LinearLayout(context)
    private val modeRow = Ui.row(context)
    private val optionsBox = LinearLayout(context)
    private val analysisHolder = LinearLayout(context)
    private val tabGame: TextView
    private val tabSettings: TextView

    private val bottomButton: TextView
    private val turnButton: TextView
    private val pauseButton: TextView

    init {
        val ctx = context
        orientation = VERTICAL
        val pad = Ui.dp(ctx, 8f)
        setPadding(pad, pad, pad, pad)
        background = Ui.shape(Brand.PANEL, Ui.dp(ctx, 20f).toFloat(), Brand.CYAN and 0x00FFFFFF or (0x99 shl 24), Ui.dp(ctx, 2f))

        // ---- header: title (drag / collapse) + page tabs
        val header = Ui.row(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(ctx).apply {
            text = "\u265E ${Brand.NAME} \u00B7 ${Brand.AUTHOR}"
            setTextColor(Brand.TEXT)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            minHeight = Ui.dp(ctx, 46f)
            setPadding(Ui.dp(ctx, 8f), 0, Ui.dp(ctx, 4f), 0)
        }
        var downY = 0f
        var startY = 0
        var moved = false
        title.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = e.rawY; startY = params.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - downY
                    if (abs(dy) > 12f) moved = true
                    if (moved) {
                        params.y = (startY + dy.toInt()).coerceIn(topInset, max(topInset, screenH - bottomInset - height))
                        wm.updateViewLayout(this, params)
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) toggleCollapsed()
            }
            true
        }
        header.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        tabGame = Ui.pill(ctx, "\uD83C\uDFAE", true, 18f, 42f) { selectPage(PAGE_GAME) }
        tabSettings = Ui.pill(ctx, "\u2699\uFE0F", false, 18f, 42f) { selectPage(PAGE_SETTINGS) }
        val tabLp = { LayoutParams(Ui.dp(ctx, 52f), LayoutParams.WRAP_CONTENT).apply { setMargins(Ui.dp(ctx, 3f), 0, Ui.dp(ctx, 3f), 0) } }
        header.addView(tabGame, tabLp())
        header.addView(tabSettings, tabLp())
        addView(header)

        // ---- game page
        bottomButton = Ui.pill(ctx, "", false) { callbacks.onToggleBottom() }
        turnButton = Ui.pill(ctx, "", false) { callbacks.onToggleTurn() }
        pauseButton = Ui.pill(ctx, "", false) { callbacks.onTogglePause() }
        gamePage.orientation = VERTICAL
        val g1 = Ui.row(ctx)
        g1.addView(Ui.pill(ctx, "\uD83D\uDD0E Auto") { callbacks.onAutoDetect() }, Ui.cell(ctx))
        g1.addView(Ui.pill(ctx, "\uD83E\uDDE0 Aprender") { callbacks.onLearn() }, Ui.cell(ctx))
        g1.addView(Ui.pill(ctx, "\uD83D\uDCD0 Tablero") { callbacks.onCalibrate() }, Ui.cell(ctx))
        val g2 = Ui.row(ctx)
        g2.addView(bottomButton, Ui.cell(ctx))
        g2.addView(turnButton, Ui.cell(ctx))
        g2.addView(pauseButton, Ui.cell(ctx))
        val g3 = Ui.row(ctx)
        g3.addView(Ui.pill(ctx, "\uD83D\uDCF8 Foto (diagn\u00F3stico)") { callbacks.onSnapshot() }, Ui.cell(ctx, 2f))
        g3.addView(Ui.pill(ctx, "\uD83D\uDEAA Salir", danger = true) { callbacks.onQuit() }, Ui.cell(ctx, 1f))
        gamePage.addView(g1); gamePage.addView(g2); gamePage.addView(g3)

        // ---- settings page
        settingsPage.orientation = VERTICAL
        optionsBox.orientation = VERTICAL
        analysisHolder.orientation = VERTICAL
        settingsPage.addView(modeRow)
        settingsPage.addView(optionsBox)
        settingsPage.addView(analysisHolder)

        // ---- status
        statusView.apply {
            setTextColor(Brand.TEXT)
            textSize = 13f
            maxLines = 6
            minLines = 3 // a steady height: the panel must not jump around whenever the text changes length
            setPadding(Ui.dp(ctx, 10f), Ui.dp(ctx, 8f), Ui.dp(ctx, 10f), Ui.dp(ctx, 8f))
            background = Ui.shape(Brand.CARD, Ui.dp(ctx, 12f).toFloat())
            text = "Arrancando\u2026"
        }
        val statusLp = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            setMargins(Ui.dp(ctx, 3f), Ui.dp(ctx, 4f), Ui.dp(ctx, 3f), 0)
        }

        body.orientation = VERTICAL
        body.addView(gamePage)
        body.addView(settingsPage)
        body.addView(statusView, statusLp)
        addView(body)

        renderSettings()
        selectPage(PAGE_GAME)
        refreshLabels(true, true, false)
    }

    // ------------------------------------------------------------------ public API (main thread)

    fun setStatus(text: String) { statusView.text = text }

    /** Text of the three state buttons; also tells the panel which color the player has (for the gambit list). */
    fun setState(whiteAtBottom: Boolean, sideWhite: Boolean, paused: Boolean) {
        refreshLabels(whiteAtBottom, sideWhite, paused)
        if (playerWhite != whiteAtBottom) {
            playerWhite = whiteAtBottom
            renderSettings()
        }
    }

    fun setConfig(c: Config, whiteAtBottom: Boolean) {
        config = c
        playerWhite = whiteAtBottom
        renderSettings()
    }

    /** Puts the panel at the bottom of the screen, above the system navigation area. */
    fun placeAtBottom() {
        measure(
            MeasureSpec.makeMeasureSpec(params.width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(screenH, MeasureSpec.AT_MOST)
        )
        params.y = max(topInset, screenH - bottomInset - measuredHeight - Ui.dp(context, 8f))
    }

    /**
     * Moves the panel next to the board, never over it. With [allowCollapse] a panel that fits on neither side is
     * folded to its header (the "small" form). Returns false when even that leaves it over the board.
     */
    fun fitAround(r: BoardRect, allowCollapse: Boolean): Boolean {
        val gap = Ui.dp(context, 6f)
        val maxY = screenH - bottomInset
        var h = measuredPanelHeight()
        var y = PanelPlacement.place(h, params.y, r.top, r.top + r.side, topInset, maxY, gap)
        if (y == null && allowCollapse && body.visibility == VISIBLE) {
            body.visibility = GONE
            autoFolded = true
            h = measuredPanelHeight()
            y = PanelPlacement.place(h, params.y, r.top, r.top + r.side, topInset, maxY, gap)
        }
        if (y == null) return false
        applyY(y)
        return true
    }

    /** After a capture: unfolds the body again if it was folded automatically and there is room for it. */
    fun restoreIfFits(r: BoardRect) {
        if (!autoFolded || body.visibility == VISIBLE) return
        body.visibility = VISIBLE
        val gap = Ui.dp(context, 6f)
        val y = PanelPlacement.place(measuredPanelHeight(), params.y, r.top, r.top + r.side, topInset, screenH - bottomInset, gap)
        if (y == null) {
            body.visibility = GONE
        } else {
            autoFolded = false
            applyY(y)
        }
    }

    private fun measuredPanelHeight(): Int {
        measure(
            MeasureSpec.makeMeasureSpec(params.width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(screenH, MeasureSpec.AT_MOST)
        )
        return measuredHeight
    }

    private fun applyY(y: Int) {
        if (y == params.y) return
        params.y = y
        if (isAttachedToWindow) try { wm.updateViewLayout(this, params) } catch (_: Exception) {}
    }

    // ------------------------------------------------------------------ internals

    private fun refreshLabels(whiteAtBottom: Boolean, sideWhite: Boolean, paused: Boolean) {
        bottomButton.text = if (whiteAtBottom) "\u2B07\uFE0F Abajo: Blancas" else "\u2B07\uFE0F Abajo: Negras"
        turnButton.text = if (sideWhite) "\uD83D\uDD01 Turno: Blancas" else "\uD83D\uDD01 Turno: Negras"
        pauseButton.text = if (paused) "\u25B6\uFE0F Seguir" else "\u23F8 Pausa"
        Ui.restyle(pauseButton, paused)
    }

    private fun toggleCollapsed() {
        autoFolded = false
        body.visibility = if (body.visibility == VISIBLE) GONE else VISIBLE
    }

    private fun selectPage(p: Int) {
        page = p
        autoFolded = false
        body.visibility = VISIBLE
        gamePage.visibility = if (p == PAGE_GAME) VISIBLE else GONE
        settingsPage.visibility = if (p == PAGE_SETTINGS) VISIBLE else GONE
        Ui.restyle(tabGame, p == PAGE_GAME)
        Ui.restyle(tabSettings, p == PAGE_SETTINGS)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { keepOnScreen() }
        if (oldh != 0 && oldh != h) post { callbacks.onPanelResized() }
    }

    /** A taller page must not push the panel's bottom off the screen. */
    private fun keepOnScreen() {
        if (!isAttachedToWindow || height == 0) return
        val maxY = screenH - bottomInset - height
        val y = params.y.coerceIn(topInset, max(topInset, maxY))
        if (y != params.y) {
            params.y = y
            try { wm.updateViewLayout(this, params) } catch (_: Exception) {}
        }
    }

    /** Applies [block] to the settings, redraws the page and tells the service. Only one mode can be active. */
    private fun choose(block: (Config) -> Config) {
        config = block(config)
        renderSettings()
        callbacks.onConfigChanged(config)
    }

    private fun renderSettings() {
        val ctx = context
        modeRow.removeAllViews()
        for ((mode, label) in MODES) {
            modeRow.addView(Ui.pill(ctx, label, config.mode == mode, 11f, 54f) { choose { it.copy(mode = mode) } }, Ui.cell(ctx))
        }
        optionsBox.removeAllViews()
        when (config.mode) {
            Mode.NORMAL -> buildNormal()
            Mode.ELO -> buildElo()
            Mode.STRATEGY -> buildStrategy()
            Mode.PLAYER -> buildPlayers()
            Mode.BRILLIANT -> buildBrilliant()
        }
        analysisHolder.removeAllViews()
        val seconds = "${config.analysisMs / 1000}.${(config.analysisMs % 1000) / 100}"
        analysisHolder.addView(
            Ui.pill(ctx, "\u23F1 An\u00E1lisis: $seconds s  \u25B8 (m\u00E1s tiempo = jugada m\u00E1s precisa)", false, 12f, 40f) {
                val list = Analysis.presetsMs
                val next = list[(list.indexOf(config.analysisMs) + 1) % list.size]
                choose { it.copy(analysisMs = next) }
            },
            Ui.cell(ctx)
        )
    }

    private fun buildNormal() {
        optionsBox.addView(Ui.caption(context, "\uD83C\uDFAF Mejor jugada del motor (Stockfish), sin l\u00EDmite de fuerza."))
    }

    private fun buildElo() {
        val ctx = context
        optionsBox.addView(Ui.caption(ctx, "\uD83D\uDCCA El consejo juega como un jugador de este ELO (escala de Stockfish, m\u00EDn. ${Elo.MIN}; no es la de Chess.com)."))
        val presets = Ui.row(ctx)
        for (e in Elo.presets) {
            presets.addView(Ui.pill(ctx, "$e", config.elo == e, 12f, 42f) { choose { it.copy(elo = e) } }, Ui.cell(ctx))
        }
        optionsBox.addView(presets)
        val step = Ui.row(ctx)
        step.addView(Ui.pill(ctx, "\u221250", false, 16f, 44f) { choose { it.copy(elo = (it.elo - 50).coerceIn(Elo.MIN, Elo.MAX)) } }, Ui.cell(ctx, 1f))
        val value = TextView(ctx).apply {
            text = "\uD83D\uDCCA ELO ${config.elo}"
            setTextColor(Brand.GOLD)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        step.addView(value, Ui.cell(ctx, 2f))
        step.addView(Ui.pill(ctx, "+50", false, 16f, 44f) { choose { it.copy(elo = (it.elo + 50).coerceIn(Elo.MIN, Elo.MAX)) } }, Ui.cell(ctx, 1f))
        optionsBox.addView(step)
    }

    private fun buildStrategy() {
        val ctx = context
        val items = Strategies.all.mapIndexed { i, s ->
            Ui.pill(ctx, "${s.emoji}\n${s.name}", config.strategyIndex == i, 12f, 52f) { choose { it.copy(strategyIndex = i) } }
        }
        addGrid(items, 3)
        val s = config.strategy
        optionsBox.addView(Ui.caption(ctx, "${s.emoji} ${s.name}: ${s.tagline}."))
        if (s.kind == StrategyKind.GAMBIT) {
            val lines = OpeningBook.linesFor(playerWhite)
            val current = lines.firstOrNull { it.id == config.gambitId }
            val label = "\uD83D\uDCD6 Gambito: ${current?.name ?: "autom\u00E1tico"}  \u25B8"
            optionsBox.addView(Ui.pill(ctx, label, false, 12f, 42f) {
                val ids: List<String?> = listOf<String?>(null) + lines.map { it.id }
                val next = ids[(ids.indexOf(current?.id) + 1) % ids.size]
                choose { it.copy(gambitId = next) }
            }, Ui.cell(ctx))
            optionsBox.addView(Ui.caption(ctx, "Lista seg\u00FAn tu color (${if (playerWhite) "blancas" else "negras"}). Si el rival se sale del libro, sigue con sacrificios razonables."))
        }
        if (s.kind == StrategyKind.STALEMATE) {
            optionsBox.addView(Ui.caption(ctx, "Solo detecta ahogados inmediatos (a una jugada); no los fuerza desde lejos."))
        }
    }

    private fun buildBrilliant() {
        optionsBox.addView(Ui.caption(context,
            "\uD83D\uDC8E Caza sacrificios buenos: si hay una jugada brillante la flecha sale dorada; si no, te da la mejor jugada normal. " +
                "Aproximaci\u00F3n propia, no es la clasificaci\u00F3n de Chess.com."))
    }

    private fun buildPlayers() {
        val ctx = context
        val items = Personas.all.mapIndexed { i, p ->
            Ui.pill(ctx, "${p.emoji}\n${p.name}", config.personaIndex == i, 11f, 52f) { choose { it.copy(personaIndex = i) } }
        }
        addGrid(items, 4)
        val p = config.persona
        optionsBox.addView(Ui.caption(ctx, "${p.emoji} ${p.name}: ${p.tagline}.\nEstilo aproximado (reglas hechas a mano sobre Stockfish); no es una copia de su juego real."))
    }

    private fun addGrid(items: List<TextView>, perRow: Int) {
        val ctx = context
        var i = 0
        while (i < items.size) {
            val row = Ui.row(ctx)
            for (k in 0 until perRow) {
                val v: View = if (i + k < items.size) items[i + k] else Ui.spacer(ctx)
                row.addView(v, Ui.cell(ctx))
            }
            optionsBox.addView(row)
            i += perRow
        }
    }

    companion object {
        private const val PAGE_GAME = 0
        private const val PAGE_SETTINGS = 1
        private val MODES = listOf(
            Mode.NORMAL to "\uD83C\uDFAF\nNormal",
            Mode.ELO to "\uD83D\uDCCA\nELO",
            Mode.STRATEGY to "\uD83C\uDFAD\nEstrategia",
            Mode.PLAYER to "\uD83D\uDC64\nJugadores",
            Mode.BRILLIANT to "\uD83D\uDC8E\nBrillante"
        )
    }
}
