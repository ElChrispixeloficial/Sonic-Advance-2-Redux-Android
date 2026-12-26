package com.chrispixel.sa2redux.builder

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import java.io.File
import java.io.IOException

object Workspace {
    const val ROOT_NAME = "Sonic compilation"
    const val REQ_STORAGE = 20

    fun root(): File = File(Environment.getExternalStorageDirectory(), ROOT_NAME)
    fun packDir(): File = File(root(), "pack")
    fun workDir(): File = File(root(), "work")
    fun outputDir(): File = File(root(), "output")
    fun runtimeDir(context: Context): File = File(context.filesDir, "runtime")

    fun hasPermission(context: Context): Boolean {
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
                context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
        return granted || canWriteRoot()
    }

    private fun canWriteRoot(): Boolean {
        return try {
            val probe = File(Environment.getExternalStorageDirectory(), ".sa2_builder_probe_${System.nanoTime()}")
            if (probe.createNewFile()) {
                probe.delete()
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun requestPermission(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val app = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:" + activity.packageName)
            )
            try {
                activity.startActivityForResult(app, REQ_STORAGE)
            } catch (_: Exception) {
                try {
                    activity.startActivityForResult(
                        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION), REQ_STORAGE
                    )
                } catch (_: Exception) {
                }
            }
        } else {
            activity.requestPermissions(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ),
                REQ_STORAGE
            )
        }
    }

    fun ensureStructure(): Boolean {
        val dirs = listOf(root(), packDir(), workDir(), outputDir())
        return dirs.all { it.isDirectory || it.mkdirs() }
    }

    fun deleteRoot(): Boolean {
        val r = root()
        return !r.exists() || r.deleteRecursively()
    }

    fun requireStructure() {
        if (!ensureStructure()) {
            throw IOException("No se pudo crear la carpeta ${root().absolutePath}. Revisa el permiso de archivos.")
        }
    }
}
