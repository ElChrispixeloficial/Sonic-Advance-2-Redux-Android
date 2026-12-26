package com.chrispixel.sa2redux

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import kotlin.math.hypot

class ControlLayoutEditorView(
    context: Context,
    attrs: android.util.AttributeSet? = null
) : View(context, attrs) {

    private data class Grab(val controlId: String?, val offsetX: Float, val offsetY: Float)

    private val loader = PixelAssetLoader()
    private val paint = Paint().apply {
        isFilterBitmap = false
        isAntiAlias = false
        isDither = false
    }
    private val gridPaint = Paint().apply {
        color = Color.parseColor("#332A3F66")
        strokeWidth = 1f
    }
    private val borderPaint = Paint().apply {
        color = Color.parseColor("#FFFFC928")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val labelPaint = Paint().apply {
        color = Color.parseColor("#FFFFC928")
        textSize = 14f
        isFakeBoldText = true
    }
    private val pointers = HashMap<Int, Grab>()
    private val density: Float get() = resources.displayMetrics.density
    private var pinchId: String? = null
    private var pinchStartDistance = 1f
    private var pinchStartSize = 72f
    private var selectionListener: (String?) -> Unit = {}

    var controlLayout: ControlLayout = ControlLayout.defaults(
        resources.displayMetrics.widthPixels,
        resources.displayMetrics.heightPixels,
        resources.displayMetrics.density
    )
        private set

    var selectedId: String? = null
        private set

    fun setSelectionListener(listener: (String?) -> Unit) {
        selectionListener = listener
    }

    fun setControlLayout(layout: ControlLayout) {
        controlLayout = clampAll(layout)
        invalidate()
    }

    fun reset() {
        controlLayout = ControlLayout.defaults(width, height, density)
        selectedId = null
        selectionListener(null)
        invalidate()
    }

    fun stepSize(deltaDp: Float) {
        val id = selectedId ?: return
        val p = controlLayout[id] ?: return
        setPlacement(id, p.copy(sizeDp = p.sizeDp + deltaDp))
        selectionListener(id)
    }

    private fun clampAll(layout: ControlLayout): ControlLayout {
        var result = layout
        for (id in ControlLayout.ID_ORDER) {
            val p = result[id] ?: continue
            result = result.with(id, ControlLayout.clamp(p, width, height, density))
        }
        return result
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        labelPaint.textSize = 14f * density
        borderPaint.strokeWidth = 3f * density
        controlLayout = clampAll(controlLayout)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return
        canvas.drawColor(resources.getColor(R.color.sa2_dark, null))
        for (i in 1 until 10) {
            val x = w * i / 10f
            val y = h * i / 10f
            canvas.drawLine(x, 0f, x, h.toFloat(), gridPaint)
            canvas.drawLine(0f, y, w.toFloat(), y, gridPaint)
        }
        for (id in ControlLayout.ID_ORDER) {
            val p = controlLayout[id] ?: continue
            drawControl(canvas, id, rectFor(p))
        }
        val id = selectedId
        if (id != null) {
            val p = controlLayout[id] ?: return
            val rect = rectFor(p)
            canvas.drawRect(rect, borderPaint)
            val text = "$id  ${(p.cx * 100).toInt()}% , ${(p.cy * 100).toInt()}%  ${p.sizeDp.toInt()}dp"
            val y = if (rect.top < 28f * density) rect.bottom + 18f * density else rect.top - 8f * density
            canvas.drawText(text, rect.left, y, labelPaint)
        }
    }

    private fun rectFor(p: ControlPlacement): RectF {
        val side = p.sizeDp * density
        val cx = p.cx * width
        val cy = p.cy * height
        return RectF(cx - side / 2f, cy - side / 2f, cx + side / 2f, cy + side / 2f)
    }

    private fun drawControl(canvas: Canvas, id: String, rect: RectF) {
        val path = controlPaths(id)[ControlState.NORMAL] ?: return
        val bmp = loader.load(context, path) ?: return
        if (id == ControlLayout.DPAD) {
            val box = loader.contentBox(bmp)
            val bw = box[2] - box[0] + 1
            val bh = box[3] - box[1] + 1
            val scale = minOf(rect.width() / bw, rect.height() / bh)
            val left = rect.left - box[0] * scale
            val top = rect.top - box[1] * scale
            canvas.drawBitmap(bmp, null, RectF(left, top, left + bmp.width * scale, top + bmp.height * scale), paint)
        } else {
            drawFitted(canvas, bmp, rect)
        }
    }

    private fun drawFitted(canvas: Canvas, bmp: Bitmap, rect: RectF) {
        val scale = minOf(rect.width() / bmp.width, rect.height() / bmp.height)
        val w = bmp.width * scale
        val h = bmp.height * scale
        val cx = rect.centerX()
        val cy = rect.centerY()
        canvas.drawBitmap(bmp, null, RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f), paint)
    }

    private fun hitTest(x: Float, y: Float): String? {
        val pad = 8f * density
        for (id in ControlLayout.ID_ORDER.asReversed()) {
            val p = controlLayout[id] ?: continue
            val rect = rectFor(p)
            if (x >= rect.left - pad && y >= rect.top - pad && x <= rect.right + pad && y <= rect.bottom + pad) {
                return id
            }
        }
        return null
    }

    private fun setPlacement(id: String, placement: ControlPlacement) {
        controlLayout = controlLayout.with(
            id,
            ControlLayout.clamp(placement, width, height, density)
        )
        invalidate()
    }

    private fun maybeStartPinch(e: MotionEvent) {
        if (pinchId != null || pointers.size < 2) return
        for ((idA, a) in pointers) {
            if (a.controlId == null) continue
            for ((idB, b) in pointers) {
                if (idA >= idB || b.controlId != a.controlId) continue
                val ia = e.findPointerIndex(idA)
                val ib = e.findPointerIndex(idB)
                if (ia < 0 || ib < 0) continue
                pinchId = a.controlId
                pinchStartDistance = hypot(e.getX(ia) - e.getX(ib), e.getY(ia) - e.getY(ib)).coerceAtLeast(1f)
                pinchStartSize = controlLayout[a.controlId]?.sizeDp ?: 72f
                return
            }
        }
    }

    private fun updatePinch(e: MotionEvent): Boolean {
        val target = pinchId ?: return false
        val active = pointers.filter { it.value.controlId == target }.keys.toList()
        if (active.size < 2) return false
        val ia = e.findPointerIndex(active[0])
        val ib = e.findPointerIndex(active[1])
        if (ia < 0 || ib < 0) return false
        val dist = hypot(e.getX(ia) - e.getX(ib), e.getY(ia) - e.getY(ib))
        val p = controlLayout[target] ?: return false
        setPlacement(target, p.copy(sizeDp = pinchStartSize * dist / pinchStartDistance))
        selectionListener(target)
        return true
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val pid = e.getPointerId(e.actionIndex)
                val x = e.getX(e.actionIndex)
                val y = e.getY(e.actionIndex)
                val hit = hitTest(x, y)
                val p = if (hit != null) controlLayout[hit] else null
                val offsetX = if (p != null) x - p.cx * width else 0f
                val offsetY = if (p != null) y - p.cy * height else 0f
                pointers[pid] = Grab(hit, offsetX, offsetY)
                selectedId = hit
                selectionListener(hit)
                maybeStartPinch(e)
            }
            MotionEvent.ACTION_MOVE -> {
                if (updatePinch(e)) return true
                for (i in 0 until e.pointerCount) {
                    val grab = pointers[e.getPointerId(i)] ?: continue
                    val id = grab.controlId ?: continue
                    val p = controlLayout[id] ?: continue
                    val cx = (e.getX(i) - grab.offsetX) / width.coerceAtLeast(1)
                    val cy = (e.getY(i) - grab.offsetY) / height.coerceAtLeast(1)
                    setPlacement(id, p.copy(cx = cx, cy = cy))
                }
                selectionListener(selectedId)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                pointers.remove(e.getPointerId(e.actionIndex))
                if (pointers.size < 2) pinchId = null
            }
            MotionEvent.ACTION_CANCEL -> {
                pointers.clear()
                pinchId = null
            }
        }
        invalidate()
        return true
    }
}

class ControlLayoutEditorActivity : Activity() {

    private lateinit var editor: ControlLayoutEditorView
    private lateinit var info: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_control_layout)
        editor = findViewById(R.id.editor_view)
        info = findViewById(R.id.tv_editor_info)
        editor.setSelectionListener { updateInfo(it) }
        editor.setControlLayout(
            ControlLayout.load(this) ?: ControlLayout.defaults(
                resources.displayMetrics.widthPixels,
                resources.displayMetrics.heightPixels,
                resources.displayMetrics.density
            )
        )
        updateInfo(null)

        findViewById<Button>(R.id.btn_save).setOnClickListener {
            ControlLayout.save(this, editor.controlLayout)
            finish()
        }
        findViewById<Button>(R.id.btn_cancel).setOnClickListener { finish() }
        findViewById<Button>(R.id.btn_restore).setOnClickListener {
            editor.reset()
            updateInfo(null)
        }
        findViewById<Button>(R.id.btn_size_down).setOnClickListener {
            editor.stepSize(-8f)
            updateInfo(editor.selectedId)
        }
        findViewById<Button>(R.id.btn_size_up).setOnClickListener {
            editor.stepSize(8f)
            updateInfo(editor.selectedId)
        }
    }

    private fun updateInfo(id: String?) {
        val p = if (id != null) editor.controlLayout[id] else null
        info.text = if (p == null) {
            "Arrastra un control para moverlo · Pellizca o usa TAMAÑO para redimensionar"
        } else {
            "$id: ${(p.cx * 100).toInt()}% x ${(p.cy * 100).toInt()}% · ${p.sizeDp.toInt()} dp"
        }
    }
}
