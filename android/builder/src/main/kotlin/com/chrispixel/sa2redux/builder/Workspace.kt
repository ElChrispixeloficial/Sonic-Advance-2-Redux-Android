package com.chrispixel.sa2redux.builder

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
    const val REQ_STORAGE = 13
    private const val ROOT_NAME = "Sonic compilation"

    fun root(): File = File(Environment.getExternalStorageDirectory(), ROOT_NAME)

    fun hasPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 30) {
            return try {
                val m = Environment::class.java.getMethod("isExternalStorageManager")
                m.invoke(null) as Boolean
            } catch (_: Exception) {
                false
            }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val write = context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            val read = context.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            if (!write || !read) return false
        }
        return canWriteRoot()
    }

    fun requestPermission(activity: Activity) {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val intent = Intent(
                    "android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION",
                    Uri.parse("package:" + activity.packageName)
                )
                activity.startActivityForResult(intent, REQ_STORAGE)
                return
            } catch (_: Exception) {
                try {
                    activity.startActivityForResult(
                        Intent("android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION"),
                        REQ_STORAGE
                    )
                    return
                } catch (_: Exception) {
                }
            }
        }
        val perms = mutableListOf<String>()
        if (activity.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            perms.add(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            activity.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            perms.add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (perms.isNotEmpty()) {
            activity.requestPermissions(perms.toTypedArray(), REQ_STORAGE)
        }
    }

    fun packDir(): File = File(root(), "pack")
    fun workDir(): File = File(root(), "work")
    fun outputDir(): File = File(root(), "output")
    fun runtimeDir(context: Context): File = File(context.filesDir, "runtime")

    fun ensureStructure(): Boolean {
        val dirs = listOf(root(), packDir(), workDir(), outputDir())
        for (dir in dirs) {
            if (!dir.exists() && !dir.mkdirs()) return false
        }
        return canWriteRoot()
    }

    fun requireStructure() {
        if (!ensureStructure()) {
            throw IOException("No se pudo crear o escribir en ${root().absolutePath}")
        }
    }

    fun deleteRoot() {
        val dir = root()
        if (dir.exists()) dir.deleteRecursively()
    }

    fun deleteRuntime(context: Context) {
        val dir = runtimeDir(context)
        if (dir.exists()) dir.deleteRecursively()
    }

    private fun canWriteRoot(): Boolean {
        val dir = root()
        if (!dir.exists() && !dir.mkdirs()) return false
        val probe = File(dir, ".sa2-write-test")
        return try {
            probe.writeText("ok")
            probe.delete()
            true
        } catch (_: Exception) {
            false
        }
    }
}
