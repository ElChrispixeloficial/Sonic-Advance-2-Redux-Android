package com.chrispixel.sa2redux

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

class ImportActivity : Activity() {

    companion object {
        const val PICK = 7
        const val ROM_MAX = 32 * 1024 * 1024
        val STEPS = listOf("Leer tu ROM", "Verificar la copia", "Armar el juego", "Comprobar el resultado")
        val GOLD = 0xFFFFC928.toInt()

        fun hasRecipe(c: Context): Boolean {
            return try {
                c.assets.open("juego.sar").close()
                true
            } catch (_: Exception) {
                false
            }
        }

        fun gameFile(c: Context): File? {
            if (!hasRecipe(c)) return null
            return try {
                val inp = c.assets.open("juego.sar")
                val recipe = Recipe(inp)
                val f = File(c.filesDir, "game-" + Recipe.hex(recipe.libSha).substring(0, 12) + ".so")
                inp.close()
                f
            } catch (_: Exception) {
                null
            }
        }
    }

    private lateinit var rows: List<TextView>
    private lateinit var bar: ProgressBar
    private lateinit var percent: TextView
    private lateinit var detail: TextView
    private lateinit var action: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bundled = File(applicationInfo.nativeLibraryDir, "libmain.so")
        if (bundled.exists() && intent?.getBooleanExtra("open_settings", false) != true) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.activity_import)

        rows = listOf(
            findViewById(R.id.tv_step_0),
            findViewById(R.id.tv_step_1),
            findViewById(R.id.tv_step_2),
            findViewById(R.id.tv_step_3)
        )
        bar = findViewById(R.id.progress_bar)
        percent = findViewById(R.id.tv_percent)
        detail = findViewById(R.id.tv_detail)
        action = findViewById(R.id.btn_action)
        val settings = findViewById<Button>(R.id.btn_settings)
        settings.setOnClickListener { toggleSettings() }
        findViewById<Button>(R.id.btn_control_layout).setOnClickListener {
            startActivity(Intent(this, ControlLayoutEditorActivity::class.java))
        }

        if (bundled.exists()) {
            ready()
            maybeOpenSettings()
            return
        }

        if (!hasRecipe(this)) {
            show(-1, 0, "Falta juego.sar en assets. Esta APK no incluye el juego; necesita la receta para armarlo con tu ROM.")
            action.text = "CONTINUAR (BUILD DEV)"
            action.setOnClickListener { play() }
            maybeOpenSettings()
            return
        }

        val game = gameFile(this)
        if (game != null && game.exists()) {
            ready()
            maybeOpenSettings()
            return
        }
        show(-1, 0, "Elige tu ROM de Sonic Advance 2 (USA). No se incluye ni se distribuye.")
        action.text = "ELEGIR ROM"
        action.setOnClickListener { pick() }
        maybeOpenSettings()
    }

    private fun maybeOpenSettings() {
        if (intent?.getBooleanExtra("open_settings", false) == true) toggleSettings()
    }

    private fun toggleSettings() {
        val panel = findViewById<android.view.View>(R.id.settings_panel)
        panel.visibility = if (panel.visibility == android.view.View.VISIBLE) android.view.View.GONE else android.view.View.VISIBLE
    }

    private fun pick() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        startActivityForResult(i, PICK)
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (request != PICK || result != RESULT_OK || data == null) return
        action.isEnabled = false
        action.text = "TRABAJANDO…"
        val app = applicationContext
        val uri = data.data ?: return
        Thread {
            try {
                report(0, 2, "Leyendo el archivo…")
                val rom = ByteArrayOutputStream()
                val stream = app.contentResolver.openInputStream(uri) ?: throw IOException("No se pudo abrir la ROM")
                val buf = ByteArray(65536)
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    rom.write(buf, 0, n)
                    if (rom.size() > ROM_MAX) throw IOException("Ese archivo es demasiado grande para ser la ROM.")
                }
                stream.close()
                val recipe = Recipe(app.assets.open("juego.sar"))
                recipe.build(rom.toByteArray(), ImportActivity.gameFile(app)!!, object : Recipe.Progress {
                    override fun update(step: Int, percent: Int, detail: String) {
                        report(step, percent, detail)
                    }
                })
                runOnUiThread { ready() }
            } catch (e: Exception) {
                runOnUiThread {
                    detail.text = "Error: " + (e.message ?: e.toString())
                    action.text = "ELEGIR OTRA ROM"
                    action.isEnabled = true
                }
            }
        }.start()
    }

    private fun report(step: Int, value: Int, message: String) {
        runOnUiThread { show(step, value, message) }
    }

    private fun show(step: Int, value: Int, message: String) {
        for (i in rows.indices) {
            val prefix = when {
                i < step -> "✓  "
                i == step -> "▶  "
                else -> "○  "
            }
            rows[i].text = prefix + STEPS[i]
            rows[i].setTextColor(if (i == step) GOLD else Color.WHITE)
        }
        bar.progress = value
        percent.text = "$value %"
        detail.text = message
    }

    private fun ready() {
        show(STEPS.size, 100, "¡Todo listo!")
        action.text = "▶  JUGAR"
        action.isEnabled = true
        action.setOnClickListener { play() }
    }

    private fun play() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
