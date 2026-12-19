package dev.chavix.chesshint

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Square board region in real-screen pixels (same coordinate space as the captured frame). */
data class BoardRect(val left: Int, val top: Int, val side: Int)

/** Full-screen, untouchable layer that draws the best-move arrow. */
class ArrowView(context: Context) : View(context) {
    private var rect: BoardRect? = null
    private var move: Move? = null
    private var whiteAtBottom = true
    private val loc = IntArray(2)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 140, 0); style = Paint.Style.FILL
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 140, 0); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 255, 140, 0); style = Paint.Style.STROKE
    }

    val hasArrow: Boolean get() = move != null

    private var outline: BoardRect? = null
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GREEN; style = Paint.Style.STROKE; strokeWidth = 6f
    }

    /** Draws a green frame around the detected board for a couple of seconds so the user can check it. */
    fun showOutline(r: BoardRect) {
        outline = r
        invalidate()
        postDelayed({ outline = null; invalidate() }, 3000)
    }

    fun show(r: BoardRect, m: Move, whiteBottom: Boolean) {
        rect = r; move = m; whiteAtBottom = whiteBottom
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
            canvas.drawRect(
                o.left - ox, o.top - oy, (o.left + o.side) - ox, (o.top + o.side) - oy, outlinePaint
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
        canvas.drawCircle(x1, y1, cell * 0.38f, ring)

        val len = hypot(x2 - x1, y2 - y1)
        if (len < 1f) return
        val ang = atan2(y2 - y1, x2 - x1)
        val head = cell * 0.42f
        val bx = x2 - cos(ang) * head * 0.8f
        val by = y2 - sin(ang) * head * 0.8f
        canvas.drawLine(x1, y1, bx, by, line)

        val p = Path()
        p.moveTo(x2, y2)
        p.lineTo(x2 - cos(ang - 0.45f) * head, y2 - sin(ang - 0.45f) * head)
        p.lineTo(x2 - cos(ang + 0.45f) * head, y2 - sin(ang + 0.45f) * head)
        p.close()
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
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 44f }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ex = sx; ey = sy; dragging = true }
            MotionEvent.ACTION_MOVE -> { ex = e.rawX; ey = e.rawY }
            MotionEvent.ACTION_UP -> {
                ex = e.rawX; ey = e.rawY; dragging = false
                val side = max(kotlin.math.abs(ex - sx), kotlin.math.abs(ey - sy)).toInt()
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
        canvas.drawText("Arrastra del vértice sup. izquierdo al inf. derecho del tablero", 24f, 120f, text)
        if (dragging || (ex != sx || ey != sy)) {
            val side = max(kotlin.math.abs(ex - sx), kotlin.math.abs(ey - sy))
            val l = min(sx, ex) - loc[0]
            val t = min(sy, ey) - loc[1]
            canvas.drawRect(RectF(l, t, l + side, t + side), box)
        }
    }
}

/**
 * Draggable control panel with large buttons. Drag the grey handle (vertical only); tap it to collapse/expand.
 * It is part of what the screen capture sees: if it overlaps the board, the service hides it during each capture.
 */
class PanelView(
    context: Context,
    private val params: WindowManager.LayoutParams,
    private val wm: WindowManager,
    callbacks: Callbacks
) : LinearLayout(context) {

    interface Callbacks {
        fun onAutoDetect()
        fun onCalibrate()
        fun onLearn()
        fun onToggleBottom()
        fun onToggleTurn()
        fun onTogglePause()
        fun onQuit()
    }

    private val status = TextView(context).apply {
        setTextColor(Color.WHITE); textSize = 14f; setPadding(12, 8, 12, 8)
    }
    val bottomButton = bigButton(context, "Abajo: Blancas") { callbacks.onToggleBottom() }
    val turnButton = bigButton(context, "Turno: Blancas") { callbacks.onToggleTurn() }
    val pauseButton = bigButton(context, "Pausa") { callbacks.onTogglePause() }
    private val body = LinearLayout(context).apply { orientation = VERTICAL }

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.argb(210, 20, 20, 20))
        setPadding(8, 8, 8, 8)

        val handle = TextView(context).apply {
            text = "≡ ChessHint · arrastra · toca para plegar"
            setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER
            setBackgroundColor(Color.argb(255, 60, 60, 60))
            setPadding(0, 32, 0, 32)
        }
        var downY = 0f
        var startY = 0
        var moved = false
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = e.rawY; startY = params.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - downY
                    if (kotlin.math.abs(dy) > 12f) moved = true
                    if (moved) {
                        params.y = max(0, startY + dy.toInt())
                        wm.updateViewLayout(this, params)
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) toggleCollapsed()
            }
            true
        }
        addView(handle)

        val row1 = row()
        row1.addView(bigButton(context, "Auto") { callbacks.onAutoDetect() }, cell())
        row1.addView(bigButton(context, "Tablero") { callbacks.onCalibrate() }, cell())
        row1.addView(bigButton(context, "Aprender") { callbacks.onLearn() }, cell())
        val row2 = row()
        row2.addView(bottomButton, cell())
        row2.addView(turnButton, cell())
        row2.addView(pauseButton, cell())

        val row3 = row()
        row3.addView(bigButton(context, "Salir") { callbacks.onQuit() }, cell())

        body.addView(row1)
        body.addView(row2)
        body.addView(row3)
        body.addView(status)
        addView(body)
    }

    fun setStatus(text: String) { status.text = text }

    private fun toggleCollapsed() {
        body.visibility = if (body.visibility == VISIBLE) GONE else VISIBLE
    }

    private fun row() = LinearLayout(context).apply { orientation = HORIZONTAL }

    private fun cell() = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
        setMargins(4, 6, 4, 6)
    }

    private fun bigButton(context: Context, label: String, onClick: () -> Unit) = Button(context).apply {
        text = label; textSize = 16f; setAllCaps(false)
        minHeight = 0; minimumHeight = 0; minWidth = 0; minimumWidth = 0
        setPadding(8, 28, 8, 28)
        setOnClickListener { onClick() }
    }
}
