package com.docnest.app

import android.app.Activity
import android.content.Context
import android.util.Base64
import android.view.WindowManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.math.max

object SecurityCore {

    private const val PREF_NAME = "secure_vault_prefs"

    // ✅ App PIN (4 digits) - used by VaultUnlockActivity
    private const val K_PIN_HASH = "pin_hash_b64"
    private const val K_PIN_SALT = "pin_salt_b64"
    private const val K_PIN_ITERS = "pin_iters"

    // ✅ Master Password (6+ chars) - used by your "Update Password" screen (newPin())
    private const val K_MP_HASH = "master_hash_b64"
    private const val K_MP_SALT = "master_salt_b64"
    private const val K_MP_ITERS = "master_iters"

    // Lock state
    private const val K_UNLOCKED_AT = "unlocked_at_ms"
    private const val K_LAST_BACKUP_TS = "last_backup_ts"
    private const val K_LAST_BACKUP_SIZE = "last_backup_size"
    private const val K_LAST_BACKUP_DOCS = "last_backup_docs"
    private const val K_LAST_BACKUP_FILE = "last_backup_file"
    // Settings
    private const val K_BIOMETRIC = "biometric_enabled"
    private const val K_BIO_APP_UNLOCK = "biometric_app_unlock"
    private const val K_BIO_SENSITIVE = "biometric_sensitive_actions"

    private const val K_SCREENSHOT = "screenshot_protection"
    private const val K_RECORDING = "screen_recording_block"
    private const val K_BANNER = "screenshot_warning_banner"

    private const val K_AUTOLOCK_MS = "auto_lock_ms"
    private const val K_LOCK_ON_BACKGROUND = "lock_on_background"

    // Logs
    private const val K_LOGS = "security_logs_json"

    private const val KEY_LEN_BITS = 256
    private const val SALT_LEN = 16

    private const val PIN_ITERS = 90_000
    private const val MASTER_ITERS = 120_000

    @Volatile private var prefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return

            val appCtx = context.applicationContext
            val masterKey = MasterKey.Builder(appCtx)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            prefs = EncryptedSharedPreferences.create(
                appCtx,
                PREF_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )

            val p = prefs!!

            if (!p.contains(K_AUTOLOCK_MS)) p.edit().putLong(K_AUTOLOCK_MS, 5 * 60_000L).apply()
            if (!p.contains(K_LOCK_ON_BACKGROUND)) p.edit().putBoolean(K_LOCK_ON_BACKGROUND, true).apply()

            if (!p.contains(K_SCREENSHOT)) p.edit().putBoolean(K_SCREENSHOT, true).apply()
            if (!p.contains(K_RECORDING)) p.edit().putBoolean(K_RECORDING, true).apply()
            if (!p.contains(K_BANNER)) p.edit().putBoolean(K_BANNER, true).apply()

            if (!p.contains(K_BIO_APP_UNLOCK)) p.edit().putBoolean(K_BIO_APP_UNLOCK, true).apply()
            if (!p.contains(K_BIO_SENSITIVE)) p.edit().putBoolean(K_BIO_SENSITIVE, false).apply()
        }
    }

    private fun p(): android.content.SharedPreferences {
        return prefs ?: throw IllegalStateException("SecurityCore not initialized. Call SecurityCore.init(appContext).")
    }

    // ---------------- Lock / unlock ----------------

    fun lockNow(reason: String = "Locked") = markLocked(reason)
    fun unlockNow(reason: String = "Unlocked") = markUnlocked(reason)

    fun markUnlocked(reason: String) {
        p().edit().putLong(K_UNLOCKED_AT, System.currentTimeMillis()).apply()
        addLog("Vault Unlocked", reason, true)
    }

    fun markLocked(reason: String = "App backgrounded") {
        // ✅ Lock only if any security is configured
        if (!hasPin() && !hasVaultPassword()) return
        p().edit().putLong(K_UNLOCKED_AT, 0L).apply()
        addLog("Vault Locked", reason, true)
    }

    fun isLockedNow(): Boolean {
        // ✅ Lock behavior is relevant only when app has a PIN (VaultUnlockActivity)
        if (!hasPin()) return false

        val autolock = getAutoLockMs()
        if (autolock == Long.MAX_VALUE) return false

        val unlockedAt = p().getLong(K_UNLOCKED_AT, 0L)
        if (unlockedAt <= 0L) return true

        return (System.currentTimeMillis() - unlockedAt) > autolock
    }
    data class BackupMeta(
        val timestampMs: Long,
        val sizeBytes: Long,
        val docCount: Int,
        val fileName: String
    )

    fun getAutoLockMs(): Long = p().getLong(K_AUTOLOCK_MS, 5 * 60_000L)
    fun setLastBackupMeta(meta: BackupMeta) {
        p().edit()
            .putLong(K_LAST_BACKUP_TS, meta.timestampMs)
            .putLong(K_LAST_BACKUP_SIZE, meta.sizeBytes)
            .putInt(K_LAST_BACKUP_DOCS, meta.docCount)
            .putString(K_LAST_BACKUP_FILE, meta.fileName)
            .apply()
        addLog("Backup Created", "Saved ${meta.docCount} items", true)
    }

    fun getLastBackupMeta(): BackupMeta? {
        val ts = p().getLong(K_LAST_BACKUP_TS, 0L)
        val size = p().getLong(K_LAST_BACKUP_SIZE, 0L)
        val docs = p().getInt(K_LAST_BACKUP_DOCS, 0)
        val file = p().getString(K_LAST_BACKUP_FILE, null) ?: return null
        if (ts <= 0L) return null
        return BackupMeta(ts, size, docs, file)
    }
    fun setAutoLockMs(ms: Long) {
        p().edit().putLong(K_AUTOLOCK_MS, ms).apply()
        addLog("Auto-Lock Updated", "Auto-lock set to ${ms}ms", true)
    }

    fun isLockOnBackgroundEnabled(): Boolean = p().getBoolean(K_LOCK_ON_BACKGROUND, true)

    fun setLockOnBackgroundEnabled(enabled: Boolean) {
        p().edit().putBoolean(K_LOCK_ON_BACKGROUND, enabled).apply()
        addLog("Background Lock", if (enabled) "Enabled" else "Disabled", true)
    }

    // ---------------- ✅ App PIN (4 digits) ----------------

    fun hasPin(): Boolean {
        return !p().getString(K_PIN_HASH, null).isNullOrBlank() &&
                !p().getString(K_PIN_SALT, null).isNullOrBlank()
    }

    fun setPin(pin4: CharArray) {
        require(pin4.size == 4) { "PIN must be 4 digits" }
        require(pin4.all { it.isDigit() }) { "PIN must be numeric" }

        val salt = ByteArray(SALT_LEN).also { SecureRandom().nextBytes(it) }
        val iters = PIN_ITERS
        val hash = pbkdf2(pin4, salt, iters)
        zeroize(pin4)

        p().edit()
            .putString(K_PIN_SALT, b64(salt))
            .putString(K_PIN_HASH, b64(hash))
            .putInt(K_PIN_ITERS, iters)
            .apply()

        addLog("PIN Set", "App PIN configured", true)
    }

    fun verifyPin(pin4: CharArray): Boolean {
        val saltB64 = p().getString(K_PIN_SALT, null) ?: run { zeroize(pin4); return false }
        val hashB64 = p().getString(K_PIN_HASH, null) ?: run { zeroize(pin4); return false }
        val iters = max(30_000, p().getInt(K_PIN_ITERS, PIN_ITERS))

        val salt = b64d(saltB64)
        val expected = b64d(hashB64)

        val candidate = pbkdf2(pin4, salt, iters)
        zeroize(pin4)

        return constantTimeEquals(expected, candidate)
    }

    fun changePin(oldPin: CharArray, newPin: CharArray): Boolean {
        if (!hasPin()) {
            zeroize(oldPin); zeroize(newPin)
            return false
        }

        val ok = verifyPin(oldPin) // zeroized inside
        if (!ok) {
            zeroize(newPin)
            return false
        }

        setPin(newPin) // zeroized inside
        addLog("PIN Updated", "App PIN changed", true)
        return true
    }

    // ---------------- ✅ Master Password (6+ chars) ----------------
    // This is what your "Update Password" screen should use.

    fun hasVaultPassword(): Boolean {
        return !p().getString(K_MP_HASH, null).isNullOrBlank() &&
                !p().getString(K_MP_SALT, null).isNullOrBlank()
    }

    // ✅ Compatibility: your older code calls this
    fun hasMasterPassword(): Boolean = hasPin() || hasVaultPassword()

    fun setVaultPassword(password: CharArray) {
        require(password.size >= 6) { "Password must be at least 6 characters" }

        val salt = ByteArray(SALT_LEN).also { SecureRandom().nextBytes(it) }
        val iters = MASTER_ITERS
        val hash = pbkdf2(password, salt, iters)
        zeroize(password)

        p().edit()
            .putString(K_MP_SALT, b64(salt))
            .putString(K_MP_HASH, b64(hash))
            .putInt(K_MP_ITERS, iters)
            .apply()

        addLog("Master Password Set", "Vault password configured", true)
    }

    fun verifyVaultPassword(password: CharArray): Boolean {
        val saltB64 = p().getString(K_MP_SALT, null) ?: run { zeroize(password); return false }
        val hashB64 = p().getString(K_MP_HASH, null) ?: run { zeroize(password); return false }
        val iters = max(30_000, p().getInt(K_MP_ITERS, MASTER_ITERS))

        val salt = b64d(saltB64)
        val expected = b64d(hashB64)

        val candidate = pbkdf2(password, salt, iters)
        zeroize(password)

        return constantTimeEquals(expected, candidate)
    }

    fun changeVaultPassword(current: CharArray, newPassword: CharArray): Boolean {
        if (!hasVaultPassword()) {
            zeroize(current); zeroize(newPassword)
            return false
        }
        val ok = verifyVaultPassword(current) // zeroized inside
        if (!ok) {
            zeroize(newPassword)
            return false
        }
        setVaultPassword(newPassword) // zeroized inside
        addLog("Master Password Updated", "Vault password changed", true)
        return true
    }

    // ✅ As requested: newPin()
    // Your update-password screen can call: SecurityCore.newPin(newStr.toCharArray())
    fun newPin(newPassword: CharArray) {
        setVaultPassword(newPassword)
    }

    // ---------------- Screenshot protection ----------------

    fun isScreenshotProtectionEnabled(): Boolean = p().getBoolean(K_SCREENSHOT, true)

    /**
     * ✅ Persist setting ONLY (safe to call from switches):
     * SecurityCore.setScreenshotProtection(true/false)
     */
    fun setScreenshotProtection(enabled: Boolean) {
        setScreenshotProtectionEnabled(enabled)
    }
    fun setScreenshotProtectionEnabled(enabled: Boolean) {
        p().edit().putBoolean(K_SCREENSHOT, enabled).commit()
        addLog("Screenshot Protection", if (enabled) "Enabled" else "Disabled", true)
        if (enabled) p().edit().putBoolean(K_RECORDING, true).commit()
    }

    fun setBiometricEnabled(enabled: Boolean) {
        p().edit().putBoolean(K_BIOMETRIC, enabled).commit()
        addLog("Biometric Setting", if (enabled) "Enabled" else "Disabled", true)
        if (!enabled) {
            p().edit()
                .putBoolean(K_BIO_APP_UNLOCK, false)
                .putBoolean(K_BIO_SENSITIVE, false)
                .commit()
        }
    }



    /**
     * ✅ Apply FLAG_SECURE to an Activity immediately.
     * Call from onCreate/onResume of screens you want protected.
     */
    fun applyScreenshotProtection(activity: Activity, enabled: Boolean = isScreenshotProtectionEnabled()) {
        val w = activity.window ?: return
        if (enabled) {
            w.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    fun isScreenRecordingBlockEnabled(): Boolean = p().getBoolean(K_RECORDING, true)

    fun setScreenRecordingBlockEnabled(enabled: Boolean) {
        p().edit().putBoolean(K_RECORDING, enabled).apply()
        addLog("Screen Recording", if (enabled) "Blocked" else "Not blocked (UI only)", true)
    }

    fun isScreenshotBannerEnabled(): Boolean = p().getBoolean(K_BANNER, true)

    fun setScreenshotBannerEnabled(enabled: Boolean) {
        p().edit().putBoolean(K_BANNER, enabled).apply()
        addLog("Protection Banner", if (enabled) "Shown" else "Hidden", true)
    }

    // ---------------- Biometric ----------------

    fun isBiometricEnabled(): Boolean = p().getBoolean(K_BIOMETRIC, false)



    fun isBiometricAppUnlockEnabled(): Boolean = p().getBoolean(K_BIO_APP_UNLOCK, true)

    fun setBiometricAppUnlockEnabled(enabled: Boolean) {
        p().edit().putBoolean(K_BIO_APP_UNLOCK, enabled).apply()
        addLog("Biometric App Unlock", if (enabled) "Enabled" else "Disabled", true)
    }

    fun isBiometricSensitiveActionsEnabled(): Boolean = p().getBoolean(K_BIO_SENSITIVE, false)

    fun setBiometricSensitiveActionsEnabled(enabled: Boolean) {
        p().edit().putBoolean(K_BIO_SENSITIVE, enabled).apply()
        addLog("Biometric Sensitive Actions", if (enabled) "Enabled" else "Disabled", true)
    }

    // ---------------- Logs ----------------

    data class SecurityLog(
        val title: String,
        val timestamp: String,
        val status: String,
        val isSuccess: Boolean
    )

    fun clearLogs() {
        p().edit().putString(K_LOGS, "[]").apply()
    }

    fun addLog(title: String, status: String, success: Boolean) {
        val arr = try { JSONArray(p().getString(K_LOGS, "[]") ?: "[]") } catch (_: Throwable) { JSONArray() }

        val obj = JSONObject().apply {
            put("title", title)
            put("timestamp", TimeUtil.nowPretty())
            put("status", status)
            put("success", success)
        }

        val newArr = JSONArray()
        newArr.put(obj)
        for (i in 0 until arr.length()) newArr.put(arr.optJSONObject(i))

        val capped = JSONArray()
        val maxN = minOf(200, newArr.length())
        for (i in 0 until maxN) capped.put(newArr.getJSONObject(i))

        p().edit().putString(K_LOGS, capped.toString()).apply()
    }

    fun getLogs(): List<SecurityLog> {
        val arr = try { JSONArray(p().getString(K_LOGS, "[]") ?: "[]") } catch (_: Throwable) { JSONArray() }
        val out = ArrayList<SecurityLog>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                SecurityLog(
                    o.optString("title", ""),
                    o.optString("timestamp", ""),
                    o.optString("status", ""),
                    o.optBoolean("success", true)
                )
            )
        }
        return out
    }

    // ---------------- Crypto helpers ----------------

    private fun pbkdf2(password: CharArray, salt: ByteArray, iters: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iters, KEY_LEN_BITS)
        val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return skf.generateSecret(spec).encoded
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var r = 0
        for (i in a.indices) r = r or (a[i].toInt() xor b[i].toInt())
        return r == 0
    }

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun b64d(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP)

    private fun zeroize(chars: CharArray) {
        for (i in chars.indices) chars[i] = '\u0000'
    }
}
