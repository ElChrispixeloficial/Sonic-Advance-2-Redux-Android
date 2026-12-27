package com.chrispixel.sa2redux.builder

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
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
        private const val REQ_INSTALL = 14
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
    private var pendingInstallApk: File? = null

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
        packDir = Workspace.packDir()

        action.setOnClickListener { onPrimary() }
        local.setOnClickListener { if (!busy) openPackPicker() }
        prepareStorage()
        refreshIdle()
    }

    override fun onResume() {
        super.onResume()
        if (busy) return
        prepareStorage()
        if (pendingInstallApk == null) refreshIdle()
    }

    private fun prepareStorage() {
        if (!Workspace.hasPermission(this)) {
            packReady = false
            return
        }
        try {
            Workspace.ensureStructure()
            packDir = Workspace.packDir()
            packReady = PackInstaller.isReady(packDir, BuildConfig.PACK_SHA256)
        } catch (_: Exception) {
            packReady = false
        }
    }

    private fun refreshIdle() {
        if (busy) return
        if (pendingInstallApk != null) {
            local.visibility = View.GONE
            action.isEnabled = true
            action.text = "INSTALAR APK GENERADA"
            return
        }
        if (!Workspace.hasPermission(this)) {
            local.visibility = View.GONE
            local.isEnabled = true
            action.isEnabled = true
            action.text = "CONCEDER PERMISO DE ARCHIVOS"
            render(-1, -1, 0,
                "Para compilar se necesita acceso a todos los archivos y crear la carpeta:\n" +
                    "${Workspace.root().absolutePath}\n" +
                    "Pulsa el botón y activa «Permitir acceso para administrar todos los archivos»."
            )
            return
        }
        if (packReady) {
            local.visibility = View.GONE
            local.isEnabled = true
            action.isEnabled = true
            action.text = "ELEGIR ROM Y CREAR APK"
            render(-1, 0, 100, "Pack listo. Elige tu ROM de Sonic Advance 2 (USA).")
        } else {
            val outdated = Workspace.packDir().exists() && !packReady
            local.visibility = View.VISIBLE
            local.isEnabled = true
            action.isEnabled = true
            action.text = "DESCARGAR PACK DE COMPILACIÓN"
            val msg = when {
                outdated -> "El pack instalado no corresponde a esta versión del builder. Descarga el pack actualizado para obtener el editor de layout y el icono nuevo."
                BuildConfig.PACK_URL.isBlank() -> "Primera vez: descarga el pack al pulsar el botón. La URL aún no está configurada; también puedes importar el ZIP local."
                else -> "Antes de compilar hay que descargar el pack actualizado (solo una vez por versión). También puedes importarlo con «IMPORTAR PACK LOCAL (.ZIP)»."
            }
            render(-1, -1, 0, msg)
        }
    }

    private fun onPrimary() {
        if (busy) return
        val pending = pendingInstallApk
        if (pending != null) {
            installOrRequest(pending)
            return
        }
        if (!Workspace.hasPermission(this)) {
            Workspace.requestPermission(this)
            return
        }
        if (!Workspace.ensureStructure()) {
            render(-1, -1, 0, "No se pudo crear la carpeta ${Workspace.root().absolutePath}. Revisa el permiso de archivos.")
            status.text = "ERROR"
            return
        }
        packDir = Workspace.packDir()
        packReady = PackInstaller.isReady(packDir, BuildConfig.PACK_SHA256)
        if (packReady) pickRom() else startDownload()
    }

    private fun openPackPicker() {
        if (!Workspace.hasPermission(this)) {
            Workspace.requestPermission(this)
            return
        }
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        startActivityForResult(i, REQ_PACK)
    }

    private fun pickRom() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        startActivityForResult(i, REQ_ROM)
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
                Workspace.requireStructure()
                PackInstaller.downloadAndInstall(
                    applicationContext, Workspace.packDir(), BuildConfig.PACK_URL, BuildConfig.PACK_SHA256
                ) { pct, msg ->
                    ui { if (busy) render(0, -1, pct, msg) }
                }
                ui {
                    finishBusy()
                    packReady = PackInstaller.isReady(packDir, BuildConfig.PACK_SHA256)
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
                Workspace.requireStructure()
                PackInstaller.installFromUri(
                    applicationContext, Workspace.packDir(), uri, BuildConfig.PACK_SHA256
                ) { pct, msg ->
                    ui { if (busy) render(0, -1, pct, msg) }
                }
                ui {
                    finishBusy()
                    packReady = PackInstaller.isReady(packDir, BuildConfig.PACK_SHA256)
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
        render(1, 0, 0, "Preparando runtime interno…")
        Thread({
            try {
                val runtimeDir = Workspace.runtimeDir(applicationContext)
                RuntimeToolchain.prepare(packDir, runtimeDir) { msg ->
                    ui { if (busy) render(1, 0, 0, msg) }
                }
                val result = Builder(
                    applicationContext,
                    packDir,
                    Workspace.workDir(),
                    Workspace.outputDir(),
                    runtimeDir
                ).build(
                    uri,
                    object : BuilderProgress {
                        override fun update(step: Int, percent: Int, detail: String) {
                            ui { if (busy) render(step, step - 1, percent, detail) }
                        }
                    }
                )
                val installApk = copyApkForInstall(File(result.apkPath))
                ui {
                    finishBusy()
                    packReady = true
                    local.visibility = View.GONE
                    action.text = "CREAR OTRA APK"
                    action.isEnabled = true
                    render(
                        -1, 7, 100,
                        "Listo.\nAPK: ${result.apkPath}\njuego.sar: ${result.sarPath}"
                    )
                    showPostBuildDialog(result, installApk)
                }
            } catch (t: Throwable) {
                ui {
                    finishBusy()
                    packReady = PackInstaller.isReady(packDir, BuildConfig.PACK_SHA256)
                    action.text = "REINTENTAR"
                    action.isEnabled = true
                    local.visibility = if (packReady) View.GONE else View.VISIBLE
                    render(-1, 0, 0, "Error: ${t.message ?: t.toString()}")
                    status.text = "ERROR"
                }
            }
        }, "sa2-build").start()
    }

    private fun copyApkForInstall(apk: File): File {
        val dir = File(cacheDir, "install")
        if (dir.exists()) dir.listFiles()?.forEach { it.delete() }
        if (!dir.exists() && !dir.mkdirs()) throw java.io.IOException("No se pudo preparar la caché de instalación")
        val dst = File(dir, apk.name)
        apk.inputStream().use { inp ->
            dst.outputStream().use { out -> inp.copyTo(out, 65536) }
        }
        if (!dst.isFile || dst.length() == 0L) throw java.io.IOException("No se pudo copiar el APK para instalar")
        return dst
    }

    private fun showPostBuildDialog(result: BuildResult, installApk: File) {
        AlertDialog.Builder(this)
            .setTitle("Compilación terminada")
            .setMessage(
                "APK: ${result.apkPath}\njuego.sar: ${result.sarPath}\n\n" +
                    "¿Qué quieres hacer con la carpeta de compilación?\n" +
                    "${Workspace.root().absolutePath}\n\n" +
                    "CONSERVAR: mantiene el pack, las fuentes de trabajo y la salida para futuras compilaciones.\n" +
                    "BORRAR: elimina la carpeta externa y el runtime interno después de esta compilación.\n\n" +
                    "Después se abrirá la instalación del APK generado."
            )
            .setCancelable(false)
            .setPositiveButton("CONSERVAR") { dialog, _ ->
                dialog.dismiss()
                installOrRequest(installApk)
            }
            .setNegativeButton("BORRAR") { dialog, _ ->
                dialog.dismiss()
                deleteGeneratedData(installApk)
            }
            .show()
    }

    private fun deleteGeneratedData(installApk: File) {
        startBusy()
        action.text = "BORRANDO…"
        render(7, 7, 100, "Borrando ${Workspace.root().absolutePath}…")
        Thread({
            Workspace.deleteRoot()
            Workspace.deleteRuntime(applicationContext)
            val rootOk = !Workspace.root().exists()
            val runtimeOk = !Workspace.runtimeDir(applicationContext).exists()
            ui {
                finishBusy()
                packReady = false
                local.visibility = View.VISIBLE
                if (rootOk && runtimeOk) {
                    render(-1, -1, 0, "Carpeta borrada. Iniciando instalación del APK…")
                } else {
                    render(-1, -1, 0, "No se pudo borrar todo el contenido de la carpeta. Iniciando instalación del APK…")
                }
                installOrRequest(installApk)
            }
        }, "sa2-delete").start()
    }

    private fun installOrRequest(apk: File) {
        pendingInstallApk = apk
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            action.isEnabled = true
            action.text = "REINTENTAR INSTALACIÓN"
            render(-1, 7, 100,
                "Permite instalar aplicaciones desconocidas para SA2 Redux Builder y vuelve atrás para instalar el APK."
            )
            try {
                startActivityForResult(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    ),
                    REQ_INSTALL
                )
            } catch (t: Throwable) {
                render(-1, 7, 100, "No se pudo abrir el ajuste de instalación: ${t.message ?: t.toString()}")
            }
            return
        }
        launchInstaller(apk)
    }

    private fun launchInstaller(apk: File) {
        pendingInstallApk = null
        val uri = Uri.parse("content://${packageName}.apkprovider/${Uri.encode(apk.name)}")
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = ClipData.newRawUri(apk.name, uri)
        }
        try {
            startActivityForResult(intent, REQ_INSTALL)
        } catch (t: Throwable) {
            pendingInstallApk = apk
            action.isEnabled = true
            action.text = "INSTALAR APK GENERADA"
            render(-1, 7, 100, "No se pudo abrir el instalador de APK: ${t.message ?: t.toString()}")
        }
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
        when (requestCode) {
            Workspace.REQ_STORAGE -> {
                prepareStorage()
                if (pendingInstallApk == null) refreshIdle()
                if (Workspace.hasPermission(this) && !packReady && !busy) {
                    local.visibility = View.VISIBLE
                }
            }
            REQ_INSTALL -> {
                val pending = pendingInstallApk
                if (pending != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
                        action.isEnabled = true
                        action.text = "REINTENTAR INSTALACIÓN"
                        render(-1, 7, 100,
                            "Aún no está permitido instalar aplicaciones desconocidas. Actívalo y pulsa «REINTENTAR INSTALACIÓN»."
                        )
                    } else {
                        launchInstaller(pending)
                    }
                } else if (!busy) {
                    refreshIdle()
                }
            }
            REQ_PACK, REQ_ROM -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) {
                    if (requestCode == REQ_PACK) startLocalInstall(uri) else startBuild(uri)
                } else if (!busy) {
                    refreshIdle()
                }
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == Workspace.REQ_STORAGE) {
            prepareStorage()
            if (pendingInstallApk == null) refreshIdle()
        }
    }
}
