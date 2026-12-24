package com.chrispixel.sa2redux;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class DiagnosticsActivity extends Activity {
    private static final int REQ_EXPORT = 9001;
    private File mSelected;
    private TextView mStatus;
    private TextView mLog;
    private Spinner mFiles;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        CrashLogger.init(this);

        int pad = (int) (10 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        setContentView(root);

        mStatus = new TextView(this);
        mStatus.setTextSize(14);
        root.addView(mStatus);

        mFiles = new Spinner(this);
        root.addView(mFiles, new LinearLayout.LayoutParams(-1, -2));
        mFiles.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View v, int pos, long id) {
                List<File> files = CrashLogger.getLogFiles();
                if (pos >= 0 && pos < files.size()) {
                    mSelected = files.get(pos);
                    mLog.setText(CrashLogger.readAll(mSelected));
                }
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });

        ScrollView scroll = new ScrollView(this);
        mLog = new TextView(this);
        mLog.setTextSize(11);
        mLog.setTextIsSelectable(true);
        scroll.addView(mLog);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(buttons, new LinearLayout.LayoutParams(-1, -2));

        addButton(buttons, "Permiso todos los archivos", v -> CrashLogger.requestAllFilesAccess(this));
        addButton(buttons, "Actualizar", v -> reload());
        addButton(buttons, "Exportar", v -> exportSelected());
        addButton(buttons, "Compartir", v -> shareSelected());
        addButton(buttons, "Borrar", v -> confirmDelete());
        addButton(buttons, "Jugar", v -> finish());

        reload();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    private void addButton(LinearLayout parent, String text, android.view.View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(listener);
        parent.addView(b, new LinearLayout.LayoutParams(0, -2, 1f));
    }

    private void reload() {
        mStatus.setText("Acceso a todos los archivos: " + (CrashLogger.hasAllFilesAccess() ? "CONCEDIDO" : "NO CONCEDIDO")
                + "\nCarpeta: " + CrashLogger.getReduxCrashDir().getAbsolutePath());
        List<File> files = CrashLogger.getLogFiles();
        List<String> names = new ArrayList<>();
        for (File f : files)
            names.add(f.getName() + "  (" + f.getAbsolutePath() + ")");
        mFiles.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        if (!files.isEmpty()) {
            mSelected = files.get(0);
            mLog.setText(CrashLogger.readAll(mSelected));
        } else {
            mSelected = null;
            mLog.setText("Todavía no hay registros.");
        }
    }

    private void exportSelected() {
        if (mSelected == null) {
            Toast.makeText(this, "No hay ningún registro para exportar", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "SA2Redux_crashlog_" + CrashLogger.stamp() + ".txt");
        startActivityForResult(intent, REQ_EXPORT);
    }

    private void shareSelected() {
        if (mSelected == null) {
            Toast.makeText(this, "No hay ningún registro para compartir", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, "SA2 Redux Crashlog " + CrashLogger.stamp());
        intent.putExtra(Intent.EXTRA_TEXT, CrashLogger.readAll(mSelected));
        startActivity(Intent.createChooser(intent, "Compartir crashlog"));
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setTitle("Borrar registros")
                .setMessage("¿Borrar todos los crashlogs guardados?")
                .setPositiveButton("Borrar", (d, w) -> { CrashLogger.clearLogs(); reload(); })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_EXPORT || resultCode != RESULT_OK || data == null || data.getData() == null)
            return;
        Uri uri = data.getData();
        OutputStream out = null;
        try {
            out = getContentResolver().openOutputStream(uri);
            if (out == null)
                throw new IllegalStateException("El selector no devolvió un destino writable");
            OutputStreamWriter w = new OutputStreamWriter(out, StandardCharsets.UTF_8);
            w.write(CrashLogger.readAll(mSelected));
            w.flush();
            Toast.makeText(this, "Registro exportado", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Error al exportar: " + e, Toast.LENGTH_LONG).show();
        } finally {
            if (out != null)
                try { out.close(); } catch (Exception ignored) {}
        }
    }
}
