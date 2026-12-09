package com.example.core.security

import android.util.Log
import com.example.BuildConfig

/**
 * Redacts personal data, tokens, and API credentials before outbound AI requests
 * or diagnostic logs so sensitive user information is never leaked.
 */
object SensitiveDataRedactor {

    private val emailRegex = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val phoneRegex = Regex("(?:\\+?\\d{1,3}[\\s.-]?)?(?:\\(\\d{3}\\)|\\d{3})[\\s.-]?\\d{3}[\\s.-]?\\d{4}")
    private val cardRegex = Regex("\\b(?:\\d[ -]*?){13,19}\\b")
    private val apiKeyRegex = Regex("\\b(AIza[0-9A-Za-z_-]{20,}|sk-[A-Za-z0-9_-]{16,}|ghp_[A-Za-z0-9]{20,}|Bearer\\s+[A-Za-z0-9._-]{12,})\\b")
    private val otpRegex = Regex("(?i)\\b(otp|verification code|passcode|pin|password)\\s*[:\\-#]?\\s*[A-Za-z0-9]{4,12}\\b")

    private val protectedPackageKeywords = listOf(
        "bank", "wallet", "pay", "paypal", "venmo", "cashapp", "stripe",
        "authenticator", "1password", "bitwarden", "keepass", "lastpass",
        "keychain", "settings", "systemui", "packageinstaller"
    )

    fun redactForAiSubmission(text: String, enabled: Boolean = true): String {
        if (!enabled || text.isBlank()) return text
        var result = text
        result = apiKeyRegex.replace(result, "[REDACTED_SECRET]")
        result = emailRegex.replace(result, "[REDACTED_EMAIL]")
        result = cardRegex.replace(result, "[REDACTED_NUMBER]")
        result = phoneRegex.replace(result, "[REDACTED_PHONE]")
        result = otpRegex.replace(result, "[REDACTED_CODE]")
        return result
    }

    fun isProtectedPackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        val lower = packageName.lowercase()
        return protectedPackageKeywords.any { lower.contains(it) }
    }

    fun isProtectedText(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val lower = text.lowercase()
        return lower.contains("password") ||
            lower.contains("cvv") ||
            lower.contains("credit card") ||
            lower.contains("card number") ||
            lower.contains("one-time passcode") ||
            lower.contains("pay now")
    }

    fun safeLogDebug(tag: String, message: String) {
        if (BuildConfig.DEBUG) {
            Log.d(tag, redactForAiSubmission(message, enabled = true))
        }
    }

    fun safeLogError(tag: String, message: String, throwable: Throwable? = null) {
        val cleanMsg = redactForAiSubmission(message, enabled = true)
        if (throwable != null) {
            Log.e(tag, "$cleanMsg (${throwable.javaClass.simpleName})")
        } else {
            Log.e(tag, cleanMsg)
        }
    }
}
