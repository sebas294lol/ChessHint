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
        val r = rect ?: return
        val m = move ?: return
        getLocationOnScreen(loc)
        val ox = loc[0].toFloat()
        val oy = loc[1].toFloat()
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

/** Small draggable control panel. Must be placed OFF the board: it is part of what the screen capture sees. */
class PanelView(
    context: Context,
    private val params: WindowManager.LayoutParams,
    private val wm: WindowManager,
    callbacks: Callbacks
) : LinearLayout(context) {

    interface Callbacks {
        fun onCalibrate()
        fun onLearn()
        fun onToggleBottom()
        fun onToggleTurn()
        fun onTogglePause()
        fun onQuit()
    }

    private val status = TextView(context).apply { setTextColor(Color.WHITE); textSize = 11f; maxWidth = 900 }
    val bottomButton = smallButton(context, "Abajo: Blancas") { callbacks.onToggleBottom() }
    val turnButton = smallButton(context, "Turno: Blancas") { callbacks.onToggleTurn() }
    val pauseButton = smallButton(context, "Pausa") { callbacks.onTogglePause() }

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.argb(190, 20, 20, 20))
        setPadding(8, 8, 8, 8)
        val handle = TextView(context).apply {
            text = "≡ ChessHint (arrastra aquí)"; setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER
            setBackgroundColor(Color.argb(255, 60, 60, 60))
            setPadding(0, 28, 0, 28)
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (e.rawX - downX).toInt()
                    params.y = startY + (e.rawY - downY).toInt()
                    wm.updateViewLayout(this, params)
                }
            }
            true
        }
        addView(handle)
        // Compact horizontal strip so the panel can live above the board without covering it.
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        row.addView(smallButton(context, "Tablero") { callbacks.onCalibrate() })
        row.addView(smallButton(context, "Aprender") { callbacks.onLearn() })
        row.addView(bottomButton)
        row.addView(turnButton)
        row.addView(pauseButton)
        row.addView(smallButton(context, "Salir") { callbacks.onQuit() })
        addView(row)
        addView(status)
    }

    fun setStatus(text: String) { status.text = text }

    private fun smallButton(context: Context, label: String, onClick: () -> Unit) = Button(context).apply {
        text = label; textSize = 11f; setAllCaps(false); minHeight = 0; minimumHeight = 0
        setPadding(12, 4, 12, 4)
        setOnClickListener { onClick() }
    }
}
