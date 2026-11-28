package com.quranlock.kids

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.app.Activity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.quranlock.kids.data.AyahItem
import com.quranlock.kids.data.QuranRepository
import com.quranlock.kids.service.LockService
import com.quranlock.kids.util.RecitationEvaluator
import com.quranlock.kids.util.VoskEngine
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var repository: QuranRepository
    private lateinit var ayahContainer: LinearLayout
    private lateinit var tvRecognized: TextView
    private lateinit var tvScore: TextView
    private lateinit var btnRecord: Button
    private lateinit var btnParentPin: Button

    private var speechRecognizer: SpeechRecognizer? = null
    private var dailyAyahs: List<AyahItem> = emptyList()
    private val accumulatedSpeech = StringBuilder()
    private var currentPartial = ""
    private var isListening = false
    private val languageCandidates = listOf("ar-JO", "ar", "ar-SA", "ar-EG", "ar-AE", "")
    private var languageIndex = 0
    private var useGoogleService = true
    private var voskEngine: VoskEngine? = null

    // نافذة الاستماع الرسمية من Google (نفس آلية الإدخال الصوتي في التطبيقات)
    private val dialogLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (!isListening) return@registerForActivityResult
        when (result.resultCode) {
            Activity.RESULT_OK -> {
                val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                if (!matches.isNullOrEmpty()) {
                    accumulatedSpeech.append(" ").append(matches[0])
                    tvRecognized.text = accumulatedSpeech.toString().trim()
                    updateRevealFromSpeech(accumulatedSpeech.toString())
                }
                val expected = dailyAyahs.joinToString(" ") { it.text }
                val accuracy = RecitationEvaluator.calculateAccuracyPercentage(expected, accumulatedSpeech.toString())
                if (accuracy > 50.0) stopRecitationAndEvaluate() else launchDialog()
            }
            Activity.RESULT_CANCELED -> stopRecitationAndEvaluate()
            else -> startVosk()
        }
    }
    private var dialogMode = false
    private var usingVosk = false

    // عدد الكلمات المعروضة (من بداية الورد)، والباقي يظهر أرقام آياته فقط
    private var revealedCount = 0
    private fun totalWords(): Int = dailyAyahs.sumOf { wordsOf(it.text).size }
    private fun wordsOf(text: String): List<String> = text.split(" ").filter { it.isNotEmpty() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        repository = QuranRepository(this)
        ayahContainer = findViewById(R.id.ayahContainer)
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
        revealedCount = totalWords()
        renderMushaf()
    }

    private fun toArabicDigits(n: Int): String =
        n.toString().map { '٠' + (it - '0') }.joinToString("")

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // عرض الصفحة بشكل المصحف: اسم السورة ثم البسملة ثم الآيات مع أرقامها
    private fun renderMushaf() {
        ayahContainer.removeAllViews()
        if (dailyAyahs.isEmpty()) return

        var index = 0
        while (index < dailyAyahs.size) {
            val surah = dailyAyahs[index].surah
            val groupStart = index
            while (index < dailyAyahs.size && dailyAyahs[index].surah == surah) index++

            ayahContainer.addView(TextView(this).apply {
                text = "سورة $surah"
                textSize = 22f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(0xFF1B4332.toInt())
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.banner_bg)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            })

            if (dailyAyahs[groupStart].ayah == 1) {
                ayahContainer.addView(TextView(this).apply {
                    text = "بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ"
                    textSize = 22f
                    setTextColor(0xFF111827.toInt())
                    gravity = Gravity.CENTER
                    setPadding(0, dp(14), 0, dp(6))
                })
            }

            val sb = StringBuilder()
            var wordIndex = dailyAyahs.take(groupStart).sumOf { wordsOf(it.text).size }
            for (i in groupStart until index) {
                val item = dailyAyahs[i]
                for (w in wordsOf(item.text)) {
                    if (wordIndex < revealedCount) sb.append(w).append(" ")
                    wordIndex++
                }
                sb.append("﴿").append(toArabicDigits(item.ayah)).append("﴾  ")
            }
            ayahContainer.addView(TextView(this).apply {
                text = sb.toString().trim()
                textSize = 22f
                setTextColor(0xFF111827.toInt())
                setLineSpacing(dp(10).toFloat(), 1f)
                gravity = Gravity.START
                textDirection = View.TEXT_DIRECTION_RTL
                setPadding(0, dp(10), 0, 0)
            })
        }
    }

    private fun updateRevealFromSpeech(spoken: String) {
        val recited = RecitationEvaluator.countRecitedWords(dailyAyahs.flatMap { wordsOf(it.text) }, spoken)
        if (recited > revealedCount) {
            revealedCount = recited
            renderMushaf()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startRecitation()
            } else {
                tvRecognized.visibility = View.VISIBLE
                tvRecognized.text = "إذن الميكروفون مرفوض، فعّله من إعدادات التطبيق"
            }
        }
    }

    private fun startRecitation() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 100)
            return
        }

        languageIndex = 0
        usingVosk = false
        useGoogleService = isGoogleServiceInstalled()
        accumulatedSpeech.clear()
        currentPartial = ""
        tvRecognized.visibility = View.VISIBLE
        tvRecognized.text = ""
        isListening = true
        revealedCount = 0
        renderMushaf()
        btnRecord.text = "إيقاف التسميع وتقييم النتيجة"

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            startVosk()
            return
        }

        recreateRecognizer()
        startListeningIntent()
    }

    private val handler = Handler(Looper.getMainLooper())

    private fun restartListening(delayMs: Long) {
        handler.postDelayed({ if (isListening) startListeningIntent() }, delayMs)
    }

    private fun recreateRecognizer() {
        speechRecognizer?.destroy()
        val recognizer = if (useGoogleService) {
            SpeechRecognizer.createSpeechRecognizer(
                this,
                ComponentName(
                    "com.google.android.googlequicksearchbox",
                    "com.google.android.voicesearch.serviceapi.GoogleRecognitionService"
                )
            )
        } else {
            SpeechRecognizer.createSpeechRecognizer(this)
        }
        speechRecognizer = recognizer.apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!matches.isNullOrEmpty()) {
                        accumulatedSpeech.append(" ").append(matches[0])
                        tvRecognized.text = accumulatedSpeech.toString().trim()
                        updateRevealFromSpeech(accumulatedSpeech.toString())
                    }
                    currentPartial = ""
                    if (isListening) restartListening(300L)
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull() ?: return
                    currentPartial = partial
                    tvRecognized.text = (accumulatedSpeech.toString() + " " + partial).trim()
                    updateRevealFromSpeech(accumulatedSpeech.toString() + " " + partial)
                }
                override fun onError(error: Int) {
                    if (currentPartial.isNotEmpty()) {
                        accumulatedSpeech.append(" ").append(currentPartial)
                        currentPartial = ""
                    }
                    if (!isListening) return
                    if (accumulatedSpeech.isEmpty()) tvRecognized.text = "خطأ رقم $error"
                    when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            tvRecognized.text = "إذن الميكروفون غير مفعّل"
                            stopRecitationAndEvaluate()
                        }
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                            tvRecognized.text = "لا يوجد اتصال بالإنترنت للتعرف على الصوت"
                            restartListening(1000L)
                        }
                        12, 13 -> {
                            // اللغة غير مدعومة: تجربة الصيغة التالية للعربية
                            languageIndex++
                            if (languageIndex >= languageCandidates.size && useGoogleService) {
                                // فشلت كل الصيغ مع خدمة Google: تجربة الخدمة الافتراضية للجهاز
                                useGoogleService = false
                                languageIndex = 0
                                recreateRecognizer()
                                restartListening(300L)
                            } else if (languageIndex >= languageCandidates.size) {
                                startDialogFallback()
                            } else {
                                recreateRecognizer()
                                restartListening(300L)
                            }
                        }
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> restartListening(200L)
                        else -> {
                            // خطأ في الخدمة أو انشغالها: إعادة إنشاء المستمع
                            recreateRecognizer()
                            restartListening(500L)
                        }
                    }
                }
                override fun onReadyForSpeech(params: Bundle?) {
                    if (accumulatedSpeech.isEmpty() && currentPartial.isEmpty()) tvRecognized.text = "الميكروفون يعمل"
                }
                override fun onBeginningOfSpeech() {
                    tvRecognized.text = "تم سماع صوتك"
                }
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun isGoogleServiceInstalled(): Boolean = try {
        packageManager.getPackageInfo("com.google.android.googlequicksearchbox", 0)
        true
    } catch (e: Exception) {
        false
    }

    private fun startDialogFallback() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        handler.removeCallbacksAndMessages(null)
        dialogMode = true
        accumulatedSpeech.clear()
        currentPartial = ""
        launchDialog()
    }

    private fun launchDialog() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar")
        }
        try {
            dialogLauncher.launch(intent)
        } catch (e: Exception) {
            startVosk()
        }
    }

    // محرك داخلي يعمل بدون خدمة Google عندما لا تدعم خدمة الجهاز العربية
    private fun startVosk() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        handler.removeCallbacksAndMessages(null)
        usingVosk = true
        tvRecognized.text = "جاري الاتصال لتحميل محرك الصوت..."
        accumulatedSpeech.clear()
        currentPartial = ""
        voskEngine = VoskEngine(
            this,
            onStatus = { msg -> tvRecognized.text = msg },
            onText = { text ->
                currentPartial = text
                tvRecognized.text = text
                updateRevealFromSpeech(text)
            }
        ).also { it.start() }
    }

    private fun startListeningIntent() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            val lang = languageCandidates[languageIndex]
            if (lang.isNotEmpty()) {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
            }
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        speechRecognizer?.startListening(intent)
    }

    private fun stopRecitationAndEvaluate() {
        isListening = false
        handler.removeCallbacksAndMessages(null)
        voskEngine?.stop()
        voskEngine = null
        if (usingVosk) {
            accumulatedSpeech.clear()
            accumulatedSpeech.append(currentPartial)
            currentPartial = ""
        }
        speechRecognizer?.stopListening()
        speechRecognizer?.destroy()
        btnRecord.text = "ابدأ التسميع عبر الميكروفون"

        if (currentPartial.isNotEmpty()) {
            accumulatedSpeech.append(" ").append(currentPartial)
            currentPartial = ""
        }

        val expectedText = dailyAyahs.joinToString(" ") { it.text }
        val spokenText = accumulatedSpeech.toString().trim()
        val accuracy = RecitationEvaluator.calculateAccuracyPercentage(expectedText, spokenText)

        tvScore.text = String.format(Locale.US, "نسبة التطابق: %.1f%% (المطلوب أكثر من 50%%)", accuracy)

        if (accuracy > 50.0) {
            repository.markTodayCompleted()
            Toast.makeText(this, "أحسنت! تم فتح القفل لبقية اليوم", Toast.LENGTH_LONG).show()
            finish()
        } else {
            // إظهار الآيات كاملة للمراجعة قبل المحاولة التالية
            revealedCount = totalWords()
            renderMushaf()
            Toast.makeText(this, "النسبة 50% أو أقل، حاول مرة أخرى", Toast.LENGTH_LONG).show()
        }
    }

    private fun showParentOverrideDialog() {
        val input = EditText(this).apply { hint = "رمز الوالدين" }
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
            .setNeutralButton("تغيير الرمز") { _, _ -> showChangePinDialog() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showChangePinDialog() {
        val oldPin = EditText(this).apply { hint = "الرمز الحالي" }
        val newPin = EditText(this).apply { hint = "الرمز الجديد (4 أرقام على الأقل)" }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(oldPin)
            addView(newPin)
        }
        AlertDialog.Builder(this)
            .setTitle("تغيير رمز الوالدين")
            .setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                val fresh = newPin.text.toString()
                if (oldPin.text.toString() != repository.getParentPin()) {
                    Toast.makeText(this, "الرمز الحالي غير صحيح", Toast.LENGTH_SHORT).show()
                } else if (fresh.length < 4) {
                    Toast.makeText(this, "الرمز الجديد قصير", Toast.LENGTH_SHORT).show()
                } else {
                    repository.setParentPin(fresh)
                    Toast.makeText(this, "تم تغيير الرمز", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun checkRequiredPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            startActivity(intent)
        } else if (!isAccessibilityEnabled()) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    private fun isAccessibilityEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.contains("$packageName/")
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
