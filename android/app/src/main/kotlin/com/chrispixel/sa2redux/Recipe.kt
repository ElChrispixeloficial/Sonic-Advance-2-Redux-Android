package com.chrispixel.sa2redux

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Arrays
import java.util.zip.GZIPInputStream

class Recipe(source: InputStream) {
    interface Progress {
        fun update(step: Int, percent: Int, detail: String)
    }

    val size: Int
    val romSha: ByteArray
    val libSha: ByteArray
    private val input: InputStream

    init {
        val d = DataInputStream(source)
        if (d.readInt() != 0x53415231) throw IOException("Receta dañada")
        size = d.readInt()
        romSha = ByteArray(20)
        libSha = ByteArray(20)
        d.readFully(romSha)
        d.readFully(libSha)
        input = source
    }

    companion object {
        fun hex(b: ByteArray): String {
            val sb = StringBuilder()
            for (x in b) sb.append(String.format("%02x", x.toInt() and 0xff))
            return sb.toString()
        }
    }

    fun build(rom: ByteArray, target: File, p: Progress) {
        p.update(1, 10, "Comprobando que sea Sonic Advance 2 (USA)…")
        if (!Arrays.equals(MessageDigest.getInstance("SHA-1").digest(rom), romSha))
            throw IOException("Ese archivo no es Sonic Advance 2 (USA) sin modificar.")

        val tmp = File(target.path + ".tmp")
        val sha = MessageDigest.getInstance("SHA-1")
        var done = 0
        var copied = 0
        var last = -1
        val buf = ByteArray(65536)
        val ops = DataInputStream(BufferedInputStream(GZIPInputStream(input)))
        val out = BufferedOutputStream(FileOutputStream(tmp))
        try {
            var op = ops.readByte().toInt()
            while (op != 0) {
                val n = ops.readInt()
                if (op == 1) {
                    val off = ops.readInt()
                    out.write(rom, off, n)
                    sha.update(rom, off, n)
                    copied += n
                } else {
                    var left = n
                    while (left > 0) {
                        val k = minOf(left, buf.size)
                        ops.readFully(buf, 0, k)
                        out.write(buf, 0, k)
                        sha.update(buf, 0, k)
                        left -= k
                    }
                }
                done += n
                val percent = 15 + (75L * done / size).toInt()
                if (percent != last) {
                    last = percent
                    p.update(2, percent, String.format("Armando el juego: %.1f de %.1f MB (%.1f MB de tu ROM)",
                            done / 1e6, size / 1e6, copied / 1e6))
                }
                op = ops.readByte().toInt()
            }
        } finally {
            out.close()
        }
        p.update(3, 95, "Verificando que todo quedó exacto…")
        if (done != size || !Arrays.equals(sha.digest(), libSha)) {
            tmp.delete()
            throw IOException("La verificación falló. Vuelve a compilar la app.")
        }
        tmp.renameTo(target)
        try { target.setExecutable(true, false) } catch (_: Exception) {}
        p.update(4, 100, "Listo. El juego quedó guardado en el teléfono.")
    }
}
