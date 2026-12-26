package com.chrispixel.sa2redux

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.util.Log
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Date
import java.util.List
import java.util.Locale

object CrashLogger {
    const val PRIVATE_FILE = "crashlog.txt"
    const val PENDING_FILE = "crashlog_pending"
    const val NATIVE_RAW_FILE = "crash_native_raw.txt"
    const val REDUX_REL = "Redux/CrashLogs"
    const val TAG = "SA2ReduxCrash"

    private val ringCap = 80
    private val sRing = ArrayList<String>()
    private var sContext: Context? = null

    @Synchronized
    fun init(ctx: Context) {
        sContext = ctx.applicationContext
    }

    @Synchronized
    fun event(msg: String?) {
        if (msg == null) return
        val ctx = sContext ?: return
        addRing("[" + now() + "] " + msg.replace('\n', ' '))
        append(File(ctx.filesDir, PRIVATE_FILE), "[" + now() + "] " + msg + "\n")
        Log.i(TAG, msg)
    }

    @Synchronized
    fun ringSnapshot(): MutableList<String> {
        return ArrayList(sRing)
    }

    private fun addRing(msg: String) {
        sRing.add(msg)
        while (sRing.size > ringCap) sRing.removeAt(0)
    }

    fun now(): String {
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
    }

    fun stamp(): String {
        return SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    }

    fun hasAllFilesAccess(): Boolean {
        val ctx = sContext ?: return false
        return if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else if (Build.VERSION.SDK_INT < 23) {
            true
        } else {
            ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun requestAllFilesAccess(activity: Activity) {
        if (hasAllFilesAccess()) return
        if (Build.VERSION.SDK_INT >= 30) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:" + activity.packageName))
            try {
                activity.startActivity(intent)
            } catch (e: Exception) {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            activity.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 100)
        }
    }

    fun getReduxCrashDir(): File {
        val ctx = sContext
        if (ctx == null) return File("/storage/emulated/0/" + REDUX_REL)
        if (hasAllFilesAccess()) {
            val root = Environment.getExternalStorageDirectory()
            if (root != null) {
                val dir = File(root, REDUX_REL)
                if (dir.mkdirs() || dir.isDirectory()) return dir
            }
        }
        val external = ctx.getExternalFilesDir(null)
        if (external != null) {
            val dir = File(external, REDUX_REL)
            dir.mkdirs()
            return dir
        }
        val dir = File(ctx.filesDir, REDUX_REL)
        dir.mkdirs()
        return dir
    }

    fun getPrivateFile(name: String): File {
        val ctx = sContext ?: throw IllegalStateException("CrashLogger no inicializado")
        return File(ctx.filesDir, name)
    }

    fun deviceInfo(): String {
        val ctx = sContext ?: throw IllegalStateException("CrashLogger no inicializado")
        var version = "?"
        try {
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            version = info.versionName + " (" + info.versionCode + ")"
        } catch (_: Exception) {
        }
        val sb = StringBuilder()
        sb.append("fecha=").append(now()).append('\n')
        sb.append("app=").append(ctx.packageName).append(" v").append(version).append('\n')
        sb.append("android=").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        sb.append("device=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" / ").append(Build.HARDWARE).append('\n')
        sb.append("abi=").append(Build.SUPPORTED_ABIS[0]).append('\n')
        sb.append("pid=").append(android.os.Process.myPid()).append('\n')
        sb.append("acceso_todos_archivos=").append(hasAllFilesAccess()).append('\n')
        sb.append("directorio_crashlogs=").append(getReduxCrashDir().absolutePath).append('\n')
        return sb.toString()
    }

    @Synchronized
    fun writeCrash(title: String, details: String) {
        val sb = StringBuilder()
        sb.append("\n=== ").append(title).append(" ===\n")
        sb.append(deviceInfo())
        sb.append("=== ULTIMOS EVENTOS (buffer circular Java) ===\n")
        for (e in sRing) sb.append("  ").append(e).append('\n')
        sb.append("=== DETALLE ===\n").append(details)
        append(getPrivateFile(PRIVATE_FILE), sb.toString())
        val dir = getReduxCrashDir()
        writeAll(File(dir, "crash_" + stamp() + ".txt"), sb.toString())
        append(File(dir, "crashlog.txt"), sb.toString())
        Log.e(TAG, sb.toString())
    }

    fun finalizePendingNativeCrash() {
        val pending = getPrivateFile(PENDING_FILE)
        if (!pending.exists()) return
        pending.delete()
        val rawFile = getPrivateFile(NATIVE_RAW_FILE)
        val symbolic = MainActivity.nativeSymbolicateRaw(rawFile.absolutePath)
        val raw = readAll(rawFile)
        writeCrash("CRASH NATIVO (senal fatal)",
                "=== BACKTRACE CON SIMBOLOS ===\n" + symbolic
                        + "\n=== VOLCADO CRUDO (datos capturados en la senal) ===\n" + raw
                        + "\n=== LOGCAT DEL CIERRE ANTERIOR ===\n" + readLogcat(400))
        rawFile.delete()
    }

    fun getLogFiles(): MutableList<File> {
        val files = ArrayList<File>()
        val priv = getPrivateFile(PRIVATE_FILE)
        if (priv.exists()) files.add(priv)
        val dir = getReduxCrashDir()
        val list = dir.listFiles { _, name -> name.endsWith(".txt") }
        if (list != null) {
            for (f in list.sortedByDescending { it.lastModified() }) files.add(f)
        }
        return files
    }

    fun clearLogs() {
        getPrivateFile(PRIVATE_FILE).delete()
        getPrivateFile(NATIVE_RAW_FILE).delete()
        getPrivateFile(PENDING_FILE).delete()
        val dir = getReduxCrashDir()
        val list = dir.listFiles { d, name -> name.endsWith(".txt") }
        if (list != null)
            for (f in list) f.delete()
    }

    fun readLogcat(lines: Int): String {
        return try {
            val p = ProcessBuilder("logcat", "-d", "-t", lines.toString())
                    .redirectErrorStream(true).start()
            val reader = BufferedReader(InputStreamReader(p.inputStream, StandardCharsets.UTF_8))
            val sb = StringBuilder()
            var line: String?
            while (true) {
                line = reader.readLine()
                if (line == null) break
                sb.append(line).append('\n')
            }
            reader.close()
            p.destroy()
            sb.toString()
        } catch (t: Throwable) {
            "(no se pudo leer logcat: " + t + ")\n"
        }
    }

    fun readAll(file: File): String {
        return try {
            val sb = StringBuilder()
            val fis = FileInputStream(file)
            val reader = BufferedReader(InputStreamReader(fis, StandardCharsets.UTF_8))
            var line: String?
            while (true) {
                line = reader.readLine()
                if (line == null) break
                sb.append(line).append('\n')
            }
            reader.close()
            sb.toString()
        } catch (t: Throwable) {
            "(error leyendo " + file + ": " + t + ")\n"
        }
    }

    @Synchronized
    fun append(file: File, text: String) {
        var out: FileOutputStream? = null
        try {
            file.parentFile.mkdirs()
            out = FileOutputStream(file, true)
            val w = OutputStreamWriter(out, StandardCharsets.UTF_8)
            w.write(text)
            w.flush()
        } catch (t: Throwable) {
            Log.e(TAG, "No se pudo escribir " + file + ": " + t)
        } finally {
            try {
                out?.close()
            } catch (ignored: Exception) {
            }
        }
    }

    @Synchronized
    fun writeAll(file: File, text: String) {
        var out: FileOutputStream? = null
        try {
            file.parentFile.mkdirs()
            out = FileOutputStream(file, false)
            val w = OutputStreamWriter(out, StandardCharsets.UTF_8)
            w.write(text)
            w.flush()
        } catch (t: Throwable) {
            Log.e(TAG, "No se pudo escribir " + file + ": " + t)
        } finally {
            try {
                out?.close()
            } catch (ignored: Exception) {
            }
        }
    }
}
