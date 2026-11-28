package com.quranlock.kids

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Button
import android.widget.EditText
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.quranlock.kids.data.AyahItem
import com.quranlock.kids.data.QuranRepository
import com.quranlock.kids.service.LockService
import com.quranlock.kids.util.RecitationEvaluator
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var repository: QuranRepository
    private lateinit var tvHeader: TextView
    private lateinit var tvAyahs: TextView
    private lateinit var tvRecognized: TextView
    private lateinit var tvScore: TextView
    private lateinit var btnRecord: Button
    private lateinit var btnParentPin: Button

    private var speechRecognizer: SpeechRecognizer? = null
    private var dailyAyahs: List<AyahItem> = emptyList()
    private val accumulatedSpeech = StringBuilder()
    private var isListening = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        repository = QuranRepository(this)
        tvHeader = findViewById(R.id.tvHeader)
        tvAyahs = findViewById(R.id.tvAyahs)
        tvRecognized = findViewById(R.id.tvRecognized)
        tvScore = findViewById(R.id.tvScore)
        btnRecord = findViewById(R.id.btnRecord)
        btnParentPin = findViewById(R.id.btnParentPin)

        // منع زر الرجوع طالما ورد اليوم غير مكتمل
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (repository.isTodayUnlocked()) {
                    finish()
                } else {
                    Toast.makeText(this@MainActivity, "أكمل تسميع 10 آيات أولاً لفتح الهاتف", Toast.LENGTH_SHORT).show()
                }
            }
        })

        checkRequiredPermissions()
        startLockService()
        loadDailyWird()

        btnRecord.setOnClickListener {
            if (!isListening) startRecitation() else stopRecitationAndEvaluate()
        }

        btnParentPin.setOnClickListener {
            showParentOverrideDialog()
        }
    }

    private fun loadDailyWird() {
        dailyAyahs = repository.getDailyTenAyahs()
        if (dailyAyahs.isEmpty()) return
        val first = dailyAyahs.first()
        val last = dailyAyahs.last()
        tvHeader.text = "ورد اليوم: سورة ${first.surah} (آية ${first.ayah} إلى ${last.ayah})"
        tvAyahs.text = dailyAyahs.joinToString("\n") { "﴿${it.text}﴾ (${it.ayah})" }
    }

    private fun startRecitation() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 100)
            return
        }

        accumulatedSpeech.clear()
        tvRecognized.text = "جاري الاستماع لتلاوتك..."
        isListening = true
        tvAyahs.visibility = View.INVISIBLE
        btnRecord.text = "إيقاف التسميع وتقييم النتيجة"

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!matches.isNullOrEmpty()) {
                        accumulatedSpeech.append(" ").append(matches[0])
                        tvRecognized.text = "ما تم سماعه:\n${accumulatedSpeech.toString().trim()}"
                    }
                    if (isListening) startListeningIntent()
                }
                override fun onError(error: Int) {
                    if (isListening) startListeningIntent()
                }
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
        startListeningIntent()
    }

    private fun startListeningIntent() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        speechRecognizer?.startListening(intent)
    }

    private fun stopRecitationAndEvaluate() {
        isListening = false
        tvAyahs.visibility = View.VISIBLE
        speechRecognizer?.stopListening()
        speechRecognizer?.destroy()
        btnRecord.text = "ابدأ التسميع عبر الميكروفون"

        val expectedText = dailyAyahs.joinToString(" ") { it.text }
        val spokenText = accumulatedSpeech.toString().trim()
        val accuracy = RecitationEvaluator.calculateAccuracyPercentage(expectedText, spokenText)

        tvScore.text = String.format(Locale.US, "نسبة التطابق: %.1f%% (المطلوب 90%%)", accuracy)

        if (accuracy >= 90.0) {
            repository.markTodayCompleted()
            Toast.makeText(this, "أحسنت! تم فتح القفل لبقية اليوم", Toast.LENGTH_LONG).show()
            finish()
        } else {
            Toast.makeText(this, "النسبة أقل من 90%، حاول مرة أخرى بهدوء ووضوح", Toast.LENGTH_LONG).show()
        }
    }

    private fun showParentOverrideDialog() {
        val input = EditText(this).apply { hint = "أدخل رمز الوالدين (الافتراضي 1234)" }
        AlertDialog.Builder(this)
            .setTitle("دخول الوالدين")
            .setView(input)
            .setPositiveButton("فتح القفل لليوم") { _, _ ->
                if (input.text.toString() == repository.getParentPin()) {
                    repository.markTodayCompleted()
                    finish()
                } else {
                    Toast.makeText(this, "الرمز غير صحيح", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun checkRequiredPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            startActivity(intent)
        }
    }

    private fun startLockService() {
        val intent = Intent(this, LockService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }
}
