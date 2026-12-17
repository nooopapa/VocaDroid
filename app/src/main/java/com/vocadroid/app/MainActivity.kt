package com.vocadroid.app

import android.app.AlertDialog
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var pianoRollView: PianoRollView
    private val importExecutor = Executors.newSingleThreadExecutor()

    private val pickZipLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            Toast.makeText(this, "Extrayendo voicebank...", Toast.LENGTH_SHORT).show()
            importExecutor.execute {
                val (info, statusMsg) = VoicebankManager.importArchive(applicationContext, uri)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (info != null) {
                        pianoRollView.refreshVoicebankList()
                        pianoRollView.setVoicebank(info)
                        Toast.makeText(this, "${info.name} ($statusMsg)", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this, statusMsg, Toast.LENGTH_LONG).show()
                        pianoRollView.showDebugStatus(statusMsg)
                    }
                }
            }
        }
    }

    private val pickFolderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            Toast.makeText(this, "Escaneando carpetas de WAVs...", Toast.LENGTH_SHORT).show()
            importExecutor.execute {
                val (info, statusMsg) = VoicebankManager.importFolderTree(applicationContext, uri)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (info != null) {
                        pianoRollView.refreshVoicebankList()
                        pianoRollView.setVoicebank(info)
                        Toast.makeText(this, "${info.name} ($statusMsg)", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this, statusMsg, Toast.LENGTH_LONG).show()
                        pianoRollView.showDebugStatus(statusMsg)
                    }
                }
            }
        }
    }

    private fun showImportMethodDialog() {
        val options = arrayOf("Carpeta de WAVs ya extraída", "Archivo comprimido (.zip / .7z / .rar)")
        AlertDialog.Builder(this)
            .setTitle("Importar Voicebank")
            .setItems(options) { _, which ->
                if (which == 0) pickFolderLauncher.launch(null)
                else pickZipLauncher.launch(arrayOf("*/*"))
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pianoRollView = PianoRollView(this) { showImportMethodDialog() }
        setContentView(pianoRollView)
        VoicebankManager.loadCurrentVoicebank(this)?.let { pianoRollView.setVoicebank(it) }
    }

    override fun onDestroy() {
        super.onDestroy()
        importExecutor.shutdownNow()
    }
}
