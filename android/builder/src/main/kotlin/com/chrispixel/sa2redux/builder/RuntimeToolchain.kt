package com.chrispixel.sa2redux.builder

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

object RuntimeToolchain {
    private val EXECUTABLES = listOf(
        "clang", "clang++", "ld.lld", "llvm-ar", "llvm-nm", "llvm-objcopy", "llvm-strip"
    )
    private val TOOLS = listOf("preproc", "redux_extract", "gbagfx")

    fun isReady(runtimeDir: File): Boolean {
        val bin = File(runtimeDir, "toolchain/bin")
        val tools = File(runtimeDir, "tools")
        val lib = File(runtimeDir, "toolchain/lib")
        if (lib.listFiles()?.any { it.isFile && it.name.contains(".so") } != true) return false
        return EXECUTABLES.all { File(bin, it).isFile } && TOOLS.all { File(tools, it).isFile }
    }

    fun prepare(packDir: File, runtimeDir: File, progress: (String) -> Unit) {
        val srcBin = File(packDir, "toolchain/bin")
        val srcLib = File(packDir, "toolchain/lib")
        val srcTools = File(packDir, "tools")
        val dstBin = File(runtimeDir, "toolchain/bin")
        val dstLib = File(runtimeDir, "toolchain/lib")
        val dstTools = File(runtimeDir, "tools")
        progress("Comprobando toolchain ejecutable interno…")
        for (name in EXECUTABLES) {
            copyIfNeeded(File(srcBin, name), File(dstBin, name), true)
        }
        val libs = srcLib.listFiles()
            ?.filter { it.isFile && it.name.contains(".so") }
            ?.sortedBy { it.name }
            ?: emptyList()
        if (libs.isEmpty()) throw IOException("Faltan librerías del toolchain en el pack.")
        for (src in libs) {
            copyIfNeeded(src, File(dstLib, src.name), false)
        }
        for (name in TOOLS) {
            copyIfNeeded(File(srcTools, name), File(dstTools, name), true)
        }
        progress("Toolchain ejecutable listo.")
    }

    private fun copyIfNeeded(src: File, dst: File, executable: Boolean) {
        if (!src.isFile) throw IOException("Falta ${src.absolutePath} en el pack de compilación.")
        if (!dst.isFile || dst.length() != src.length()) {
            dst.parentFile?.mkdirs()
            val tmp = File(dst.path + ".tmp")
            BufferedInputStream(FileInputStream(src)).use { inp ->
                BufferedOutputStream(FileOutputStream(tmp)).use { out ->
                    val buf = ByteArray(1024 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            if (dst.exists() && !dst.delete()) throw IOException("No se pudo reemplazar ${dst.name}")
            if (!tmp.renameTo(dst)) {
                tmp.copyTo(dst, true)
                tmp.delete()
            }
        }
        if (executable) dst.setExecutable(true, false)
    }
}
