package com.quranlock.kids.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.time.LocalDate

data class AyahItem(
    val id: Int,
    val surah: String,
    val ayah: Int,
    val text: String
)

class QuranRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("quran_lock_prefs", Context.MODE_PRIVATE)
    private val allAyahs: List<AyahItem> by lazy { loadAyahsFromAssets() }

    private fun loadAyahsFromAssets(): List<AyahItem> {
        val json = context.assets.open("juz_amma.json").bufferedReader().use { it.readText() }
        val type = object : TypeToken<List<AyahItem>>() {}.type
        return Gson().fromJson(json, type)
    }

    fun isTodayUnlocked(): Boolean {
        val today = LocalDate.now().toString()
        val lastUnlockedDate = prefs.getString("unlocked_date", "")
        return today == lastUnlockedDate
    }

    fun getDailyTenAyahs(): List<AyahItem> {
        if (allAyahs.isEmpty()) return emptyList()
        val startIndex = prefs.getInt("current_offset", 0) % allAyahs.size
        val result = mutableListOf<AyahItem>()
        for (i in 0 until 10) {
            result.add(allAyahs[(startIndex + i) % allAyahs.size])
        }
        return result
    }

    fun markTodayCompleted() {
        val today = LocalDate.now().toString()
        val currentOffset = prefs.getInt("current_offset", 0)
        val nextOffset = if (allAyahs.isNotEmpty()) (currentOffset + 10) % allAyahs.size else 0
        prefs.edit()
            .putString("unlocked_date", today)
            .putInt("current_offset", nextOffset)
            .apply()
    }

    fun getParentPin(): String = prefs.getString("parent_pin", "1234") ?: "1234"

    fun setParentPin(newPin: String) {
        prefs.edit().putString("parent_pin", newPin).apply()
    }
}
