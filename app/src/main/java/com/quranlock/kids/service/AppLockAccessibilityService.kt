package com.quranlock.kids.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import com.quranlock.kids.MainActivity
import com.quranlock.kids.data.QuranRepository

/**
 * يعيد شاشة التسميع كلما حاول الطفل فتح أي تطبيق قبل إتمام ورد اليوم
 * أو إدخال رمز الوالدين.
 */
class AppLockAccessibilityService : AccessibilityService() {

    private lateinit var repository: QuranRepository
    private var lastLaunch = 0L

    // تطبيقات يجب أن تبقى متاحة لعمل التسميع والمكالمات الطارئة
    private val alwaysAllowed = setOf(
        "com.android.systemui",
        "com.google.android.googlequicksearchbox",
        "com.google.android.gms",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.android.phone",
        "com.android.server.telecom",
        "com.google.android.dialer",
        "com.android.dialer",
        "com.android.emergency"
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        repository = QuranRepository(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (!::repository.isInitialized) repository = QuranRepository(this)
        if (repository.isTodayUnlocked()) return

        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg in alwaysAllowed || isKeyboard(pkg)) return

        val now = System.currentTimeMillis()
        if (now - lastLaunch < 800) return
        lastLaunch = now

        startActivity(
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
        )
    }

    private fun isKeyboard(pkg: String): Boolean {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        return imm.enabledInputMethodList.any { it.packageName == pkg }
    }

    override fun onInterrupt() {}
}
