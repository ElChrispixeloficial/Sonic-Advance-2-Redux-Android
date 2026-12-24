package com.chrispixel.sa2redux;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class CrashLogger {
    public static final String PRIVATE_FILE = "crashlog.txt";
    public static final String PENDING_FILE = "crashlog_pending";
    public static final String NATIVE_RAW_FILE = "crash_native_raw.txt";
    public static final String REDUX_REL = "Redux/CrashLogs";
    public static final String TAG = "SA2ReduxCrash";

    private static final int RING_CAP = 80;
    private static final List<String> sRing = new ArrayList<>();
    private static Context sContext;

    private CrashLogger() {}

    public static void init(Context ctx)
    {
        sContext = ctx.getApplicationContext();
    }

    public static synchronized void event(String msg)
    {
        if (msg == null)
            return;
        addRing("[" + now() + "] " + msg.replace('\n', ' '));
        append(new File(sContext.getFilesDir(), PRIVATE_FILE), "[" + now() + "] " + msg + "\n");
        Log.i(TAG, msg);
    }

    public static synchronized List<String> ringSnapshot()
    {
        return new ArrayList<>(sRing);
    }

    private static void addRing(String msg)
    {
        sRing.add(msg);
        while (sRing.size() > RING_CAP)
            sRing.remove(0);
    }

    public static String now()
    {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
    }

    public static String stamp()
    {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
    }

    public static boolean hasAllFilesAccess()
    {
        if (sContext == null)
            return false;
        if (Build.VERSION.SDK_INT >= 30)
            return Environment.isExternalStorageManager();
        if (Build.VERSION.SDK_INT < 23)
            return true;
        return sContext.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static void requestAllFilesAccess(Activity activity)
    {
        if (hasAllFilesAccess())
            return;
        if (Build.VERSION.SDK_INT >= 30) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + activity.getPackageName()));
            try {
                activity.startActivity(intent);
            } catch (Exception e) {
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else {
            activity.requestPermissions(new String[] { Manifest.permission.WRITE_EXTERNAL_STORAGE }, 100);
        }
    }

    public static File getReduxCrashDir()
    {
        if (sContext == null)
            return new File("/storage/emulated/0/" + REDUX_REL);
        if (hasAllFilesAccess()) {
            File root = Environment.getExternalStorageDirectory();
            if (root != null) {
                File dir = new File(root, REDUX_REL);
                if (dir.mkdirs() || dir.isDirectory())
                    return dir;
            }
        }
        File external = sContext.getExternalFilesDir(null);
        if (external != null) {
            File dir = new File(external, REDUX_REL);
            dir.mkdirs();
            return dir;
        }
        File dir = new File(sContext.getFilesDir(), REDUX_REL);
        dir.mkdirs();
        return dir;
    }

    public static File getPrivateFile(String name)
    {
        return new File(sContext.getFilesDir(), name);
    }

    public static String deviceInfo()
    {
        String version = "?";
        try {
            PackageInfo info = sContext.getPackageManager().getPackageInfo(sContext.getPackageName(), 0);
            version = info.versionName + " (" + info.versionCode + ")";
        } catch (Exception ignored) {
        }
        return "fecha=" + now() + '\n'
                + "app=" + sContext.getPackageName() + " v" + version + '\n'
                + "android=" + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                + "device=" + Build.MANUFACTURER + ' ' + Build.MODEL + " / " + Build.HARDWARE + '\n'
                + "abi=" + Build.SUPPORTED_ABIS[0] + '\n'
                + "pid=" + android.os.Process.myPid() + '\n'
                + "acceso_todos_archivos=" + hasAllFilesAccess() + '\n'
                + "directorio_crashlogs=" + getReduxCrashDir().getAbsolutePath() + '\n';
    }

    public static synchronized void writeCrash(String title, String details)
    {
        StringBuilder sb = new StringBuilder();
        sb.append("\n=== ").append(title).append(" ===\n");
        sb.append(deviceInfo());
        sb.append("=== ULTIMOS EVENTOS (buffer circular Java) ===\n");
        for (String e : sRing)
            sb.append("  ").append(e).append('\n');
        sb.append("=== DETALLE ===\n").append(details);
        append(getPrivateFile(PRIVATE_FILE), sb.toString());
        File dir = getReduxCrashDir();
        writeAll(new File(dir, "crash_" + stamp() + ".txt"), sb.toString());
        append(new File(dir, "crashlog.txt"), sb.toString());
        Log.e(TAG, sb.toString());
    }

    public static void finalizePendingNativeCrash()
    {
        File pending = getPrivateFile(PENDING_FILE);
        if (!pending.exists())
            return;
        pending.delete();
        File rawFile = getPrivateFile(NATIVE_RAW_FILE);
        String symbolic = MainActivity.nativeSymbolicateRaw(rawFile.getAbsolutePath());
        String raw = readAll(rawFile);
        writeCrash("CRASH NATIVO (senal fatal)",
                "=== BACKTRACE CON SIMBOLOS ===\n" + symbolic
                        + "\n=== VOLCADO CRUDO (datos capturados en la senal) ===\n" + raw
                        + "\n=== LOGCAT DEL CIERRE ANTERIOR ===\n" + readLogcat(400));
        rawFile.delete();
    }

    public static List<File> getLogFiles()
    {
        List<File> files = new ArrayList<>();
        File priv = getPrivateFile(PRIVATE_FILE);
        if (priv.exists())
            files.add(priv);
        File dir = getReduxCrashDir();
        File[] list = dir.listFiles((d, name) -> name.endsWith(".txt"));
        if (list != null) {
            Arrays.sort(list, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            files.addAll(Arrays.asList(list));
        }
        return files;
    }

    public static void clearLogs()
    {
        getPrivateFile(PRIVATE_FILE).delete();
        getPrivateFile(NATIVE_RAW_FILE).delete();
        getPrivateFile(PENDING_FILE).delete();
        File dir = getReduxCrashDir();
        File[] list = dir.listFiles((d, name) -> name.endsWith(".txt"));
        if (list != null)
            for (File f : list)
                f.delete();
    }

    public static String readLogcat(int lines)
    {
        Process p = null;
        try {
            p = new ProcessBuilder("logcat", "-d", "-t", String.valueOf(lines))
                    .redirectErrorStream(true).start();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null)
                sb.append(line).append('\n');
            reader.close();
            return sb.toString();
        } catch (Throwable t) {
            return "(no se pudo leer logcat: " + t + ")\n";
        } finally {
            if (p != null)
                p.destroy();
        }
    }

    public static String readAll(File file)
    {
        StringBuilder sb = new StringBuilder();
        FileInputStream in = null;
        try {
            in = new FileInputStream(file);
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null)
                sb.append(line).append('\n');
            reader.close();
        } catch (Throwable t) {
            sb.append("(error leyendo ").append(file).append(": ").append(t).append(")\n");
        } finally {
            if (in != null)
                try { in.close(); } catch (Exception ignored) {}
        }
        return sb.toString();
    }

    public static synchronized void append(File file, String text)
    {
        FileOutputStream out = null;
        try {
            file.getParentFile().mkdirs();
            out = new FileOutputStream(file, true);
            OutputStreamWriter w = new OutputStreamWriter(out, StandardCharsets.UTF_8);
            w.write(text);
            w.flush();
        } catch (Throwable t) {
            Log.e(TAG, "No se pudo escribir " + file + ": " + t);
        } finally {
            if (out != null)
                try { out.close(); } catch (Exception ignored) {}
        }
    }

    public static synchronized void writeAll(File file, String text)
    {
        FileOutputStream out = null;
        try {
            file.getParentFile().mkdirs();
            out = new FileOutputStream(file, false);
            OutputStreamWriter w = new OutputStreamWriter(out, StandardCharsets.UTF_8);
            w.write(text);
            w.flush();
        } catch (Throwable t) {
            Log.e(TAG, "No se pudo escribir " + file + ": " + t);
        } finally {
            if (out != null)
                try { out.close(); } catch (Exception ignored) {}
        }
    }
}
