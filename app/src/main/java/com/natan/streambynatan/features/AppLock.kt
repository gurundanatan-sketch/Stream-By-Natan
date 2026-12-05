package com.natan.streambynatan.features

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * KUNCI APLIKASI (bawaan mati): sidik jari / wajah, PIN, atau kata sandi.
 * PIN & kata sandi tidak disimpan aslinya, hanya sidik digital (hash) dengan garam acak.
 */
object AppLock {
    private const val AUTH = BiometricManager.Authenticators.BIOMETRIC_WEAK

    fun newSalt(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    fun hash(secret: String, salt: String): String =
        MessageDigest.getInstance("SHA-256").digest((salt + secret).toByteArray()).joinToString("") { "%02x".format(it) }

    fun check(secret: String, salt: String, expected: String): Boolean = expected.isNotBlank() && hash(secret, salt) == expected

    /** null = bisa dipakai; selain itu alasan dalam kalimat. */
    fun biometricProblem(context: Context): String? = when (BiometricManager.from(context).canAuthenticate(AUTH)) {
        BiometricManager.BIOMETRIC_SUCCESS -> null
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "Belum ada sidik jari atau wajah yang didaftarkan di Pengaturan HP."
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> "HP ini tidak punya sensor sidik jari atau wajah."
        else -> "Sidik jari atau wajah sedang tidak bisa dipakai."
    }

    fun prompt(activity: FragmentActivity, onOk: () -> Unit, onFail: (String) -> Unit) {
        val p = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { onOk() }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { onFail(errString.toString()) }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Buka Natara Studio Live")
            .setSubtitle("Tempelkan sidik jari atau lihat ke kamera")
            .setNegativeButtonText("Batal")
            .setAllowedAuthenticators(AUTH)
            .build()
        runCatching { p.authenticate(info) }.onFailure { onFail(it.message ?: "Gagal membuka sidik jari.") }
    }
}
