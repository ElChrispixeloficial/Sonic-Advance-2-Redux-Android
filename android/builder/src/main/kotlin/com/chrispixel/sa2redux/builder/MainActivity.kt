package com.chrispixel.sa2redux.builder

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import java.io.File

class MainActivity : Activity() {
    companion object {
        private const val REQ_ROM = 11
        private const val REQ_PACK = 12
        private const val REQ_PERM = 13
        private const val GOLD = 0xFFFFC928.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val MUTED = 0xFF9FB2C8.toInt()
        private val STEPS = arrayOf(
            "Descargar pack de compilación",
            "Preparar archivos",
            "Extraer recursos de la ROM",
            "Convertir gráficos y sonido",
            "Compilar el juego",
            "Enlazar libmain.so",
            "Generar juego.sar",
            "Empaquetar y firmar la APK"
        )
    }

    private lateinit var rows: List<TextView>
    private lateinit var bar: ProgressBar
    private lateinit var percent: TextView
    private lateinit var status: TextView
    private lateinit var detail: TextView
    private lateinit var action: Button
    private lateinit var local: Button
    private lateinit var packDir: File
    private var packReady = false
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_builder)
        rows = listOf(
            findViewById<TextView>(R.id.tv_step_0),
            findViewById<TextView>(R.id.tv_step_1),
            findViewById<TextView>(R.id.tv_step_2),
            findViewById<TextView>(R.id.tv_step_3),
            findViewById<TextView>(R.id.tv_step_4),
            findViewById<TextView>(R.id.tv_step_5),
            findViewById<TextView>(R.id.tv_step_6),
            findViewById<TextView>(R.id.tv_step_7)
        )
        bar = findViewById(R.id.progress_bar)
        percent = findViewById(R.id.tv_percent)
        status = findViewById(R.id.tv_status)
        detail = findViewById(R.id.tv_detail)
        action = findViewById(R.id.btn_action)
        local = findViewById(R.id.btn_local)
        packDir = File(filesDir, "sa2pack")
        packReady = PackInstaller.isReady(packDir)

        action.setOnClickListener { onPrimary() }
        local.setOnClickListener { if (!busy) openPackPicker() }
        refreshIdle()
    }

    private fun refreshIdle() {
        if (packReady) {
            local.visibility = View.GONE
            action.isEnabled = true
            action.text = "ELEGIR ROM Y CREAR APK"
            render(-1, 0, 100, "Pack listo. Elige tu ROM de Sonic Advance 2 (USA).")
        } else {
            local.visibility = View.VISIBLE
            local.isEnabled = true
            action.isEnabled = true
            action.text = "DESCARGAR PACK DE COMPILACIÓN"
            val msg = if (BuildConfig.PACK_URL.isBlank()) {
                "Primera vez: descarga el pack al pulsar el botón. La URL aún no está configurada; también puedes importar el ZIP local."
            } else {
                "Primera vez: se descargará el pack de compilación (solo una vez)."
            }
            render(-1, -1, 0, msg)
        }
    }

    private fun onPrimary() {
        if (busy) return
        if (packReady) requestPickRom() else startDownload()
    }

    private fun openPackPicker() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        startActivityForResult(i, REQ_PACK)
    }

    private fun requestPickRom() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_PERM)
        } else {
            pickRom()
        }
    }

    private fun pickRom() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        startActivityForResult(i, REQ_ROM)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERM) pickRom()
    }

    private fun startDownload() {
        if (BuildConfig.PACK_URL.isBlank()) {
            render(-1, -1, 0, "URL del pack no configurada. Usa «IMPORTAR PACK LOCAL (.ZIP)».")
            status.text = "ERROR"
            return
        }
        startBusy()
        render(0, -1, 0, "Conectando con el servidor…")
        Thread({
            try {
                PackInstaller.downloadAndInstall(
                    applicationContext, packDir, BuildConfig.PACK_URL, BuildConfig.PACK_SHA256
                ) { pct, msg ->
                    ui { if (busy) render(0, -1, pct, msg) }
                }
                ui {
                    finishBusy()
                    packReady = PackInstaller.isReady(packDir)
                    refreshIdle()
                }
            } catch (t: Throwable) {
                ui {
                    finishBusy()
                    packFailed(t)
                }
            }
        }, "sa2-pack").start()
    }

    private fun startLocalInstall(uri: Uri) {
        startBusy()
        render(0, -1, 0, "Copiando pack local…")
        Thread({
            try {
                PackInstaller.installFromUri(
                    applicationContext, packDir, uri, BuildConfig.PACK_SHA256
                ) { pct, msg ->
                    ui { if (busy) render(0, -1, pct, msg) }
                }
                ui {
                    finishBusy()
                    packReady = PackInstaller.isReady(packDir)
                    refreshIdle()
                }
            } catch (t: Throwable) {
                ui {
                    finishBusy()
                    packFailed(t)
                }
            }
        }, "sa2-pack-local").start()
    }

    private fun packFailed(t: Throwable) {
        packReady = false
        local.visibility = View.VISIBLE
        local.isEnabled = true
        action.isEnabled = true
        action.text = "DESCARGAR PACK DE COMPILACIÓN"
        render(-1, -1, 0, "Error al instalar el pack: ${t.message ?: t.toString()}")
        status.text = "ERROR"
    }

    private fun startBuild(uri: Uri) {
        startBusy()
        render(1, 0, 0, "Preparando compilación…")
        Thread({
            try {
                val result = Builder(applicationContext, packDir, File(filesDir, "work")).build(
                    uri,
                    object : BuilderProgress {
                        override fun update(step: Int, percent: Int, detail: String) {
                            ui { if (busy) render(step, step - 1, percent, detail) }
                        }
                    }
                )
                ui {
                    finishBusy()
                    packReady = true
                    local.visibility = View.GONE
                    action.text = "CREAR OTRA APK"
                    action.isEnabled = true
                    render(
                        -1, 7, 100,
                        "Listo.\nAPK: ${result.location}/${result.apkName}\njuego.sar: ${result.location}/${result.sarName}"
                    )
                }
            } catch (t: Throwable) {
                ui {
                    finishBusy()
                    action.text = "REINTENTAR"
                    action.isEnabled = true
                    render(-1, 0, 0, "Error: ${t.message ?: t.toString()}")
                    status.text = "ERROR"
                }
            }
        }, "sa2-build").start()
    }

    private fun startBusy() {
        busy = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        action.isEnabled = false
        action.text = "TRABAJANDO…"
        local.isEnabled = false
        if (packReady) local.visibility = View.GONE
    }

    private fun finishBusy() {
        busy = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        action.isEnabled = true
        local.isEnabled = true
    }

    private fun render(active: Int, completed: Int, pct: Int, text: String) {
        for (i in rows.indices) {
            val prefix = when {
                i <= completed -> "✓  "
                i == active -> "▶  "
                else -> "○  "
            }
            rows[i].text = prefix + STEPS[i]
            rows[i].setTextColor(
                when {
                    i == active -> GOLD
                    i <= completed -> WHITE
                    else -> MUTED
                }
            )
        }
        val value = pct.coerceIn(0, 100)
        bar.progress = value
        percent.text = "$value %"
        status.text = when {
            active in 0..7 -> "PASO ${active + 1} DE 8"
            completed >= 7 -> "COMPLETADO"
            completed >= 0 -> "PACK LISTO"
            else -> "ESPERANDO"
        }
        detail.text = text
        detail.setTextColor(Color.rgb(0xDC, 0xE8, 0xFF))
    }

    private fun ui(block: () -> Unit) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) block()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) {
            if (!busy) refreshIdle()
            return
        }
        val uri = data.data!!
        when (requestCode) {
            REQ_PACK -> startLocalInstall(uri)
            REQ_ROM -> startBuild(uri)
        }
    }
}
