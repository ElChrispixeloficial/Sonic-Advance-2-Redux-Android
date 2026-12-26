package com.chrispixel.sa2redux.builder;

import com.android.apksig.ApkSigner;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Reempaqueta la plantilla player con libmain.so y firma v1+v2 con apksig. */
public final class ApkUtil {
    public interface Progress {
        void update(int percent, String detail);
    }

    private ApkUtil() {}

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = input.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static boolean isSignature(String name) {
        String upper = name.toUpperCase(Locale.US);
        if (!upper.startsWith("META-INF/")) return false;
        return upper.endsWith(".SF") || upper.endsWith(".RSA") || upper.endsWith(".DSA")
                || upper.endsWith(".EC") || upper.equals("META-INF/MANIFEST.MF");
    }

    private static void addEntry(ZipOutputStream zos, String name, byte[] data, int method) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setMethod(method);
        if (method == ZipEntry.STORED) {
            CRC32 crc = new CRC32();
            crc.update(data);
            entry.setSize(data.length);
            entry.setCompressedSize(data.length);
            entry.setCrc(crc.getValue());
        }
        zos.putNextEntry(entry);
        zos.write(data);
        zos.closeEntry();
    }

    public static void repack(File template, File libmain, File out, Progress progress) throws IOException {
        if (!template.isFile()) throw new IOException("Falta la plantilla player");
        if (!libmain.isFile()) throw new IOException("Falta libmain.so");
        File parent = out.getParentFile();
        if (parent != null) parent.mkdirs();
        boolean hasSdl = false;
        int total;
        int done = 0;
        byte[] libBytes = readFile(libmain);
        try (ZipFile zf = new ZipFile(template)) {
            total = zf.size() + 1;
            try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(out)))) {
                Enumeration<? extends ZipEntry> en = zf.entries();
                while (en.hasMoreElements()) {
                    ZipEntry entry = en.nextElement();
                    String name = entry.getName();
                    if (entry.isDirectory()) {
                        done++;
                        continue;
                    }
                    if (isSignature(name)) {
                        done++;
                        continue;
                    }
                    if (name.equals("lib/arm64-v8a/libmain.so") || name.equals("assets/juego.sar")) {
                        done++;
                        continue;
                    }
                    if (name.equals("lib/arm64-v8a/libSDL2.so")) hasSdl = true;
                    byte[] data;
                    try (InputStream in = zf.getInputStream(entry)) {
                        data = readAll(in);
                    }
                    int method = entry.getMethod() == ZipEntry.STORED ? ZipEntry.STORED : ZipEntry.DEFLATED;
                    addEntry(zos, name, data, method);
                    done++;
                    if (progress != null && (done % 4 == 0 || done == total)) {
                        progress.update(done * 60 / total, "Empaquetando APK...");
                    }
                }
                if (!hasSdl) throw new IOException("La plantilla no incluye libSDL2.so");
                addEntry(zos, "lib/arm64-v8a/libmain.so", libBytes, ZipEntry.DEFLATED);
                if (progress != null) progress.update(60, "APK sin firmar listo");
            }
        }
    }

    private static byte[] readFile(File file) throws IOException {
        return readAll(new FileInputStream(file));
    }

    private static List<X509Certificate> loadChain(KeyStore ks, String alias) throws Exception {
        Certificate[] raw = ks.getCertificateChain(alias);
        if (raw == null || raw.length == 0) throw new IOException("Alias de firma no encontrado: " + alias);
        List<X509Certificate> chain = new ArrayList<>();
        for (Certificate c : raw) {
            if (!(c instanceof X509Certificate)) throw new IOException("Certificado de firma inválido");
            chain.add((X509Certificate) c);
        }
        return chain;
    }

    public static void sign(File unsigned, File keystore, String storePass, String alias, String keyPass,
                            File signed, Progress progress) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(keystore)) {
            ks.load(in, storePass.toCharArray());
        }
        PrivateKey key = (PrivateKey) ks.getKey(alias, keyPass.toCharArray());
        if (key == null) throw new IOException("Llave de firma no encontrada: " + alias);
        List<X509Certificate> chain = loadChain(ks, alias);
        ApkSigner.SignerConfig signerConfig =
                new ApkSigner.SignerConfig.Builder("SA2Builder", key, chain).build();
        if (progress != null) progress.update(65, "Firmando APK (v1 + v2)...");
        ApkSigner signer = new ApkSigner.Builder(Collections.singletonList(signerConfig))
                .setInputApk(unsigned)
                .setOutputApk(signed)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(false)
                .setV4SigningEnabled(false)
                .build();
        signer.sign();
        if (progress != null) progress.update(100, "APK firmada");
    }

    public static void repackAndSign(File template, File libmain, File keystore, String storePass,
                                     String alias, String keyPass, File out, Progress progress) throws Exception {
        File unsigned = new File(out.getParentFile(), out.getName() + ".unsigned.apk");
        if (unsigned.exists()) unsigned.delete();
        try {
            repack(template, libmain, unsigned, progress);
            sign(unsigned, keystore, storePass, alias, keyPass, out, progress);
        } finally {
            if (unsigned.exists()) unsigned.delete();
        }
    }
}
