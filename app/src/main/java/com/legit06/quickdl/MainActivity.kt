package com.legit06.quickdl

import android.Manifest
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var urlInput: TextInputEditText
    private lateinit var btnPaste: MaterialButton
    private lateinit var chipGroupQuality: ChipGroup
    private lateinit var btnDownload: MaterialButton
    private lateinit var btnUpdate: MaterialButton
    private lateinit var progressBar: LinearProgressIndicator
    private lateinit var statusText: TextView
    private lateinit var logText: TextView

    private var engineReady = false
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        urlInput = findViewById(R.id.urlInput)
        btnPaste = findViewById(R.id.btnPaste)
        chipGroupQuality = findViewById(R.id.chipGroupQuality)
        btnDownload = findViewById(R.id.btnDownload)
        btnUpdate = findViewById(R.id.btnUpdate)
        progressBar = findViewById(R.id.progressBar)
        statusText = findViewById(R.id.statusText)
        logText = findViewById(R.id.logText)

        handleIncomingShare(intent)

        btnPaste.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clipText = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
            if (!clipText.isNullOrBlank()) {
                urlInput.setText(extractUrl(clipText))
            } else {
                Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show()
            }
        }

        btnDownload.setOnClickListener { startDownload() }
        btnUpdate.setOnClickListener { updateYtDlp() }

        initEngine()
    }

    private fun handleIncomingShare(incoming: Intent?) {
        if (incoming?.action == Intent.ACTION_SEND && incoming.type == "text/plain") {
            val shared = incoming.getStringExtra(Intent.EXTRA_TEXT)
            if (!shared.isNullOrBlank()) {
                urlInput.setText(extractUrl(shared))
            }
        }
    }

    private fun extractUrl(raw: String): String {
        val match = Regex("https?://\\S+").find(raw)
        return match?.value ?: raw.trim()
    }

    private fun initEngine() {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                YoutubeDL.getInstance().init(applicationContext)
                FFmpeg.getInstance().init(applicationContext)
                engineReady = true
                withContext(Dispatchers.Main) {
                    progressBar.isIndeterminate = false
                    progressBar.progress = 0
                    btnDownload.isEnabled = true
                    btnUpdate.isEnabled = true
                    statusText.text = "Engine ready. Tap 'Update yt-dlp' once for latest fixes."
                    logText.text = "yt-dlp + FFmpeg initialized locally."
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    progressBar.isIndeterminate = false
                    statusText.text = "Engine init failed: ${e.message}"
                    logText.text = e.stackTraceToString()
                }
            }
        }
    }

    private fun updateYtDlp() {
        if (!engineReady || busy) return
        setBusy(true, "Updating yt-dlp binary...")
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val status = YoutubeDL.getInstance().updateYoutubeDL(applicationContext)
                withContext(Dispatchers.Main) {
                    setBusy(false, "yt-dlp update status: ${status?.name ?: "DONE"}")
                    logText.text = "Update completed: ${status?.name ?: "OK"}"
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    setBusy(false, "Update failed: ${e.message}")
                    logText.text = e.message ?: "Unknown update error"
                }
            }
        }
    }

    private fun startDownload() {
        if (!engineReady || busy) return
        val url = extractUrl(urlInput.text?.toString().orEmpty())
        if (url.isBlank()) {
            Toast.makeText(this, "Paste a valid link first", Toast.LENGTH_SHORT).show()
            return
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                    101
                )
                return
            }
        }

        val selectedChipId = chipGroupQuality.checkedChipId
        setBusy(true, "Fetching video info & starting download...")
        logText.text = "Target: $url\nRunning locally on device IP..."

        lifecycleScope.launch(Dispatchers.IO) {
            val tempDir = File(cacheDir, "dl_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val request = YoutubeDLRequest(url)
                request.addOption("--no-mtime")
                request.addOption("--restrict-filenames")
                request.addOption("-o", "${tempDir.absolutePath}/%(title).80s.%(ext)s")

                when (selectedChipId) {
                    R.id.chip1080 -> {
                        request.addOption("-f", "bv*[height<=1080]+ba/b[height<=1080]/best")
                        request.addOption("--merge-output-format", "mp4")
                    }
                    R.id.chip720 -> {
                        request.addOption("-f", "bv*[height<=720]+ba/b[height<=720]/best")
                        request.addOption("--merge-output-format", "mp4")
                    }
                    R.id.chip480 -> {
                        request.addOption("-f", "bv*[height<=480]+ba/b[height<=480]/best")
                        request.addOption("--merge-output-format", "mp4")
                    }
                    R.id.chipAudio -> {
                        request.addOption("-x")
                        request.addOption("--audio-format", "mp3")
                        request.addOption("--audio-quality", "0")
                    }
                    else -> {
                        request.addOption("-f", "bv*+ba/b")
                        request.addOption("--merge-output-format", "mp4")
                    }
                }

                YoutubeDL.getInstance().execute(request, "quickdl_task") { progress, eta, line ->
                    lifecycleScope.launch(Dispatchers.Main) {
                        if (progress >= 0f) {
                            progressBar.isIndeterminate = false
                            progressBar.progress = progress.toInt().coerceIn(0, 100)
                            statusText.text = "Downloading: ${progress.toInt()}% (ETA: ${eta}s)"
                        }
                        if (line.isNotBlank()) {
                            logText.text = line
                        }
                    }
                }

                val outputFiles = tempDir.listFiles()?.filter {
                    it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") && !it.name.endsWith(".tmp")
                }.orEmpty()

                if (outputFiles.isEmpty()) {
                    throw IllegalStateException("No output media file was produced.")
                }

                val savedNames = mutableListOf<String>()
                for (file in outputFiles) {
                    saveToDownloads(file)
                    savedNames.add(file.name)
                }

                withContext(Dispatchers.Main) {
                    progressBar.isIndeterminate = false
                    progressBar.progress = 100
                    setBusy(false, "Saved to Downloads/QuickDL")
                    logText.text = "Completed:\n" + savedNames.joinToString("\n")
                    Toast.makeText(this@MainActivity, "Saved to Downloads/QuickDL", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    progressBar.isIndeterminate = false
                    progressBar.progress = 0
                    setBusy(false, "Download failed")
                    logText.text = "Error: ${e.message}\n\nTip: Tap 'Update yt-dlp' and retry."
                }
            } finally {
                tempDir.deleteRecursively()
            }
        }
    }

    private fun saveToDownloads(sourceFile: File) {
        val ext = sourceFile.extension.lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, sourceFile.name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/QuickDL")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create file in Downloads/QuickDL")

            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input -> input.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "QuickDL"
            ).apply { mkdirs() }
            val dest = File(dir, sourceFile.name)
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(dest).use { out -> input.copyTo(out) }
            }
        }
    }

    private fun setBusy(isBusy: Boolean, message: String) {
        busy = isBusy
        btnDownload.isEnabled = !isBusy && engineReady
        btnUpdate.isEnabled = !isBusy && engineReady
        progressBar.isIndeterminate = isBusy
        statusText.text = message
    }
}
