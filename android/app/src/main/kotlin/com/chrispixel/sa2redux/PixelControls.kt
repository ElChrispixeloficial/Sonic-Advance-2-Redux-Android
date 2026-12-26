package com.chrispixel.sa2redux

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import org.libsdl.app.SDLActivity
import kotlin.math.abs
import kotlin.math.min

enum class ControlState { NORMAL, PRESIONADO, TOTAL }

enum class Direction { UP, DOWN, LEFT, RIGHT }

fun controlPaths(id: String): Map<ControlState, String> {
    return when (id) {
        "A" -> mapOf(
            ControlState.NORMAL to "pixel_controls/Boton_A/Boton_A_Normal.png",
            ControlState.PRESIONADO to "pixel_controls/Boton_A/Boton_A_Presionado.png",
            ControlState.TOTAL to "pixel_controls/Boton_A/Boton_A_Totalmente_Presionado.png")
        "B" -> mapOf(
            ControlState.NORMAL to "pixel_controls/Boton_B/Boton_B_Normal.png",
            ControlState.PRESIONADO to "pixel_controls/Boton_B/Boton_B_Presionado.png",
            ControlState.TOTAL to "pixel_controls/Boton_B/Boton_B_Totalmente_Presionado.png")
        "L" -> mapOf(
            ControlState.NORMAL to "pixel_controls/L/L_Normal.png",
            ControlState.PRESIONADO to "pixel_controls/L/L_Presionado.png",
            ControlState.TOTAL to "pixel_controls/L/L_Totalmente_Presionado.png")
        "R" -> mapOf(
            ControlState.NORMAL to "pixel_controls/R/R_Normal.png",
            ControlState.PRESIONADO to "pixel_controls/R/R_Presionado.png",
            ControlState.TOTAL to "pixel_controls/R/R_Totalmente_Presionado.png")
        "START" -> mapOf(
            ControlState.NORMAL to "pixel_controls/Start/Start_Normal.png",
            ControlState.PRESIONADO to "pixel_controls/Start/Start_Presionado.png",
            ControlState.TOTAL to "pixel_controls/Start/Start_Totalmente_Presionado.png")
        "SELECT" -> mapOf(
            ControlState.NORMAL to "pixel_controls/Select/Select_Normal.png",
            ControlState.PRESIONADO to "pixel_controls/Select/Select_Presionado.png",
            ControlState.TOTAL to "pixel_controls/Select/Select_Totalmente_Presionado.png")
        "UP" -> mapOf(
            ControlState.NORMAL to "pixel_controls/Cruceta/Arriba/Cruceta_Arriba_Normal.png",
            ControlState.PRESIONADO to "pixel_controls/Cruceta/Arriba/Cruceta_Arriba_Presionado.png",
            ControlState.TOTAL to "pixel_controls/Cruceta/Arriba/Cruceta_Arriba_Totalmente_Presionado.png")
        "DOWN" -> mapOf(
            ControlState.NORMAL to "pixel_controls/Cruceta/Abajo/Cruceta_Abajo_Normal.png",
            ControlState.PRESIONADO to "pixel_controls/Cruceta/Abajo/Cruceta_Abajo_Presionado.png",
            ControlState.TOTAL to "pixel_controls/Cruceta/Abajo/Cruceta_Abajo_Totalmente_Presionado.png")
        "LEFT" -> mapOf(
            ControlState.NORMAL to "pixel_controls/Cruceta/Izquierda/Cruceta_Izquierda_Normal.png",
            ControlState.PRESIONADO to "pixel_controls/Cruceta/Izquierda/Cruceta_Izquierda_Presionado.png",
            ControlState.TOTAL to "pixel_controls/Cruceta/Izquierda/Cruceta_Izquierda_Totalmente_Presionado.png")
        "RIGHT" -> mapOf(
            ControlState.NORMAL to "pixel_controls/Cruceta/Derecha/Cruceta_Derecha_Normal.png",
            ControlState.PRESIONADO to "pixel_controls/Cruceta/Derecha/Cruceta_Derecha_Presionado.png",
            ControlState.TOTAL to "pixel_controls/Cruceta/Derecha/Cruceta_Derecha_Totalmente_Presionado.png")
        else -> mapOf()
    }
}

class PixelAssetLoader {
    private val cache = HashMap<String, Bitmap?>()
    private val boxes = HashMap<Bitmap, IntArray>()

    fun load(context: Context, path: String): Bitmap? {
        if (cache.containsKey(path)) return cache[path]
        val bmp = try {
            val opts = BitmapFactory.Options()
            opts.inScaled = false
            val stream = context.assets.open(path)
            val b = BitmapFactory.decodeStream(stream, null, opts)
            stream.close()
            b
        } catch (_: Exception) {
            null
        }
        cache[path] = bmp
        return bmp
    }

    fun contentBox(bmp: Bitmap): IntArray {
        val cached = boxes[bmp]
        if (cached != null) return cached
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if ((pixels[row + x] ushr 24) != 0) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        val box = if (maxX < 0) intArrayOf(0, 0, w - 1, h - 1) else intArrayOf(minX, minY, maxX, maxY)
        boxes[bmp] = box
        return box
    }
}

class PixelButton(
    val id: String,
    val keyCode: Int,
    val paths: Map<ControlState, String>,
    val view: ImageView,
    private val loader: PixelAssetLoader,
    private val context: Context
) {
    private var state: ControlState = ControlState.NORMAL
    private val handler = Handler(Looper.getMainLooper())
    private val holdRunnable = Runnable {
        if (state == ControlState.PRESIONADO) {
            state = ControlState.TOTAL
            refresh()
        }
    }

    fun refresh() {
        val path = paths[state] ?: return
        val bmp = loader.load(context, path) ?: return
        view.setImageBitmap(bmp)
    }

    fun press() {
        if (state != ControlState.NORMAL) return
        state = ControlState.PRESIONADO
        SDLActivity.onNativeKeyDown(keyCode)
        refresh()
        handler.postDelayed(holdRunnable, HOLD_MS.toLong())
    }

    fun release() {
        handler.removeCallbacks(holdRunnable)
        if (state != ControlState.NORMAL) {
            SDLActivity.onNativeKeyUp(keyCode)
        }
        state = ControlState.NORMAL
        refresh()
    }

    fun isPressed(): Boolean = state != ControlState.NORMAL

    fun onTouch(v: View, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> press()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> release()
            MotionEvent.ACTION_MOVE -> {
                val x = e.getX(e.actionIndex)
                val y = e.getY(e.actionIndex)
                val inside = x >= 0 && y >= 0 && x < v.width && y < v.height
                if (!inside && isPressed()) release()
                if (inside && !isPressed()) press()
            }
        }
        return true
    }

    companion object {
        const val HOLD_MS = 120
    }
}

class DpadButton(
    val dir: Direction,
    val keyCode: Int,
    val paths: Map<ControlState, String>,
    private val loader: PixelAssetLoader,
    private val context: Context,
    private val onChanged: () -> Unit
) {
    private var state: ControlState = ControlState.NORMAL
    private val handler = Handler(Looper.getMainLooper())
    private val holdRunnable = Runnable {
        if (state == ControlState.PRESIONADO) {
            state = ControlState.TOTAL
            onChanged()
        }
    }

    fun press() {
        if (state != ControlState.NORMAL) return
        state = ControlState.PRESIONADO
        SDLActivity.onNativeKeyDown(keyCode)
        onChanged()
        handler.postDelayed(holdRunnable, HOLD_MS.toLong())
    }

    fun release() {
        handler.removeCallbacks(holdRunnable)
        if (state != ControlState.NORMAL) {
            SDLActivity.onNativeKeyUp(keyCode)
        }
        state = ControlState.NORMAL
        onChanged()
    }

    fun isPressed(): Boolean = state != ControlState.NORMAL

    fun bitmap(): Bitmap? {
        val path = paths[state] ?: paths[ControlState.NORMAL] ?: return null
        return loader.load(context, path)
    }

    fun normalBitmap(): Bitmap? {
        val path = paths[ControlState.NORMAL] ?: return null
        return loader.load(context, path)
    }

    companion object {
        const val HOLD_MS = 120
    }
}

class DpadView(
    context: Context,
    upPaths: Map<ControlState, String>,
    downPaths: Map<ControlState, String>,
    leftPaths: Map<ControlState, String>,
    rightPaths: Map<ControlState, String>,
    private val loader: PixelAssetLoader
) : View(context) {

    private val active = HashSet<Direction>()
    private val paint = Paint().apply {
        isFilterBitmap = false
        isAntiAlias = false
        isDither = false
    }
    private val up = DpadButton(Direction.UP, android.view.KeyEvent.KEYCODE_DPAD_UP, upPaths, loader, context) { invalidate() }
    private val down = DpadButton(Direction.DOWN, android.view.KeyEvent.KEYCODE_DPAD_DOWN, downPaths, loader, context) { invalidate() }
    private val left = DpadButton(Direction.LEFT, android.view.KeyEvent.KEYCODE_DPAD_LEFT, leftPaths, loader, context) { invalidate() }
    private val right = DpadButton(Direction.RIGHT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT, rightPaths, loader, context) { invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val vw = width.toFloat()
        val vh = height.toFloat()
        if (vw <= 0f || vh <= 0f) return

        val buttons = listOf(up, down, left, right)
        val normals = buttons.map { it.normalBitmap() }
        val ref = normals.firstOrNull { it != null } ?: return
        val boxes: List<IntArray?> = normals.map { bmp -> if (bmp != null) loader.contentBox(bmp) else null }

        var boxW = 0
        var boxH = 0
        for (box in boxes) {
            if (box == null) continue
            boxW = maxOf(boxW, box[2] - box[0] + 1)
            boxH = maxOf(boxH, box[3] - box[1] + 1)
        }
        if (boxW <= 0 || boxH <= 0) {
            boxW = ref.width
            boxH = ref.height
        }

        val scale = min(vw / boxW.toFloat(), vh / boxH.toFloat())
        val dw = boxW * scale
        val dh = boxH * scale
        val full = RectF((vw - dw) / 2f, (vh - dh) / 2f, (vw + dw) / 2f, (vh + dh) / 2f)
        val cx = full.centerX()
        val cy = full.centerY()
        val armHalf = full.width() * 0.21f
        val barHalf = full.height() * 0.12f

        val baseNormal = normals[0] ?: ref
        drawAligned(canvas, baseNormal, full, scale, loader.contentBox(baseNormal))

        for (i in buttons.indices) {
            val button = buttons[i]
            if (!button.isPressed()) continue
            val bmp = button.bitmap() ?: normals[i] ?: continue
            val region = when (button.dir) {
                Direction.UP -> RectF(cx - armHalf, full.top, cx + armHalf, cy)
                Direction.DOWN -> RectF(cx - armHalf, cy, cx + armHalf, full.bottom)
                Direction.LEFT -> RectF(full.left, cy - barHalf, cx - armHalf, cy + barHalf)
                Direction.RIGHT -> RectF(cx + armHalf, cy - barHalf, full.right, cy + barHalf)
            }
            drawClipped(canvas, bmp, full, scale, region)
        }

        val centerSource = buttons.firstOrNull { it.isPressed() }
        if (centerSource != null) {
            val bmp = centerSource.bitmap() ?: return
            val center = RectF(cx - armHalf, cy - barHalf, cx + armHalf, cy + barHalf)
            drawClipped(canvas, bmp, full, scale, center)
        }
    }

    private fun drawAligned(canvas: Canvas, bmp: Bitmap, full: RectF, scale: Float, box: IntArray) {
        val left = full.left - box[0] * scale
        val top = full.top - box[1] * scale
        val dst = RectF(left, top, left + bmp.width * scale, top + bmp.height * scale)
        canvas.drawBitmap(bmp, null, dst, paint)
    }

    private fun drawClipped(canvas: Canvas, bmp: Bitmap, full: RectF, scale: Float, region: RectF) {
        val box = loader.contentBox(bmp)
        val left = full.left - box[0] * scale
        val top = full.top - box[1] * scale
        val dst = RectF(left, top, left + bmp.width * scale, top + bmp.height * scale)
        val save = canvas.save()
        canvas.clipRect(region)
        canvas.drawBitmap(bmp, null, dst, paint)
        canvas.restoreToCount(save)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val next = HashSet<Direction>()
        val action = e.actionMasked
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) {
            for (i in 0 until e.pointerCount) {
                if (action == MotionEvent.ACTION_POINTER_UP && i == e.actionIndex) continue
                val x = e.getX(i)
                val y = e.getY(i)
                if (x < 0 || y < 0 || x > width || y > height) continue
                val cx = width / 2f
                val cy = height / 2f
                val dx = x - cx
                val dy = y - cy
                val dead = min(width, height) * 0.18f
                if (abs(dx) < dead && abs(dy) < dead) continue
                val diag = min(width, height) * 0.28f
                if (abs(dx) > diag && abs(dy) > diag) {
                    if (dx < 0) next.add(Direction.LEFT) else next.add(Direction.RIGHT)
                    if (dy < 0) next.add(Direction.UP) else next.add(Direction.DOWN)
                } else if (abs(dx) > abs(dy)) {
                    if (dx < 0) next.add(Direction.LEFT) else next.add(Direction.RIGHT)
                } else {
                    if (dy < 0) next.add(Direction.UP) else next.add(Direction.DOWN)
                }
            }
        }

        sync(Direction.UP, up, next)
        sync(Direction.DOWN, down, next)
        sync(Direction.LEFT, left, next)
        sync(Direction.RIGHT, right, next)
        active.clear()
        active.addAll(next)
        return true
    }

    private fun sync(dir: Direction, button: DpadButton, next: Set<Direction>) {
        val want = next.contains(dir)
        val has = active.contains(dir)
        if (want && !has) button.press()
        if (!want && has) button.release()
    }
}
