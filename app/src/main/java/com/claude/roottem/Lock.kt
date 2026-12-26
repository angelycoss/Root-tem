package com.claude.roottem

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.util.Base64
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Bloqueo local de la app: contraseña (guardada con PBKDF2) y huella opcional. No se comparte con el modo admin. */
object AppLock {
    private fun sp(ctx: Context): SharedPreferences = ctx.getSharedPreferences("roottem_lock", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = sp(ctx).getString("hash", "").orEmpty().isNotEmpty()
    fun bioOn(ctx: Context) = enabled(ctx) && sp(ctx).getBoolean("bio", false)
    fun setBio(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("bio", v).apply()

    private fun hash(pw: String, salt: ByteArray): String {
        val k = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pw.toCharArray(), salt, 60000, 256))
        return Base64.encodeToString(k.encoded, Base64.NO_WRAP)
    }

    fun set(ctx: Context, pw: String) {
        val salt = ByteArray(16); SecureRandom().nextBytes(salt)
        sp(ctx).edit().putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP)).putString("hash", hash(pw, salt))
            .putInt("fails", 0).putLong("until", 0L).apply()
    }

    fun remove(ctx: Context) { sp(ctx).edit().clear().apply() }

    /** Segundos de espera que quedan por demasiados intentos fallidos (0 = se puede intentar). */
    fun wait(ctx: Context): Long {
        val u = sp(ctx).getLong("until", 0L)
        val left = (u - System.currentTimeMillis()) / 1000
        return if (left > 0) left else 0
    }

    fun check(ctx: Context, pw: String): Boolean {
        if (wait(ctx) > 0) return false
        val p = sp(ctx)
        val salt = Base64.decode(p.getString("salt", "") ?: "", Base64.NO_WRAP)
        val ok = try { hash(pw, salt) == p.getString("hash", "") } catch (e: Exception) { false }
        if (ok) { p.edit().putInt("fails", 0).putLong("until", 0L).apply(); return true }
        val f = p.getInt("fails", 0) + 1
        val e = p.edit().putInt("fails", f)
        if (f >= 5) e.putLong("until", System.currentTimeMillis() + minOf(30L * (1L shl minOf(f - 5, 6)), 1800L) * 1000)
        e.apply()
        return false
    }

    /** true si el teléfono tiene huella registrada y se puede usar (Android 10 o más). */
    fun bioAvailable(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return try {
            val bm = ctx.getSystemService(android.hardware.biometrics.BiometricManager::class.java) ?: return false
            val r = if (Build.VERSION.SDK_INT >= 30) bm.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG) else bm.canAuthenticate()
            r == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
        } catch (e: Exception) { false }
    }
}
