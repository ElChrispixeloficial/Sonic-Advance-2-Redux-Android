import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.zip.GZIPOutputStream;

/** Crea la receta: libmain.so sin los bloques que ya están en la ROM.
 *  Uso: java Separar.java libmain.so rom.gba juego.sar */
public class Separar {
    static final int KEY = 16, STEP = 4, MIN = 24, BITS = 24, PROBES = 16;

    static long hash(byte[] b, int p) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < KEY; i++) h = (h ^ (b[p + i] & 0xff)) * 0x100000001b3L;
        return h;
    }

    static boolean boring(byte[] b, int p) { // relleno repetitivo
        int changes = 0;
        for (int i = 1; i < KEY; i++) if (b[p + i] != b[p + i - 1]) changes++;
        return changes < 2;
    }

    public static void main(String[] args) throws Exception {
        byte[] lib = Files.readAllBytes(Paths.get(args[0]));
        byte[] rom = Files.readAllBytes(Paths.get(args[1]));
        int[] index = new int[1 << BITS]; // posición en la ROM + 1
        for (int p = 0; p + KEY <= rom.length; p += STEP) {
            if (boring(rom, p)) continue;
            int slot = (int) (hash(rom, p) >>> (64 - BITS));
            for (int k = 0; k < PROBES; k++) {
                int x = (slot + k) & ((1 << BITS) - 1);
                if (index[x] == 0) { index[x] = p + 1; break; }
            }
        }

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream ops = new DataOutputStream(body);
        int lit = 0, i = 0;
        long fromRom = 0;
        while (i + KEY <= lib.length) {
            if (!boring(lib, i)) {
                int slot = (int) (hash(lib, i) >>> (64 - BITS));
                int best = 0, bestS = 0, bestT = 0;
                for (int k = 0; k < PROBES; k++) { // se queda con la coincidencia más larga
                    int t = index[(slot + k) & ((1 << BITS) - 1)] - 1;
                    if (t < 0) break;
                    int s = i;
                    while (s > lit && t > 0 && lib[s - 1] == rom[t - 1]) { s--; t--; }
                    int n = 0;
                    while (s + n < lib.length && t + n < rom.length && lib[s + n] == rom[t + n]) n++;
                    if (n > best && s + n > i + KEY - 1) { best = n; bestS = s; bestT = t; }
                }
                if (best >= MIN) {
                    literal(ops, lib, lit, bestS);
                    ops.writeByte(1); ops.writeInt(best); ops.writeInt(bestT);
                    fromRom += best;
                    i = lit = bestS + best;
                    continue;
                }
            }
            i++;
        }
        literal(ops, lib, lit, lib.length);
        ops.writeByte(0);

        try (OutputStream file = Files.newOutputStream(Paths.get(args[2]))) {
            DataOutputStream head = new DataOutputStream(file);
            head.writeInt(0x53415231); // "SAR1"
            head.writeInt(lib.length);
            head.write(MessageDigest.getInstance("SHA-1").digest(rom));
            head.write(MessageDigest.getInstance("SHA-1").digest(lib));
            head.flush();
            try (GZIPOutputStream gz = new GZIPOutputStream(file)) { body.writeTo(gz); }
        }
        System.out.printf("Receta creada. %.1f MB de %.1f MB salen de la ROM%n", fromRom / 1e6, lib.length / 1e6);
    }

    static void literal(DataOutputStream o, byte[] b, int from, int to) throws IOException {
        if (to <= from) return;
        o.writeByte(2); o.writeInt(to - from); o.write(b, from, to - from);
    }
}
