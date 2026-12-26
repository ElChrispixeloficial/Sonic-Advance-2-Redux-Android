package com.chrispixel.sa2redux.builder;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.zip.GZIPOutputStream;

/** Genera juego.sar: receta que reconstruye libmain.so usando los datos que ya están en la ROM. */
public final class Sar {
    public interface Progress {
        void update(int percent);
    }

    public static final class Stats {
        public final int libSize;
        public final long fromRom;
        public final long sarSize;

        Stats(int libSize, long fromRom, long sarSize) {
            this.libSize = libSize;
            this.fromRom = fromRom;
            this.sarSize = sarSize;
        }
    }

    private static final int KEY = 16;
    private static final int STEP = 4;
    private static final int MIN = 24;
    private static final int BITS = 22;
    private static final int PROBES = 24;
    private static final int MAGIC = 0x53415231;

    private Sar() {}

    private static long hash(byte[] b, int p) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < KEY; i++) {
            h = (h ^ (b[p + i] & 0xffL)) * 0x100000001b3L;
        }
        return h;
    }

    private static boolean boring(byte[] b, int p) {
        int changes = 0;
        for (int i = 1; i < KEY; i++) {
            if (b[p + i] != b[p + i - 1]) changes++;
        }
        return changes < 2;
    }

    private static byte[] readFile(File file) throws IOException {
        long len = file.length();
        if (len > Integer.MAX_VALUE - 8) throw new IOException("Archivo demasiado grande: " + file);
        byte[] data = new byte[(int) len];
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            in.readFully(data);
        }
        return data;
    }

    private static void literal(DataOutputStream out, byte[] lib, int from, int to) throws IOException {
        if (to <= from) return;
        out.writeByte(2);
        out.writeInt(to - from);
        out.write(lib, from, to - from);
    }

    public static Stats create(File libFile, File romFile, File outFile, Progress progress) throws Exception {
        byte[] lib = readFile(libFile);
        byte[] rom = readFile(romFile);
        int tableSize = 1 << BITS;
        int[] index = new int[tableSize];
        if (progress != null) progress.update(0);

        for (int p = 0; p + KEY <= rom.length; p += STEP) {
            if (boring(rom, p)) continue;
            int slot = (int) (hash(rom, p) >>> (64 - BITS));
            for (int k = 0; k < PROBES; k++) {
                int x = (slot + k) & (tableSize - 1);
                if (index[x] == 0) {
                    index[x] = p + 1;
                    break;
                }
            }
            if ((p & 0x3ffff) == 0 && progress != null) {
                progress.update((int) (p * 20L / Math.max(1, rom.length)));
            }
        }
        if (progress != null) progress.update(20);

        MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
        File parent = outFile.getParentFile();
        if (parent != null) parent.mkdirs();
        int fromRom = 0;
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            DataOutputStream head = new DataOutputStream(fos);
            head.writeInt(MAGIC);
            head.writeInt(lib.length);
            head.write(sha1.digest(rom));
            head.write(sha1.digest(lib));
            head.flush();

            try (GZIPOutputStream gz = new GZIPOutputStream(new BufferedOutputStream(fos));
                 DataOutputStream ops = new DataOutputStream(gz)) {
                int lit = 0;
                int i = 0;
                while (i + KEY <= lib.length) {
                    if (!boring(lib, i)) {
                        int slot = (int) (hash(lib, i) >>> (64 - BITS));
                        int best = 0;
                        int bestS = 0;
                        int bestT = 0;
                        for (int k = 0; k < PROBES; k++) {
                            int t0 = index[(slot + k) & (tableSize - 1)] - 1;
                            if (t0 < 0) break;
                            int s = i;
                            int t = t0;
                            while (s > lit && t > 0 && lib[s - 1] == rom[t - 1]) {
                                s--;
                                t--;
                            }
                            int n = 0;
                            while (s + n < lib.length && t + n < rom.length && lib[s + n] == rom[t + n]) n++;
                            if (n > best && s + n > i + KEY - 1) {
                                best = n;
                                bestS = s;
                                bestT = t;
                            }
                        }
                        if (best >= MIN) {
                            literal(ops, lib, lit, bestS);
                            ops.writeByte(1);
                            ops.writeInt(best);
                            ops.writeInt(bestT);
                            fromRom += best;
                            i = lit = bestS + best;
                            continue;
                        }
                    }
                    i++;
                    if ((i & 0x1ffff) == 0 && progress != null) {
                        progress.update(20 + (int) (i * 78L / Math.max(1, lib.length)));
                    }
                }
                literal(ops, lib, lit, lib.length);
                ops.writeByte(0);
                ops.flush();
            }
        }
        if (progress != null) progress.update(100);
        return new Stats(lib.length, fromRom, outFile.length());
    }
}
