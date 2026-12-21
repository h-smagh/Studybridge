package com.example.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.Html
import com.example.model.ImportMethod
import com.example.model.NoteSource
import com.example.model.PendingSharedImport
import com.example.model.detectSourceHint
import java.io.ByteArrayOutputStream
import java.util.Locale

const val MAX_PDF_BYTES = 14 * 1024 * 1024 // Stay comfortably below 20MB inline AI Logic payload limit
const val MAX_IMAGE_DIM = 1600

fun getFileDisplayName(context: Context, uri: Uri): String {
    var name = "Imported File"
    try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) {
                        val value = cursor.getString(index)
                        if (!value.isNullOrBlank()) name = value
                    }
                }
            }
    } catch (_: Exception) {
        // Fallback to default label
    }
    return name
}

fun readTextFromUri(context: Context, uri: Uri, mimeType: String?): String {
    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        ?: throw IllegalStateException("Could not open selected file.")
    return if (mimeType?.contains("html", ignoreCase = true) == true || raw.contains("<html", ignoreCase = true)) {
        Html.fromHtml(raw, Html.FROM_HTML_MODE_COMPACT).toString().trim()
    } else {
        raw.trim()
    }
}

fun readPdfBytesFromUri(context: Context, uri: Uri): ByteArray {
    val stream = context.contentResolver.openInputStream(uri)
        ?: throw IllegalStateException("Could not open PDF file.")
    return stream.use { input ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            total += read
            if (total > MAX_PDF_BYTES) {
                throw IllegalArgumentException("PDF exceeds the 14 MB limit. Please export a smaller section.")
            }
            out.write(buf, 0, read)
        }
        out.toByteArray()
    }
}

fun decodeScaledBitmapFromUri(context: Context, uri: Uri): Bitmap {
    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, boundsOpts)
    } ?: throw IllegalStateException("Could not read selected image.")

    var sampleSize = 1
    while (boundsOpts.outWidth / sampleSize > MAX_IMAGE_DIM ||
        boundsOpts.outHeight / sampleSize > MAX_IMAGE_DIM
    ) {
        sampleSize *= 2
    }

    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, decodeOpts)
    } ?: throw IllegalStateException("Could not decode selected image.")
}

data class ParsedShareIntent(
    val pendingTextImport: PendingSharedImport? = null,
    val sharedUris: List<Uri> = emptyList()
)

fun parseShareIntent(intent: Intent?): ParsedShareIntent {
    if (intent == null) return ParsedShareIntent()
    val action = intent.action ?: return ParsedShareIntent()
    if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) {
        return ParsedShareIntent()
    }

    val uris = mutableListOf<Uri>()
    if (action == Intent.ACTION_SEND) {
        val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
        }
        if (streamUri != null) uris.add(streamUri)
    } else if (action == Intent.ACTION_SEND_MULTIPLE) {
        val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
        }
        if (list != null) uris.addAll(list)
    }

    if (uris.isNotEmpty()) {
        return ParsedShareIntent(sharedUris = uris)
    }

    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
    val sharedSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
    if (sharedText.isNotEmpty()) {
        val hint: NoteSource = detectSourceHint(sharedText, sharedSubject)
        return ParsedShareIntent(
            pendingTextImport = PendingSharedImport(
                title = sharedSubject.ifBlank {
                    sharedText.lineSequence().firstOrNull()?.take(60).orEmpty()
                },
                text = sharedText,
                suggestedSource = hint,
                importMethod = ImportMethod.SHARE
            )
        )
    }
    return ParsedShareIntent()
}

class RecapSpeaker(context: Context, private val onStateChanged: (Boolean) -> Unit) {
    private var tts: TextToSpeech? = null
    private var isReady = false
    private var pendingText: String? = null
    private var pendingRate: Float = 1.0f

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            isReady = status == TextToSpeech.SUCCESS
            if (isReady) {
                tts?.language = Locale.US
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        onStateChanged(true)
                    }

                    override fun onDone(utteranceId: String?) {
                        onStateChanged(false)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        onStateChanged(false)
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        onStateChanged(false)
                    }
                })
                pendingText?.let { text ->
                    speak(text, pendingRate)
                    pendingText = null
                }
            }
        }
    }

    fun speak(text: String, speed: Float = 1.0f) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        if (!isReady) {
            pendingText = cleaned
            pendingRate = speed
            return
        }
        tts?.setSpeechRate(speed.coerceIn(0.75f, 1.75f))
        tts?.speak(cleaned, TextToSpeech.QUEUE_FLUSH, null, "studybridge_recap")
        onStateChanged(true)
    }

    fun stop() {
        pendingText = null
        tts?.stop()
        onStateChanged(false)
    }

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
    }
}
