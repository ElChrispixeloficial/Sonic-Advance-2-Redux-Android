package com.chrispixel.sa2redux

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import org.libsdl.app.SDLActivity
import java.io.File
import kotlin.math.roundToInt

class MainActivity : SDLActivity() {

    companion object {
        @JvmStatic
        external fun nativeSetCrashDir(dir: String)

        @JvmStatic
        external fun nativeSymbolicateRaw(rawPath: String): String
    }

    override fun getLibraries(): Array<String> = arrayOf("SDL2", "main")

    override fun loadLibraries() {
        System.loadLibrary("SDL2")
        val game = ImportActivity.gameFile(this)
        if (game != null && game.exists()) {
            System.load(game.absolutePath)
        } else {
            val bundled = File(applicationInfo.nativeLibraryDir, "libmain.so")
            if (bundled.exists()) System.load(bundled.absolutePath)
            else System.loadLibrary("main")
        }
    }

    override fun getMainSharedObject(): String {
        val game = ImportActivity.gameFile(this)
        if (game != null && game.exists()) return game.absolutePath
        val bundled = File(applicationInfo.nativeLibraryDir, "libmain.so")
        return if (bundled.exists()) bundled.absolutePath else super.getMainSharedObject()
    }

    private val loader = PixelAssetLoader()
    private val controlViews = HashMap<String, View>()
    private lateinit var pad: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        CrashLogger.init(this)
        installCrashHandler()
        CrashLogger.requestAllFilesAccess(this)
        CrashLogger.event("=== INICIO DE SESION ===\n" + CrashLogger.deviceInfo())
        val pendingCrash = File(filesDir, CrashLogger.PENDING_FILE).exists()

        super.onCreate(savedInstanceState)
        if (SDLActivity.mBrokenLibraries) return

        if (pendingCrash) CrashLogger.finalizePendingNativeCrash()
        nativeSetCrashDir(filesDir.absolutePath)

        pad = FrameLayout(this)

        val dpad = DpadView(
            this,
            controlPaths("UP"),
            controlPaths("DOWN"),
            controlPaths("LEFT"),
            controlPaths("RIGHT"),
            loader
        )
        addControl(ControlLayout.DPAD, dpad)

        addActionButton("A", KeyEvent.KEYCODE_C)
        addActionButton("B", KeyEvent.KEYCODE_X)
        addActionButton("L", KeyEvent.KEYCODE_S)
        addActionButton("R", KeyEvent.KEYCODE_D)
        addActionButton("START", KeyEvent.KEYCODE_ENTER)
        addActionButton("SELECT", KeyEvent.KEYCODE_BACKSLASH)

        addContentView(pad, FrameLayout.LayoutParams(-1, -1))
        pad.post { applyControlLayout() }
        addSettingsButton()
        CrashLogger.event("MainActivity.onCreate completado")
    }

    override fun onResume() {
        super.onResume()
        CrashLogger.event("MainActivity.onResume: acceso_todos_archivos=" + CrashLogger.hasAllFilesAccess())
        if (::pad.isInitialized) pad.post { applyControlLayout() }
    }

    override fun onDestroy() {
        CrashLogger.event("MainActivity.onDestroy (cierre normal)")
        super.onDestroy()
    }

    private fun applyControlLayout() {
        if (!::pad.isInitialized || pad.width <= 0 || pad.height <= 0 || controlViews.isEmpty()) return
        val density = resources.displayMetrics.density
        val layout = ControlLayout.load(this)
            ?: ControlLayout.defaults(pad.width, pad.height, density)
        for ((id, view) in controlViews) {
            val p = layout[id] ?: continue
            val clamped = ControlLayout.clamp(p, pad.width, pad.height, density)
            val size = (clamped.sizeDp * density).roundToInt()
            val lp = FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.LEFT)
            lp.leftMargin = (clamped.cx * pad.width - size / 2f)
                .roundToInt()
                .coerceIn(0, (pad.width - size).coerceAtLeast(0))
            lp.topMargin = (clamped.cy * pad.height - size / 2f)
                .roundToInt()
                .coerceIn(0, (pad.height - size).coerceAtLeast(0))
            view.layoutParams = lp
        }
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, ex ->
            val sb = StringBuilder()
            sb.append("thread=").append(thread.name).append(" id=").append(thread.id).append('\n')
            sb.append("exception=").append(ex.javaClass.name).append('\n')
            sb.append("message=").append(ex.message).append('\n')
            sb.append("stacktrace:\n")
            for (e in ex.stackTrace) sb.append("  at ").append(e).append('\n')
            var cause: Throwable? = ex.cause
            var depth = 0
            while (cause != null && depth++ < 10) {
                sb.append("caused by: ").append(cause.javaClass.name).append(": ").append(cause.message).append('\n')
                for (e in cause.stackTrace) sb.append("  at ").append(e).append('\n')
                cause = cause.cause
            }
            sb.append("logcat (ultimas 300 lineas):\n")
            sb.append(CrashLogger.readLogcat(300))
            CrashLogger.writeCrash("EXCEPCION JAVA NO CAPTURADA", sb.toString())
            Log.e(CrashLogger.TAG, sb.toString())
            if (previous != null) previous.uncaughtException(thread, ex)
            else System.exit(1)
        }
    }

    private fun addSettingsButton() {
        val b = ImageButton(this)
        b.setImageResource(android.R.drawable.ic_menu_manage)
        b.background = resources.getDrawable(R.drawable.bg_circle, theme)
        b.scaleType = ImageView.ScaleType.CENTER_INSIDE
        b.alpha = 0.9f
        b.isFocusable = false
        val p = FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        p.topMargin = dp(10)
        b.setOnClickListener {
            startActivity(Intent(this, ImportActivity::class.java).putExtra("open_settings", true))
        }
        pad.addView(b, p)
    }

    private fun addControl(id: String, view: View) {
        view.tag = id
        controlViews[id] = view
        pad.addView(view, FrameLayout.LayoutParams(0, 0))
    }

    private fun addActionButton(id: String, key: Int) {
        val v = ImageView(this)
        v.isClickable = true
        v.isFocusable = false
        v.scaleType = ImageView.ScaleType.FIT_CENTER
        val button = PixelButton(id, key, controlPaths(id), v, loader, this)
        button.refresh()
        v.setOnTouchListener { view, e -> button.onTouch(view, e) }
        addControl(id, v)
    }

    private fun dp(v: Int): Int {
        return Math.round(v * resources.displayMetrics.density)
    }
}
