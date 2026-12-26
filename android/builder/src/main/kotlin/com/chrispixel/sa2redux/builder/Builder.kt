package com.chrispixel.sa2redux.builder

import android.Manifest
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Properties
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class BuildResult(val apkName: String, val sarName: String, val location: String)

interface BuilderProgress {
    fun update(step: Int, percent: Int, detail: String)
}

class Builder(
    private val context: Context,
    private val packDir: File,
    private val workDir: File
) {
    private companion object {
        const val ROM_SHA1 = "7bcd6a07af7c894746fa28073fe0c0e34408022d"
        const val ROM_MAX = 32 * 1024 * 1024
        val RODATA_RE = Regex("\\.section[ \\t]*\\.rodata.*$")
        const val RODATA_NEW = ".section .data.rel.ro,\"aw\",%progbits"

        val SYSCALLS = listOf(
            "IntrWait", "RegisterRamReset", "Sqrt", "MusicPlayerOpen", "SoundBiasReset",
            "SoundDriverVSyncOn", "Mod", "VBlankIntrWait", "MusicPlayerStart", "SoundDriverVSyncOff",
            "HuffUnComp", "SoftResetExram", "MusicPlayerFadeOut", "LZ77UnCompWram", "SoundDriverMain",
            "SoundBiasChange", "LZ77UnCompVram", "ArcTan2", "MusicPlayerStop", "DivArm", "ModArm",
            "SoundDriverVSync", "SoundDriverInit", "BgAffineSet", "Diff8bitUnFilterWram", "MultiBoot",
            "MidiKey2Freq", "Div", "Diff8bitUnFilterVram", "ArcTan", "ObjAffineSet", "SoftResetRom",
            "SoundDriverMode", "RLUnCompWram", "BitUnPack", "SoundChannelClear", "CpuFastSet", "CpuSet",
            "Diff16bitUnFilter", "SoundBiasSet", "MusicPlayerContinue", "SoftReset", "RLUnCompVram"
        )

        val C_DEFS = listOf(
            "-DUSA", "-DGAME=GAME_SA2", "-DPLATFORM_GBA=0", "-DPLATFORM_SDL=1",
            "-DPLATFORM_WIN32=0", "-DCPU_ARCH_X86=0", "-DCPU_ARCH_ARM=0", "-DDEBUG=0",
            "-DPORTABLE=1", "-DTAS_TESTING=0", "-DENABLE_DECOMP_CREDITS=1",
            "-DTITLE_BAR=sa2.android"
        )
        val CPP_DEFS = listOf(
            "-DUSA", "-DGAME=GAME_SA2", "-DPLATFORM_GBA=0", "-DPLATFORM_SDL=1",
            "-DPLATFORM_WIN32=0", "-DCPU_ARCH_X86=0", "-DCPU_ARCH_ARM=0", "-DDEBUG=0",
            "-DPORTABLE=1", "-DTAS_TESTING=0", "-DENABLE_DECOMP_CREDITS=1"
        )
    }

    private val tc = File(packDir, "toolchain")
    private val tools = File(packDir, "tools")
    private val libs = File(packDir, "libs")
    private val sourceDir = File(packDir, "source")
    private val template = File(packDir, "player-template.apk")
    private val clang = File(tc, "bin/clang")
    private val clangxx = File(tc, "bin/clang++")
    private val ldLld = File(tc, "bin/ld.lld")
    private val llvmAr = File(tc, "bin/llvm-ar")
    private val llvmStrip = File(tc, "bin/llvm-strip")
    private val preproc = File(tools, "preproc")
    private val reduxExtract = File(tools, "redux_extract")
    private val gbagfxExe = File(tools, "gbagfx")
    private val tree = File(workDir, "tree")
    private val objDir = File(workDir, "obj")
    private val tmpDir = File(workDir, "tmp")
    private val emitLock = Any()

    private enum class Kind { C, S, CPP_RENDERER, CPP_ANDROID, SYS }

    private data class CompileUnit(
        val kind: Kind,
        val label: String,
        val src: File,
        val obj: File,
        val extra: String = ""
    )

    private data class Conv(val input: String, val output: String, val args: List<String>)

    private data class SavedFile(val name: String, val location: String)

    fun build(romUri: Uri, p: BuilderProgress): BuildResult {
        if (!PackInstaller.isReady(packDir)) throw IOException("El pack de compilación está incompleto.")
        resetWork()

        emit(1, 0f, "Leyendo y verificando tu ROM…", p)
        val rom = File(workDir, "baserom.gba")
        copyRom(romUri, rom)
        emit(1, 0.25f, "ROM USA verificada. Copiando fuentes…", p)
        copyTree(sourceDir, tree) { frac ->
            emit(1, 0.25f + 0.75f * frac, "Copiando fuentes del pack…", p)
        }
        emit(1, 1f, "Archivos preparados", p)

        emit(2, 0f, "Extrayendo recursos de la ROM…", p)
        runExtract(rom, p)
        emit(2, 1f, "Recursos extraídos", p)

        emit(3, 0f, "Convirtiendo gráficos y datos…", p)
        runConvert(p)
        emit(3, 1f, "Gráficos y datos convertidos", p)

        emit(4, 0f, "Preparando compilación…", p)
        val units = makeUnits()
        compileAll(units, p)
        emit(4, 1f, "Compilación terminada", p)

        emit(5, 0f, "Archivando syscalls…", p)
        val libMain = File(workDir, "libmain.so")
        link(units, libMain, p)
        emit(5, 1f, "libmain.so lista", p)

        emit(6, 0f, "Generando juego.sar…", p)
        val sarFile = File(workDir, "juego.sar")
        val stats = Sar.create(libMain, rom, sarFile) { pct ->
            emit(6, pct / 100f, "Generando juego.sar: $pct %", p)
        }
        emit(6, 1f, "juego.sar listo (${"%.1f".format(stats.fromRom / 1e6)} MB salen de la ROM)", p)

        emit(7, 0f, "Empaquetando APK…", p)
        val props = Properties()
        FileInputStream(File(packDir, "signing.properties")).use { props.load(it) }
        val storeFile = File(packDir, props.getProperty("storeFile") ?: "signing.p12")
        val storePass = props.getProperty("storePassword") ?: ""
        val alias = props.getProperty("keyAlias") ?: ""
        val keyPass = props.getProperty("keyPassword") ?: storePass
        val outApk = File(workDir, "player-signed.apk")
        ApkUtil.repackAndSign(template, libMain, storeFile, storePass, alias, keyPass, outApk) { pct, detail ->
            emit(7, 0.86f * (pct.coerceIn(0, 100) / 100f), detail, p)
        }
        emit(7, 0.88f, "Guardando APK en Descargas…", p)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val apk = saveToDownloads(outApk, "SA2Redux-$stamp.apk", "application/vnd.android.package-archive")
        emit(7, 0.94f, "Guardando juego.sar en Descargas…", p)
        val sar = saveToDownloads(sarFile, "juego.sar", "application/octet-stream")
        emit(7, 1f, "Listo: APK y juego.sar guardados en ${apk.location}", p)
        return BuildResult(apk.name, sar.name, apk.location)
    }

    private fun emit(step: Int, fraction: Float, detail: String, p: BuilderProgress) {
        val (start, end) = when (step) {
            1 -> 0 to 3
            2 -> 3 to 15
            3 -> 15 to 23
            4 -> 23 to 86
            5 -> 86 to 93
            6 -> 93 to 97
            7 -> 97 to 100
            else -> 0 to 100
        }
        val pct = start + ((end - start) * fraction.coerceIn(0f, 1f)).toInt()
        synchronized(emitLock) { p.update(step, pct, detail) }
    }

    private fun resetWork() {
        if (workDir.exists()) workDir.deleteRecursively()
        if (!workDir.mkdirs()) throw IOException("No se pudo crear la carpeta de trabajo")
        if (!tree.mkdirs() || !objDir.mkdirs() || !tmpDir.mkdirs()) {
            throw IOException("No se pudo preparar la carpeta de trabajo")
        }
    }

    private fun copyRom(uri: Uri, dst: File) {
        val digest = MessageDigest.getInstance("SHA-1")
        var total = 0L
        val buf = ByteArray(65536)
        val inp = context.contentResolver.openInputStream(uri)
            ?: throw IOException("No se pudo abrir la ROM elegida")
        inp.use { input ->
            BufferedOutputStream(FileOutputStream(dst)).use { out ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > ROM_MAX) throw IOException("Ese archivo es demasiado grande para ser la ROM.")
                    digest.update(buf, 0, n)
                    out.write(buf, 0, n)
                }
            }
        }
        val sha = hex(digest.digest())
        if (sha != ROM_SHA1) {
            dst.delete()
            throw IOException("Esa ROM no es Sonic Advance 2 (USA) sin modificar (SHA-1 no coincide).")
        }
    }

    private fun copyTree(src: File, dst: File, progress: (Float) -> Unit) {
        if (!src.isDirectory) throw IOException("Falta la carpeta de fuentes del pack")
        val files = ArrayList<File>()
        fun collect(dir: File) {
            val kids = dir.listFiles() ?: return
            for (f in kids) {
                if (f.isDirectory) collect(f) else files.add(f)
            }
        }
        collect(src)
        val total = files.size.coerceAtLeast(1)
        if (!dst.mkdirs() && !dst.isDirectory) throw IOException("No se pudo crear el árbol de trabajo")
        var done = 0
        val buf = ByteArray(65536)
        for (f in files) {
            val rel = relPath(f, src)
            val out = File(dst, rel)
            out.parentFile?.mkdirs()
            BufferedInputStream(FileInputStream(f)).use { inp ->
                BufferedOutputStream(FileOutputStream(out)).use { o ->
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        o.write(buf, 0, n)
                    }
                }
            }
            done++
            if (done % 16 == 0 || done == files.size) progress(done.toFloat() / total)
        }
    }

    private fun runExtract(rom: File, p: BuilderProgress) {
        val cmd = listOf(
            reduxExtract.absolutePath, rom.absolutePath,
            File(tree, "tools/redux_extract/data").absolutePath, tree.absolutePath
        )
        val pb = processBuilder(cmd, tree, true)
        val proc = try {
            pb.start()
        } catch (e: IOException) {
            throw IOException("No se pudo ejecutar redux_extract: ${e.message}")
        }
        val logTail = StringBuilder()
        val seg = StringBuilder()
        var lastPct = -1
        fun consume(text: String) {
            if (text.isBlank()) return
            val m = Regex("\\[\\s*(\\d+)%\\]").find(text)
            if (m != null) {
                val pct = m.groupValues[1].toInt().coerceIn(0, 100)
                if (pct != lastPct) {
                    lastPct = pct
                    emit(2, pct / 100f, "Extrayendo recursos: $pct %", p)
                }
            }
            logTail.append(text).append('\n')
            if (logTail.length > 4000) logTail.delete(0, logTail.length - 4000)
        }
        try {
            val reader = proc.inputStream.bufferedReader(Charsets.UTF_8)
            val buf = CharArray(4096)
            while (true) {
                val n = reader.read(buf)
                if (n < 0) break
                for (i in 0 until n) {
                    val ch = buf[i]
                    if (ch == '\r' || ch == '\n') {
                        consume(seg.toString())
                        seg.setLength(0)
                    } else if (ch >= ' ') {
                        seg.append(ch)
                    }
                }
            }
            consume(seg.toString())
            val code = proc.waitFor()
            if (code != 0) {
                throw IOException("La extracción de la ROM falló (código $code):\n${tailOf(logTail.toString().trim())}")
            }
        } catch (e: InterruptedException) {
            proc.destroy()
            Thread.currentThread().interrupt()
            throw IOException("Extracción interrumpida")
        }
        if (!File(tree, "graphics/sa2").isDirectory || !File(tree, "sound/sa2").isDirectory) {
            throw IOException("La ROM no produjo los recursos esperados.")
        }
    }

    private fun runConvert(p: BuilderProgress) {
        val convs = ArrayList<Conv>()
        val tilemapNames = listOf(
            "credits_sa2_logo_en", "credits_sa2_logo_jp", "sa2_logo_en",
            "sa2_logo_jp", "sa2_title_logo_jp"
        )
        for (name in tilemapNames) {
            val base = "data/sa2/tilemaps/$name/tiles"
            convs.add(Conv("$base.png", "$base.4bpp", listOf("-ignore_trailing")))
        }
        convs.add(Conv(
            "graphics/sa2/tilesets/debug_ascii.png",
            "graphics/sa2/tilesets/debug_ascii.4bpp",
            listOf("-ignore_trailing")
        ))
        convs.add(Conv(
            "graphics/sa2/obj_tiles/4bpp/anim_logos/f000.png",
            "graphics/sa2/obj_tiles/4bpp/anim_logos/f000.4bpp",
            listOf("-split_into_oam_shapes")
        ))
        convs.add(Conv(
            "graphics/sa2/obj_tiles/4bpp/anim_logos/f001.png",
            "graphics/sa2/obj_tiles/4bpp/anim_logos/f001.4bpp",
            listOf("-split_into_oam_shapes")
        ))

        val bootstrap = File(tree, "multi_boot/subgame_bootstrap/subgame_bootstrap.gba")
        if (!bootstrap.exists()) {
            bootstrap.parentFile?.mkdirs()
            bootstrap.writeText("1")
        }
        val loader = File(tree, "multi_boot/programs/subgame_loader/subgame_loader.bin")
        loader.parentFile?.mkdirs()
        loader.writeText("1")
        val rings = File(tree, "multi_boot/collect_rings/mb_signed_collect_rings.gba")
        rings.parentFile?.mkdirs()
        rings.writeText("1")
        convs.add(Conv(
            "multi_boot/programs/subgame_loader/subgame_loader.bin",
            "multi_boot/programs/subgame_loader/subgame_loader.bin.lz",
            emptyList()
        ))
        convs.add(Conv(
            "multi_boot/collect_rings/mb_signed_collect_rings.gba",
            "multi_boot/collect_rings/mb_signed_collect_rings.gba.lz",
            emptyList()
        ))

        var i = 0
        for (c in convs) {
            i++
            gbagfx(c.input, c.output, c.args)
            emit(3, i.toFloat() / convs.size, "Convirtiendo ${File(c.input).name} ($i/${convs.size})…", p)
        }
    }

    private fun gbagfx(input: String, output: String, args: List<String>) {
        val inp = File(tree, input)
        val out = File(tree, output)
        if (!inp.isFile) throw IOException("Falta recurso para convertir: $input")
        out.parentFile?.mkdirs()
        val cmd = mutableListOf(gbagfxExe.absolutePath, inp.absolutePath, out.absolutePath)
        cmd.addAll(args)
        runCapture(cmd, tree, "gbagfx ${inp.name}")
        if (!out.isFile) throw IOException("gbagfx no generó ${out.name}")
    }

    private fun makeUnits(): List<CompileUnit> {
        val units = ArrayList<CompileUnit>()
        val srcRoot = File(tree, "src")
        val cFiles = ArrayList<File>()
        fun collectC(dir: File) {
            val kids = dir.listFiles() ?: return
            for (f in kids) {
                if (f.isDirectory) collectC(f) else if (f.name.endsWith(".c")) cFiles.add(f)
            }
        }
        collectC(srcRoot)
        cFiles.sortBy { relPath(it, tree) }
        for (f in cFiles) {
            val rel = relPath(f, tree)
            if (rel.contains("platform/win32/") || rel.contains("platform/ps2/") ||
                rel.contains("/sa1/") || rel.endsWith(".inc.c") ||
                rel.endsWith("compressed/roms.c")) continue
            units.add(CompileUnit(Kind.C, rel, f, File(objDir, "$rel.o")))
        }
        val dataFiles = File(tree, "data/sa2").listFiles()
            ?.filter { it.isFile && it.name.endsWith(".s") }?.sortedBy { it.name } ?: emptyList()
        for (f in dataFiles) {
            val rel = relPath(f, tree)
            units.add(CompileUnit(Kind.S, rel, f, File(objDir, "$rel.o")))
        }
        val songFiles = ArrayList<File>()
        fun collectSongs(dir: File) {
            val kids = dir.listFiles() ?: return
            for (f in kids) {
                if (f.isDirectory) collectSongs(f) else if (f.name.endsWith(".s")) songFiles.add(f)
            }
        }
        collectSongs(File(tree, "sound/sa2/songs"))
        songFiles.sortBy { relPath(it, tree) }
        for (f in songFiles) {
            val rel = relPath(f, tree)
            units.add(CompileUnit(Kind.S, rel, f, File(objDir, "$rel.o")))
        }
        val renderer = File(tree, "src/platform/shared/video/gpsp_renderer.cc")
        if (!renderer.isFile) throw IOException("Falta gpsp_renderer.cc en el pack")
        units.add(CompileUnit(Kind.CPP_RENDERER, "src/platform/shared/video/gpsp_renderer.cc",
            renderer, File(objDir, "gpsp_renderer.o")))
        val androidMain = File(tree, "android_main.cpp")
        if (!androidMain.isFile) throw IOException("Falta android_main.cpp en el pack")
        units.add(CompileUnit(Kind.CPP_ANDROID, "android_main.cpp", androidMain, File(objDir, "android_main.o")))
        for (call in SYSCALLS) {
            val src = File(tree, "libagbsyscall/libagbsyscall.c")
            units.add(CompileUnit(Kind.SYS, "syscall $call", src, File(objDir, "syscall/$call.o"), call))
        }
        return units
    }

    private fun compileAll(units: List<CompileUnit>, p: BuilderProgress) {
        val total = units.size
        if (total == 0) throw IOException("No hay fuentes para compilar")
        val cores = Runtime.getRuntime().availableProcessors()
        val workers = Math.max(1, Math.min(4, cores / 2))
        val pool = Executors.newFixedThreadPool(workers) { r ->
            Thread(r, "sa2-cc").apply { isDaemon = true }
        }
        val comp = ExecutorCompletionService<CompileUnit>(pool)
        val aborted = AtomicBoolean(false)
        for (u in units) {
            comp.submit(Callable {
                if (aborted.get()) return@Callable u
                compileUnit(u)
                u
            })
        }
        var done = 0
        try {
            while (done < total) {
                val fut = comp.take()
                val u = try {
                    fut.get()
                } catch (e: ExecutionException) {
                    aborted.set(true)
                    throw (e.cause ?: e)
                }
                done++
                emit(4, done.toFloat() / total, "Compilando $done/$total ($workers hilos): ${u.label}", p)
            }
        } catch (e: InterruptedException) {
            aborted.set(true)
            Thread.currentThread().interrupt()
            throw IOException("Compilación interrumpida")
        } finally {
            aborted.set(true)
            pool.shutdownNow()
            try {
                pool.awaitTermination(3, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun baseFlags(): MutableList<String> = mutableListOf(
        "--target=aarch64-linux-android24",
        "--sysroot=${File(tc, "sysroot").absolutePath}",
        "-resource-dir=${File(tc, "lib/clang/21").absolutePath}",
        "-O2", "-fPIC", "-fsigned-char", "-fno-strict-aliasing", "-fwrapv", "-w"
    )

    private fun compileUnit(u: CompileUnit) {
        val sdlInc = "-I${File(tree, "android/SDL2/include").absolutePath}"
        val quoteInc = listOf("-iquote", File(tree, "include").absolutePath)
        val iFile = File(u.obj.path + ".i")
        val ppFile = File(u.obj.path + ".pp")
        val sFile = File(u.obj.path + ".s")
        u.obj.parentFile?.mkdirs()
        try {
            when (u.kind) {
                Kind.C -> {
                    val mainFlags = if (u.label.endsWith("pret_sdl/sdl2.c")) {
                        listOf("-DSDL_MAIN_HANDLED", "-Dmain=sa2_main")
                    } else emptyList()
                    val cflags = baseFlags() + sdlInc + quoteInc + C_DEFS + mainFlags
                    runCapture(cflags + listOf("-E", u.src.absolutePath, "-o", iFile.absolutePath),
                        tree, "clang -E ${u.label}")
                    runToFile(listOf(preproc.absolutePath, iFile.absolutePath, "sdl", ""),
                        tree, ppFile, "preproc ${u.label}")
                    runCapture(baseFlags() + sdlInc + listOf(
                        "-x", "c", "-c", ppFile.absolutePath, "-o", u.obj.absolutePath
                    ), tree, "clang ${u.label}")
                }
                Kind.S -> {
                    runToFile(listOf(preproc.absolutePath, u.src.absolutePath, "sdl", ""),
                        tree, ppFile, "preproc ${u.label}")
                    runCapture(baseFlags() + sdlInc + C_DEFS + listOf(
                        "-E", "-P", "-x", "assembler-with-cpp", ppFile.absolutePath, "-o", iFile.absolutePath
                    ), tree, "clang -E asm ${u.label}")
                    iFile.bufferedReader(Charsets.UTF_8).use { inp ->
                        sFile.bufferedWriter(Charsets.UTF_8).use { out ->
                            var first = true
                            inp.forEachLine { line ->
                                if (!first) out.newLine()
                                first = false
                                out.write(line.replace(RODATA_RE, RODATA_NEW))
                            }
                        }
                    }
                    runCapture(baseFlags() + sdlInc + listOf(
                        "-I${tree.absolutePath}", "-I${File(tree, "sound").absolutePath}",
                        "-c", "-x", "assembler", sFile.absolutePath, "-o", u.obj.absolutePath
                    ), tree, "clang asm ${u.label}")
                }
                Kind.CPP_RENDERER -> {
                    val cmd = mutableListOf(clangxx.absolutePath)
                    cmd.addAll(baseFlags())
                    cmd.addAll(listOf("-fno-rtti", "-fno-exceptions", "-std=c++11",
                        "-iquote", File(tree, "include").absolutePath))
                    cmd.addAll(CPP_DEFS)
                    cmd.addAll(listOf("-c", u.src.absolutePath, "-o", u.obj.absolutePath))
                    runUnit(cmd, tree, u)
                }
                Kind.CPP_ANDROID -> {
                    val cmd = mutableListOf(clangxx.absolutePath)
                    cmd.addAll(baseFlags())
                    cmd.addAll(listOf(sdlInc, "-I${File(tree, "include").absolutePath}",
                        "-fno-rtti", "-fno-exceptions", "-std=c++11"))
                    cmd.addAll(CPP_DEFS)
                    cmd.addAll(listOf("-c", u.src.absolutePath, "-o", u.obj.absolutePath))
                    runUnit(cmd, tree, u)
                }
                Kind.SYS -> {
                    val cmd = mutableListOf(clang.absolutePath)
                    cmd.addAll(baseFlags())
                    cmd.addAll(listOf(sdlInc, "-iquote", File(tree, "include").absolutePath,
                        "-DPORTABLE=1", "-DCPU_ARCH_X86=0", "-DL_${u.extra}",
                        "-c", u.src.absolutePath, "-o", u.obj.absolutePath))
                    runUnit(cmd, tree, u)
                }
            }
            if (!u.obj.isFile || u.obj.length() == 0L) throw IOException("No se generó ${u.label}")
        } finally {
            iFile.delete()
            ppFile.delete()
            sFile.delete()
        }
    }

    private fun runUnit(cmd: List<String>, cwd: File, u: CompileUnit) {
        runCapture(cmd, cwd, "clang ${u.label}")
    }

    private fun link(units: List<CompileUnit>, libMain: File, p: BuilderProgress) {
        val sysObjs = units.filter { it.kind == Kind.SYS }.map { it.obj }
        val libA = File(workDir, "libagbsyscall.a")
        val arCmd = mutableListOf(llvmAr.absolutePath, "rcs", libA.absolutePath)
        arCmd.addAll(sysObjs.map { it.absolutePath })
        runCapture(arCmd, workDir, "llvm-ar")
        emit(5, 0.2f, "Enlazando libmain.so…", p)

        val linkObjs = units.filter { it.kind != Kind.SYS }.map { it.obj }
        val rsp = File(workDir, "objs.rsp")
        rsp.bufferedWriter(Charsets.UTF_8).use { w ->
            for (o in linkObjs) {
                w.write(o.absolutePath)
                w.newLine()
            }
        }
        val cmd = mutableListOf(
            clangxx.absolutePath,
            "--target=aarch64-linux-android24",
            "--sysroot=${File(tc, "sysroot").absolutePath}",
            "-resource-dir=${File(tc, "lib/clang/21").absolutePath}",
            "-shared", "-fPIC",
            "-Wl,-soname,libmain.so",
            "-Wl,-Bsymbolic",
            "-Wl,--no-undefined-version",
            "-Wl,--fatal-warnings",
            "-Wl,--build-id=sha1",
            "-Wl,--no-rosegment",
            "-nostdlib++",
            "-o", libMain.absolutePath,
            "@${rsp.absolutePath}",
            libA.absolutePath,
            "-L${File(tc, "lib").absolutePath}",
            "-L${libs.absolutePath}",
            "-L/system/lib64",
            "-l:libSDL2.so", "-llog", "-landroid", "-lm", "-ldl"
        )
        runCapture(cmd, workDir, "Enlazando libmain.so")
        if (!libMain.isFile || libMain.length() < 1024) throw IOException("No se generó libmain.so")
        emit(5, 0.65f, "Optimizando libmain.so…", p)
        runCapture(listOf(llvmStrip.absolutePath, "--strip-all", libMain.absolutePath), workDir, "llvm-strip")
        val magic = ByteArray(4)
        FileInputStream(libMain).use { it.read(magic) }
        val b0 = magic[0].toInt() and 0xff
        val b1 = magic[1].toInt() and 0xff
        val b2 = magic[2].toInt() and 0xff
        val b3 = magic[3].toInt() and 0xff
        if (b0 != 0x7f || b1 != 0x45 || b2 != 0x4c || b3 != 0x46) {
            throw IOException("libmain.so no es un ELF válido")
        }
        emit(5, 0.95f, "libmain.so lista (${"%.1f".format(libMain.length() / 1e6)} MB)", p)
    }

    private fun processBuilder(cmd: List<String>, cwd: File, mergeError: Boolean): ProcessBuilder {
        val pb = ProcessBuilder(cmd)
        pb.directory(cwd)
        if (mergeError) pb.redirectErrorStream(true)
        val env = pb.environment()
        env.clear()
        env["PATH"] = File(tc, "bin").absolutePath + ":/system/bin:/system/xbin"
        env["HOME"] = workDir.absolutePath
        env["TMPDIR"] = tmpDir.absolutePath
        env["LC_ALL"] = "C"
        env["LANG"] = "C"
        return pb
    }

    private fun runCapture(cmd: List<String>, cwd: File, label: String): String {
        val pb = processBuilder(cmd, cwd, true)
        val proc = try {
            pb.start()
        } catch (e: IOException) {
            throw IOException("No se pudo ejecutar $label: ${e.message}")
        }
        try {
            val out = proc.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            val code = proc.waitFor()
            if (code != 0) {
                throw IOException("$label falló (código $code):\n${tailOf(out.trim())}")
            }
            return out
        } catch (e: InterruptedException) {
            proc.destroy()
            Thread.currentThread().interrupt()
            throw IOException("$label interrumpido")
        }
    }

    private fun runToFile(cmd: List<String>, cwd: File, outFile: File, label: String) {
        outFile.parentFile?.mkdirs()
        val pb = processBuilder(cmd, cwd, true)
        pb.redirectOutput(outFile)
        val proc = try {
            pb.start()
        } catch (e: IOException) {
            throw IOException("No se pudo ejecutar $label: ${e.message}")
        }
        try {
            val code = proc.waitFor()
            if (code != 0) {
                throw IOException("$label falló (código $code):\n${tailFileOf(outFile)}")
            }
        } catch (e: InterruptedException) {
            proc.destroy()
            Thread.currentThread().interrupt()
            throw IOException("$label interrumpido")
        }
    }

    private fun saveToDownloads(src: File, displayName: String, mime: String): SavedFile {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SA2Redux")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("No se pudo crear el archivo en Descargas")
            try {
                val out = resolver.openOutputStream(uri)
                    ?: throw IOException("No se pudo escribir en Descargas")
                copyTo(src, out)
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                try { resolver.delete(uri, null, null) } catch (_: Exception) {}
                throw e
            }
            val actual = queryName(resolver, uri) ?: displayName
            return SavedFile(actual, "Descargas/SA2Redux")
        }
        val hasPerm = context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
        val dir: File
        val label: String
        if (hasPerm) {
            dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SA2Redux")
            label = "Descargas/SA2Redux"
        } else {
            dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "SA2Redux")
            label = "Android/data/${context.packageName}/files/Download/SA2Redux"
        }
        if (!dir.exists() && !dir.mkdirs()) throw IOException("No se pudo crear $label")
        val dest = File(dir, displayName)
        FileOutputStream(dest).use { out -> copyTo(src, out) }
        try {
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mime), null)
        } catch (_: Exception) {}
        return SavedFile(dest.name, label)
    }

    private fun queryName(resolver: ContentResolver, uri: Uri): String? {
        return try {
            resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun copyTo(src: File, out: OutputStream) {
        FileInputStream(src).use { inp ->
            val buf = ByteArray(65536)
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
        }
    }

    private fun relPath(file: File, root: File): String {
        return file.relativeTo(root).path.replace(File.separatorChar, '/')
    }

    private fun hex(bytes: ByteArray): String {
        val sb = StringBuilder()
        for (b in bytes) sb.append(String.format("%02x", b.toInt() and 0xff))
        return sb.toString()
    }

    private fun tailOf(text: String, max: Int = 1600): String {
        return if (text.length <= max) text else text.substring(text.length - max)
    }

    private fun tailFileOf(file: File, max: Int = 1600): String {
        return try {
            if (!file.exists()) return "(sin salida)"
            val len = file.length()
            val start = Math.max(0L, len - max)
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                val buf = ByteArray((len - start).toInt())
                raf.readFully(buf)
                buf.toString(Charsets.UTF_8).trim()
            }
        } catch (_: Exception) {
            "(sin salida)"
        }
    }
}
