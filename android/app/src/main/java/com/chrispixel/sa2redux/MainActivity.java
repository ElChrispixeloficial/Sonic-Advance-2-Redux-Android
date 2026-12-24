package com.chrispixel.sa2redux;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.Button;
import android.widget.FrameLayout;
import org.libsdl.app.SDLActivity;

import java.io.File;

public class MainActivity extends SDLActivity {
    static {
        System.loadLibrary("SDL2");
        System.loadLibrary("main");
    }

    private static final int REQ_LEGACY_STORAGE = 100;
    private FrameLayout pad;

    private static native void nativeSetCrashDir(String internalDir);
    static native String nativeSymbolicateRaw(String rawPath);

    @Override
    protected void onCreate(Bundle state) {
        CrashLogger.init(this);
        installCrashHandler();
        nativeSetCrashDir(getFilesDir().getAbsolutePath());
        CrashLogger.requestAllFilesAccess(this);
        CrashLogger.event("=== INICIO DE SESION ===\n" + CrashLogger.deviceInfo());

        boolean pendingCrash = new File(getFilesDir(), CrashLogger.PENDING_FILE).exists();
        if (pendingCrash)
            CrashLogger.finalizePendingNativeCrash();

        super.onCreate(state);

        pad = new FrameLayout(this);
        int left = Gravity.BOTTOM | Gravity.LEFT, right = Gravity.BOTTOM | Gravity.RIGHT;
        add("◀", KeyEvent.KEYCODE_DPAD_LEFT, left, 10, 70);
        add("▶", KeyEvent.KEYCODE_DPAD_RIGHT, left, 130, 70);
        add("▲", KeyEvent.KEYCODE_DPAD_UP, left, 70, 130);
        add("▼", KeyEvent.KEYCODE_DPAD_DOWN, left, 70, 10);
        add("A", KeyEvent.KEYCODE_C, right, 10, 70);
        add("B", KeyEvent.KEYCODE_X, right, 80, 10);
        add("L", KeyEvent.KEYCODE_S, Gravity.TOP | Gravity.LEFT, 10, 10);
        add("R", KeyEvent.KEYCODE_D, Gravity.TOP | Gravity.RIGHT, 10, 10);
        add("START", KeyEvent.KEYCODE_ENTER, Gravity.TOP | Gravity.RIGHT, 100, 10);
        add("SEL", KeyEvent.KEYCODE_BACKSLASH, Gravity.TOP | Gravity.LEFT, 100, 10);
        addContentView(pad, new FrameLayout.LayoutParams(-1, -1));
        addDiagnosticsButton();
        CrashLogger.event("MainActivity.onCreate completado");
    }

    @Override
    protected void onResume() {
        super.onResume();
        CrashLogger.event("MainActivity.onResume: acceso_todos_archivos="
                + CrashLogger.hasAllFilesAccess());
    }

    @Override
    protected void onDestroy() {
        CrashLogger.event("MainActivity.onDestroy (cierre normal)");
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LEGACY_STORAGE) {
            boolean ok = grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            CrashLogger.event("permiso WRITE_EXTERNAL_STORAGE=" + (ok ? "CONCEDIDO" : "DENEGADO"));
        }
    }

    private void installCrashHandler() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, ex) -> {
            StringBuilder sb = new StringBuilder();
            sb.append("thread=").append(thread.getName()).append(" id=").append(thread.getId()).append('\n');
            sb.append("exception=").append(ex.getClass().getName()).append('\n');
            sb.append("message=").append(ex.getMessage()).append('\n');
            sb.append("stacktrace:\n");
            for (StackTraceElement e : ex.getStackTrace())
                sb.append("  at ").append(e.toString()).append('\n');
            Throwable cause = ex.getCause();
            int depth = 0;
            while (cause != null && depth++ < 10) {
                sb.append("caused by: ").append(cause.getClass().getName())
                  .append(": ").append(cause.getMessage()).append('\n');
                for (StackTraceElement e : cause.getStackTrace())
                    sb.append("  at ").append(e.toString()).append('\n');
                cause = cause.getCause();
            }
            sb.append("logcat (ultimas 300 lineas):\n").append(CrashLogger.readLogcat(300));
            CrashLogger.writeCrash("EXCEPCION JAVA NO CAPTURADA", sb.toString());
            Log.e(CrashLogger.TAG, sb.toString());
            if (previous != null)
                previous.uncaughtException(thread, ex);
            else
                System.exit(1);
        });
    }

    private void addDiagnosticsButton() {
        Button b = new Button(this);
        b.setText("⚙ Diag");
        b.setAlpha(0.6f);
        b.setFocusable(false);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(90), dp(44), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        p.topMargin = dp(6);
        b.setOnClickListener(v -> startActivity(new Intent(this, DiagnosticsActivity.class)));
        pad.addView(b, p);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void add(String text, final int key, int gravity, int x, int y) {
        Button b = new Button(this);
        b.setText(text);
        b.setAlpha(0.45f);
        b.setFocusable(false);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(text.length() > 1 ? 80 : 60), dp(60), gravity);
        if ((gravity & Gravity.RIGHT) == Gravity.RIGHT) p.rightMargin = dp(x); else p.leftMargin = dp(x);
        if ((gravity & Gravity.BOTTOM) == Gravity.BOTTOM) p.bottomMargin = dp(y); else p.topMargin = dp(y);
        b.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) SDLActivity.onNativeKeyDown(key);
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) SDLActivity.onNativeKeyUp(key);
            return true;
        });
        pad.addView(b, p);
    }
}
