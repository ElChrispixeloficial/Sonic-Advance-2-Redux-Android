package com.chrispixel.sa2redux

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.Spinner
import android.widget.TextView
import java.io.File
import java.io.FileInputStream

class DiagnosticsActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var files: Spinner
    private lateinit var log: TextView
    private lateinit var btnPermiso: Button
    private lateinit var btnActualizar: Button
    private lateinit var btnExportar: Button
    private lateinit var btnCompartir: Button
    private lateinit var btnBorrar: Button
    private lateinit var btnJugar: Button
    private var mSelected: File? = null

    companion object {
        const val REQ_EXPORT = 42
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_diagnostics)
        CrashLogger.init(this)

        status = findViewById(R.id.tv_status)
        files = findViewById(R.id.spinner_files)
        log = findViewById(R.id.tv_log)
        btnPermiso = findViewById(R.id.btn_permiso)
        btnActualizar = findViewById(R.id.btn_actualizar)
        btnExportar = findViewById(R.id.btn_exportar)
        btnCompartir = findViewById(R.id.btn_compartir)
        btnBorrar = findViewById(R.id.btn_borrar)
        btnJugar = findViewById(R.id.btn_jugar)

        btnPermiso.setOnClickListener { CrashLogger.requestAllFilesAccess(this) }
        btnActualizar.setOnClickListener { reload() }
        btnExportar.setOnClickListener { exportSelected() }
        btnCompartir.setOnClickListener { shareSelected() }
        btnBorrar.setOnClickListener { confirmDelete() }
        btnJugar.setOnClickListener { finish() }

        files.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val list = CrashLogger.getLogFiles()
                if (position >= 0 && position < list.size) {
                    val sel = list[position]
                    mSelected = sel
                    log.text = CrashLogger.readAll(sel)
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        reload()
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    private fun reload() {
        val perm = if (CrashLogger.hasAllFilesAccess()) "CONCEDIDO" else "NO CONCEDIDO"
        status.text = "Acceso a todos los archivos: $perm\nCarpeta: ${CrashLogger.getReduxCrashDir().absolutePath}"
        val list = CrashLogger.getLogFiles()
        val names = ArrayList<String>()
        for (f in list) names.add(f.name + "  (" + f.absolutePath + ")")
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        files.adapter = adapter
        if (list.isNotEmpty()) {
            val sel = list[0]
            mSelected = sel
            log.text = CrashLogger.readAll(sel)
        } else {
            mSelected = null
            log.text = "Todavía no hay registros."
        }
    }

    private fun exportSelected() {
        val sel = mSelected ?: return
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        intent.type = "text/plain"
        intent.putExtra(Intent.EXTRA_TITLE, sel.name)
        try {
            startActivityForResult(intent, REQ_EXPORT)
        } catch (_: Throwable) {
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_EXPORT || resultCode != RESULT_OK || data == null) return
        val sel = mSelected ?: return
        val uri = data.data ?: return
        try {
            val out = contentResolver.openOutputStream(uri)
            val inp = FileInputStream(sel)
            val buf = ByteArray(4096)
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                out?.write(buf, 0, n)
            }
            inp.close()
            out?.close()
        } catch (_: Throwable) {
        }
    }

    private fun shareSelected() {
        val sel = mSelected ?: return
        val share = Intent(Intent.ACTION_SEND)
        share.type = "text/plain"
        share.putExtra(Intent.EXTRA_SUBJECT, "SA2 Redux crashlog")
        share.putExtra(Intent.EXTRA_TEXT, CrashLogger.readAll(sel))
        startActivity(Intent.createChooser(share, "Compartir registro"))
    }

    private fun confirmDelete() {
        val sel = mSelected ?: return
        val ok = sel.delete()
        log.text = if (ok) "Registro borrado." else "No se pudo borrar."
        reload()
    }
}
