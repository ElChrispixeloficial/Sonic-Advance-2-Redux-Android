package com.chrispixel.sa2redux.builder

import android.content.Context
import android.net.Uri
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

object PackInstaller {
    private const val PACK_ID = ".pack-id"
    private val REQUIRED = listOf(
        "toolchain/bin/clang",
        "toolchain/bin/clang++",
        "toolchain/bin/ld.lld",
        "toolchain/bin/llvm-ar",
        "toolchain/bin/llvm-strip",
        "toolchain/bin/llvm-objcopy",
        "tools/preproc",
        "tools/redux_extract",
        "tools/gbagfx",
        "libs/libSDL2.so",
        "source/android_main.cpp",
        "source/src/platform/shared/video/gpsp_renderer.cc",
        "player-template.apk",
        "signing.properties",
        "signing.p12"
    )

    fun isReady(packDir: File, expectedSha256: String = ""): Boolean {
        if (!File(packDir, "toolchain/lib").isDirectory) return false
        if (!REQUIRED.all { File(packDir, it).isFile }) return false
        val want = expectedSha256.trim().lowercase()
        if (want.isEmpty()) return true
        val id = File(packDir, PACK_ID)
        if (!id.isFile) return false
        return try {
            id.readText().trim().lowercase() == want
        } catch (_: Exception) {
            false
        }
    }

    fun downloadAndInstall(
        context: Context,
        packDir: File,
        urlString: String,
        expectedSha256: String,
        progress: (Int, String) -> Unit
    ) {
        if (urlString.isBlank()) throw IOException("La URL del pack no está configurada.")
        val zip = File(context.cacheDir, "sa2-pack-download.zip")
        if (zip.exists()) zip.delete()
        try {
            progress(0, "Conectando con el servidor…")
            val conn = openFollowingRedirects(urlString)
            val total = conn.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            var read = 0L
            var lastPct = -1
            var lastTime = 0L
            conn.inputStream.use { inp ->
                BufferedOutputStream(FileOutputStream(zip)).use { out ->
                    val buf = ByteArray(65536)
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        read += n
                        val now = System.currentTimeMillis()
                        if (now - lastTime > 200L || read == total) {
                            val pct = if (total > 0) ((read * 60L) / total).toInt().coerceIn(0, 60) else 5
                            if (pct != lastPct || now - lastTime > 500L || read == total) {
                                lastPct = pct
                                progress(pct, "Descargando pack: %.1f MB%s".format(
                                    read / 1e6,
                                    if (total > 0) " de %.1f MB".format(total / 1e6) else ""
                                ))
                            }
                            lastTime = now
                        }
                    }
                }
            }
            conn.disconnect()
            verifySha(digest.digest(), expectedSha256)
            progress(60, "Extrayendo pack…")
            extractAndInstall(zip, packDir, expectedSha256) { p, detail ->
                progress(60 + p * 40 / 100, detail)
            }
        } finally {
            if (zip.exists()) zip.delete()
        }
    }

    fun installFromUri(
        context: Context,
        packDir: File,
        uri: Uri,
        expectedSha256: String,
        progress: (Int, String) -> Unit
    ) {
        val zip = File(context.cacheDir, "sa2-pack-local.zip")
        if (zip.exists()) zip.delete()
        try {
            progress(0, "Copiando pack local…")
            val digest = MessageDigest.getInstance("SHA-256")
            var read = 0L
            var lastPct = -1
            val inp = context.contentResolver.openInputStream(uri)
                ?: throw IOException("No se pudo abrir el archivo ZIP")
            inp.use { input ->
                BufferedOutputStream(FileOutputStream(zip)).use { out ->
                    val buf = ByteArray(65536)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        read += n
                        val pct = (read / (1024 * 1024)).toInt().coerceIn(0, 20)
                        if (pct != lastPct) {
                            lastPct = pct
                            progress(pct, "Copiando pack local: %.1f MB".format(read / 1e6))
                        }
                    }
                }
            }
            verifySha(digest.digest(), expectedSha256)
            progress(20, "Extrayendo pack…")
            extractAndInstall(zip, packDir, expectedSha256) { p, detail ->
                progress(20 + p * 80 / 100, detail)
            }
        } finally {
            if (zip.exists()) zip.delete()
        }
    }

    private fun openFollowingRedirects(urlString: String): HttpURLConnection {
        var url = URL(urlString)
        var attempts = 0
        while (attempts < 6) {
            val c = url.openConnection() as HttpURLConnection
            c.connectTimeout = 30000
            c.readTimeout = 60000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "SA2ReduxBuilder/0.1")
            c.connect()
            val code = c.responseCode
            if (code in 200..299) return c
            if (code in 300..308) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrBlank()) throw IOException("Redirección sin destino (HTTP $code)")
                url = URL(url, loc)
                attempts++
                continue
            }
            c.disconnect()
            throw IOException("El servidor respondió HTTP $code")
        }
        throw IOException("Demasiadas redirecciones al descargar el pack")
    }

    private fun verifySha(digest: ByteArray, expected: String) {
        val want = expected.trim().lowercase()
        if (want.isEmpty()) return
        val got = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (got != want) throw IOException("El pack descargado no coincide con el SHA-256 esperado.")
    }

    private fun extractAndInstall(zip: File, packDir: File, expectedSha256: String, progress: (Int, String) -> Unit) {
        val parent = packDir.parentFile ?: throw IOException("Ruta de pack inválida")
        val tmp = File(parent, "sa2pack.tmp")
        if (tmp.exists()) tmp.deleteRecursively()
        if (!tmp.mkdirs()) throw IOException("No se pudo crear carpeta temporal del pack")
        try {
            var total = 0L
            ZipFile(zip).use { zf ->
                val en = zf.entries()
                while (en.hasMoreElements()) {
                    val e = en.nextElement()
                    if (!e.isDirectory && e.size > 0) total += e.size
                }
                if (total <= 0) total = 1
                var done = 0L
                var lastPct = -1
                var lastTime = 0L
                val en2 = zf.entries()
                while (en2.hasMoreElements()) {
                    val e = en2.nextElement()
                    val dest = File(tmp, e.name)
                    val rootPath = tmp.canonicalPath + File.separator
                    if (!dest.canonicalPath.startsWith(rootPath) && dest.canonicalPath != tmp.canonicalPath) {
                        throw IOException("Entrada ZIP insegura: ${e.name}")
                    }
                    if (e.isDirectory) {
                        dest.mkdirs()
                        continue
                    }
                    dest.parentFile?.mkdirs()
                    zf.getInputStream(e).use { inp ->
                        BufferedOutputStream(FileOutputStream(dest)).use { out ->
                            val buf = ByteArray(65536)
                            while (true) {
                                val n = inp.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                done += n
                                val now = System.currentTimeMillis()
                                if (now - lastTime > 250L) {
                                    lastTime = now
                                    val pct = ((done * 100L) / total).toInt().coerceIn(0, 99)
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        progress(pct, "Extrayendo pack: %.1f de %.1f MB".format(done / 1e6, total / 1e6))
                                    }
                                }
                            }
                        }
                    }
                    if (done >= total) progress(99, "Extrayendo pack…")
                }
            }
            var root = tmp
            if (!File(tmp, "toolchain").isDirectory) {
                val subs = tmp.listFiles()?.filter { it.isDirectory } ?: emptyList()
                if (subs.size == 1 && File(subs[0], "toolchain").isDirectory) root = subs[0]
            }
            setExecutable(root)
            if (!isReady(root)) throw IOException("El pack no tiene la estructura esperada (faltan archivos).")
            val want = expectedSha256.trim().lowercase()
            if (want.isNotEmpty()) File(root, PACK_ID).writeText(want + "\n")
            if (packDir.exists()) packDir.deleteRecursively()
            if (!root.renameTo(packDir)) throw IOException("No se pudo instalar el pack en ${packDir.absolutePath}")
            progress(100, "Pack listo")
        } finally {
            if (tmp.exists()) tmp.deleteRecursively()
        }
    }

    private fun setExecutable(root: File) {
        val bin = File(root, "toolchain/bin")
        bin.listFiles()?.forEach { if (it.isFile) it.setExecutable(true, false) }
        val tools = File(root, "tools")
        tools.listFiles()?.forEach { if (it.isFile) it.setExecutable(true, false) }
    }
}
