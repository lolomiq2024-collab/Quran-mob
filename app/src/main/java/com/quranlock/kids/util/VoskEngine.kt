package com.quranlock.kids.util

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * محرك تعرف على الكلام يعمل داخل التطبيق (بدون خدمة Google).
 * يُحمَّل النموذج العربي مرة واحدة ثم يعمل بدون إنترنت.
 */
class VoskEngine(
    private val context: Context,
    private val onStatus: (String) -> Unit,
    private val onText: (String) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private var model: Model? = null
    private var service: SpeechService? = null
    private var stopped = false
    private var committed = StringBuilder()

    private val modelDir: File get() = File(context.filesDir, "vosk-ar")
    private val readyMarker: File get() = File(modelDir, ".ready")

    fun start() {
        stopped = false
        committed = StringBuilder()
        if (model != null) {
            listen()
            return
        }
        Thread {
            try {
                if (!readyMarker.exists()) downloadModel()
                post { onStatus("جاري تجهيز محرك التعرف على الصوت...") }
                val m = Model(modelDir.absolutePath)
                post {
                    model = m
                    if (!stopped) listen()
                }
            } catch (e: Exception) {
                post { onStatus("تعذر تجهيز محرك الصوت: ${e.message}") }
            }
        }.start()
    }

    private fun post(block: () -> Unit) = main.post(block)

    private fun downloadModel() {
        val url = URL("https://alphacephei.com/vosk/models/vosk-model-ar-mgb2-0.4.zip")
        val zipFile = File(context.cacheDir, "vosk-ar.zip")
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 30000
        val total = conn.contentLengthLong
        var done = 0L
        var lastPercent = -1
        conn.inputStream.use { input ->
            FileOutputStream(zipFile).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (total > 0) {
                        val percent = (done * 100 / total).toInt()
                        if (percent != lastPercent) {
                            lastPercent = percent
                            post { onStatus("جاري تحميل محرك الصوت لمرة واحدة: $percent%") }
                        }
                    }
                }
            }
        }

        post { onStatus("جاري فك ضغط محرك الصوت...") }
        modelDir.deleteRecursively()
        modelDir.mkdirs()
        ZipInputStream(zipFile.inputStream().buffered()).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                // إزالة المجلد الأعلى داخل الملف المضغوط
                val rel = entry.name.substringAfter('/', "")
                if (rel.isEmpty()) continue
                val target = File(modelDir, rel)
                if (!target.canonicalPath.startsWith(modelDir.canonicalPath)) continue
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { zin.copyTo(it) }
                }
            }
        }
        zipFile.delete()
        readyMarker.writeText("ok")
    }

    private fun listen() {
        val m = model ?: return
        try {
            val recognizer = Recognizer(m, 16000.0f)
            service = SpeechService(recognizer, 16000.0f).also {
                it.startListening(object : RecognitionListener {
                    override fun onPartialResult(hypothesis: String?) {
                        val partial = JSONObject(hypothesis ?: return).optString("partial")
                        if (partial.isNotEmpty()) onText((committed.toString() + " " + partial).trim())
                    }
                    override fun onResult(hypothesis: String?) {
                        val text = JSONObject(hypothesis ?: return).optString("text")
                        if (text.isNotEmpty()) {
                            committed.append(" ").append(text)
                            onText(committed.toString().trim())
                        }
                    }
                    override fun onFinalResult(hypothesis: String?) {
                        val text = JSONObject(hypothesis ?: return).optString("text")
                        if (text.isNotEmpty()) {
                            committed.append(" ").append(text)
                            onText(committed.toString().trim())
                        }
                    }
                    override fun onError(exception: Exception?) {
                        onStatus("خطأ في محرك الصوت: ${exception?.message}")
                    }
                    override fun onTimeout() {}
                })
            }
            onStatus("الميكروفون يعمل")
        } catch (e: Exception) {
            onStatus("تعذر تشغيل الميكروفون: ${e.message}")
        }
    }

    fun stop() {
        stopped = true
        service?.stop()
        service?.shutdown()
        service = null
    }
}
