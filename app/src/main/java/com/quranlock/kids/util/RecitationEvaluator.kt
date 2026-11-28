package com.quranlock.kids.util

import kotlin.math.max
import kotlin.math.min

object RecitationEvaluator {

    // تطبيع النص العربي لإزالة التشكيل وتوحيد الهمزات والألف المقصورة
    fun normalizeArabic(input: String): String {
        return input
            .replace(Regex("[\\u064B-\\u065F\\u0670\\u06D6-\\u06ED]"), "") // إزالة الحركات وعلامات الوقف
            .replace("أ", "ا")
            .replace("إ", "ا")
            .replace("آ", "ا")
            .replace("ٱ", "ا")
            .replace("ى", "ي")
            .replace("ة", "ه")
            .replace("ؤ", "و")
            .replace("ئ", "ي")
            .replace(Regex("[^\\p{IsArabic}\\s]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    // حساب نسبة النجاح (0.0 إلى 100.0) باستخدام مسافة Levenshtein على مستوى الكلمات
    fun calculateAccuracyPercentage(expectedText: String, spokenText: String): Double {
        val normExpected = normalizeArabic(expectedText)
        val normSpoken = normalizeArabic(spokenText)

        if (normExpected.isEmpty()) return 100.0
        if (normSpoken.isEmpty()) return 0.0

        val expectedWords = normExpected.split(" ")
        val spokenWords = normSpoken.split(" ")

        val distance = levenshteinWords(expectedWords, spokenWords)
        val maxLen = max(expectedWords.size, spokenWords.size)
        val similarity = ((maxLen - distance).toDouble() / maxLen.toDouble()) * 100.0
        return max(0.0, min(100.0, similarity))
    }

    // عدد الآيات المتتالية من بداية الورد التي تمت تلاوتها بشكل صحيح (للإظهار التدريجي)
    fun countRecitedAyahs(ayahTexts: List<String>, spokenText: String): Int {
        val spokenWords = normalizeArabic(spokenText).split(" ").filter { it.isNotEmpty() }
        if (spokenWords.isEmpty()) return 0
        var count = 0
        var expectedWordsCount = 0
        val expectedPrefix = StringBuilder()
        for ((index, text) in ayahTexts.withIndex()) {
            expectedPrefix.append(" ").append(text)
            expectedWordsCount = normalizeArabic(expectedPrefix.toString()).split(" ").filter { it.isNotEmpty() }.size
            if (spokenWords.size < expectedWordsCount * 0.7) break
            val cut = spokenWords.take(expectedWordsCount).joinToString(" ")
            if (calculateAccuracyPercentage(expectedPrefix.toString(), cut) >= 70.0) count = index + 1 else break
        }
        return count
    }

    // عدد الكلمات المتتابعة من بداية الورد التي نُطقت (مع السماح بتجاوز كلمة أو كلمتين)
    fun countRecitedWords(expectedWords: List<String>, spokenText: String): Int {
        val expected = expectedWords.map { normalizeArabic(it) }
        val spoken = normalizeArabic(spokenText).split(" ").filter { it.isNotEmpty() }
        var pointer = 0
        for (word in spoken) {
            if (pointer >= expected.size) break
            val limit = min(pointer + 2, expected.size - 1)
            for (k in pointer..limit) {
                if (similarWords(word, expected[k])) {
                    pointer = k + 1
                    break
                }
            }
        }
        return pointer
    }

    private fun similarWords(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.isEmpty() || b.isEmpty()) return false
        val longest = max(a.length, b.length)
        if (longest < 3) return false
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            dp[i][j] = min(min(dp[i - 1][j] + 1, dp[i][j - 1] + 1), dp[i - 1][j - 1] + cost)
        }
        return (longest - dp[a.length][b.length]).toDouble() / longest >= 0.7
    }

    private fun levenshteinWords(a: List<String>, b: List<String>): Int {
        val dp = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in 0..a.size) dp[i][0] = i
        for (j in 0..b.size) dp[0][j] = j

        for (i in 1..a.size) {
            for (j in 1..b.size) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[i][j] = min(
                    min(dp[i - 1][j] + 1, dp[i][j - 1] + 1),
                    dp[i - 1][j - 1] + cost
                )
            }
        }
        return dp[a.size][b.size]
    }
}
