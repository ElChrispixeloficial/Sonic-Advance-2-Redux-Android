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

        val dpadSize = dp(190)
        val dpad = DpadView(
            this,
            controlPaths("UP"),
            controlPaths("DOWN"),
            controlPaths("LEFT"),
            controlPaths("RIGHT"),
            loader
        )
        val dpadLp = FrameLayout.LayoutParams(dpadSize, dpadSize, Gravity.BOTTOM or Gravity.LEFT)
        dpadLp.leftMargin = dp(12)
        dpadLp.bottomMargin = dp(12)
        pad.addView(dpad, dpadLp)

        addActionButton("A", KeyEvent.KEYCODE_C, Gravity.BOTTOM or Gravity.RIGHT, 16, 72, 72)
        addActionButton("B", KeyEvent.KEYCODE_X, Gravity.BOTTOM or Gravity.RIGHT, 92, 16, 72)
        addActionButton("L", KeyEvent.KEYCODE_S, Gravity.TOP or Gravity.LEFT, 16, 16, 64)
        addActionButton("R", KeyEvent.KEYCODE_D, Gravity.TOP or Gravity.RIGHT, 16, 16, 64)
        addActionButton("START", KeyEvent.KEYCODE_ENTER, Gravity.TOP or Gravity.RIGHT, 96, 18, 56)
        addActionButton("SELECT", KeyEvent.KEYCODE_BACKSLASH, Gravity.TOP or Gravity.LEFT, 96, 18, 56)

        addContentView(pad, FrameLayout.LayoutParams(-1, -1))
        addSettingsButton()
        CrashLogger.event("MainActivity.onCreate completado")
    }

    override fun onResume() {
        super.onResume()
        CrashLogger.event("MainActivity.onResume: acceso_todos_archivos=" + CrashLogger.hasAllFilesAccess())
    }

    override fun onDestroy() {
        CrashLogger.event("MainActivity.onDestroy (cierre normal)")
        super.onDestroy()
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

    private fun addActionButton(id: String, key: Int, gravity: Int, x: Int, y: Int, sizeDp: Int) {
        val v = ImageView(this)
        v.tag = id
        v.isClickable = true
        v.isFocusable = false
        v.scaleType = ImageView.ScaleType.FIT_CENTER
        val paths = controlPaths(id)
        val button = PixelButton(id, key, paths, v, loader, this)
        button.refresh()
        v.setOnTouchListener { view, e -> button.onTouch(view, e) }
        val p = FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp), gravity)
        if ((gravity and Gravity.RIGHT) == Gravity.RIGHT) p.rightMargin = dp(x) else p.leftMargin = dp(x)
        if ((gravity and Gravity.BOTTOM) == Gravity.BOTTOM) p.bottomMargin = dp(y) else p.topMargin = dp(y)
        pad.addView(v, p)
    }

    private fun controlPaths(id: String): Map<ControlState, String> {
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

    private fun dp(v: Int): Int {
        return Math.round(v * resources.displayMetrics.density)
    }
}
