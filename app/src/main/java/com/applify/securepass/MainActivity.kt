package com.applify.securepass

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import android.util.TypedValue
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.applify.securepass.data.VaultManager
import com.google.android.material.snackbar.Snackbar
import java.io.File
import javax.crypto.spec.SecretKeySpec

class MainActivity : AppCompatActivity() {

    private lateinit var vaultManager: VaultManager
    private var isSetupMode = false
    private var enteredCode = ""
    private var pendingCode = "" // For confirmation during setup
    private lateinit var tvInstruction: TextView
    private lateinit var tvError: TextView
    private lateinit var pinDotsContainer: LinearLayout

    // Number pad key buttons (12 keys: 0-9, *, #)
    private val keyButtons = mutableListOf<Button>()
    private lateinit var btnDelete: Button
    private lateinit var btnSubmit: Button
    private var btnBiometric: ImageButton? = null
    private lateinit var prefs: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeHelper.applyTheme(this)
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        val mainRoot: View = findViewById(R.id.mainRoot)
        val baseLeft = mainRoot.paddingLeft
        val baseTop = mainRoot.paddingTop
        val baseRight = mainRoot.paddingRight
        val baseBottom = mainRoot.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(mainRoot) { v, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(
                baseLeft + insets.left,
                baseTop + insets.top,
                baseRight + insets.right,
                baseBottom + insets.bottom
            )
            windowInsets
        }

        prefs = getSharedPreferences("secure_pass_prefs", MODE_PRIVATE)
        vaultManager = VaultManager(this)

        // Bind UI elements
        val ivLockIcon: ImageView? = findViewById(R.id.ivLockIcon)
        ivLockIcon?.setImageResource(ThemeHelper.getCurrentThemeIconResId(this))

        tvInstruction = findViewById(R.id.tvInstruction)
        tvError = findViewById(R.id.tvError)
        pinDotsContainer = findViewById(R.id.pinDotsContainer)

        // Bind 12 key buttons
        keyButtons.clear()
        val keyIds = arrayOf(
            R.id.btnKey0, R.id.btnKey1, R.id.btnKey2,
            R.id.btnKey3, R.id.btnKey4, R.id.btnKey5,
            R.id.btnKey6, R.id.btnKey7, R.id.btnKey8,
            R.id.btnKey9, R.id.btnKey10, R.id.btnKey11
        )
        for (id in keyIds) {
            keyButtons.add(findViewById(id))
        }

        btnDelete = findViewById(R.id.btnDelete)
        btnSubmit = findViewById(R.id.btnSubmit)
        btnBiometric = findViewById(R.id.btnBiometric)

        btnBiometric?.setImageResource(ThemeHelper.getCurrentThemeIconResId(this))

        // Set control pad listeners
        setControlPadListeners()

        // Check if vault already exists
        if (isVaultSetup()) {
            isSetupMode = false
            tvInstruction.text = "Enter your 6-digit code"
            checkBiometricStatus()
        } else {
            isSetupMode = true
            tvInstruction.text = "Create a 6-digit code"
        }

        // Initialize dot display
        updateDotDisplay()

    }

    override fun onResume() {
        super.onResume()
        // Reshuffle numbers on every launch / display of lock screen
        shuffleAndBindNumberPad()
    }

    private fun isVaultSetup(): Boolean {
        val saltFile = File(filesDir, "vault.salt")
        return saltFile.exists()
    }

    private fun shuffleAndBindNumberPad() {
        // Includes digits 0-9 plus '*' and '#'
        val keys = mutableListOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "#")
        keys.shuffle()

        val numberListener = View.OnClickListener { v ->
            val value = (v as Button).text.toString()
            if (value in "0".."9") {
                if (enteredCode.length < 6) {
                    enteredCode += value
                    updateDotDisplay()
                    tvError.visibility = View.GONE
                    if (enteredCode.length == 6) {
                        processCode(enteredCode)
                    }
                }
            } else {
                // '*' or '#' was tapped - PIN accepts numbers only
                tvError.text = "PIN accepts numbers only"
                tvError.visibility = View.VISIBLE
            }
        }

        for (i in keyButtons.indices) {
            keyButtons[i].text = keys[i]
            keyButtons[i].setOnClickListener(numberListener)
        }
    }

    private fun setControlPadListeners() {
        btnDelete.setOnClickListener {
            if (enteredCode.isNotEmpty()) {
                enteredCode = enteredCode.substring(0, enteredCode.length - 1)
                updateDotDisplay()
                tvError.visibility = View.GONE
            }
        }

        btnDelete.setOnLongClickListener {
            if (enteredCode.isNotEmpty()) {
                enteredCode = ""
                updateDotDisplay()
                tvError.visibility = View.GONE
            }
            true
        }

        btnSubmit.setOnClickListener {
            if (enteredCode.length != 6) {
                tvError.text = "Please enter exactly 6 digits."
                tvError.visibility = View.VISIBLE
                return@setOnClickListener
            }
            processCode(enteredCode)
        }
    }

    private fun updateDotDisplay() {
        pinDotsContainer.removeAllViews()

        val typedValue = TypedValue()
        theme.resolveAttribute(androidx.appcompat.R.attr.colorPrimary, typedValue, true)
        val colorPrimary = typedValue.data

        for (i in 0 until 6) {
            val dot = TextView(this)
            dot.text = if (i < enteredCode.length) "●" else "○"
            dot.textSize = 24f
            dot.setTextColor(colorPrimary)
            dot.setPadding(12, 0, 12, 0)
            pinDotsContainer.addView(dot)
        }
    }

    private fun processCode(code: String) {
        try {
            if (isSetupMode) {
                if (pendingCode.isEmpty()) {
                    pendingCode = code
                    enteredCode = ""
                    updateDotDisplay()
                    tvInstruction.text = "Confirm your 6-digit code"
                    shuffleAndBindNumberPad()
                } else {
                    if (code == pendingCode) {
                        vaultManager.setupNewVault(code)
                        recordCodeUnlockTimestamp()
                        isSetupMode = false
                        tvInstruction.text = "Vault created! Now unlock."
                        pendingCode = ""
                        enteredCode = ""
                        updateDotDisplay()
                        Snackbar.make(findViewById(android.R.id.content), "Secure Pass ready!", Snackbar.LENGTH_SHORT).show()
                    } else {
                        tvError.text = "Codes do not match. Try again."
                        tvError.visibility = View.VISIBLE
                        pendingCode = ""
                        enteredCode = ""
                        updateDotDisplay()
                        tvInstruction.text = "Create a 6-digit code"
                        shuffleAndBindNumberPad()
                    }
                }
            } else {
                val waitMs = PinLockout.remainingLockoutMs(this)
                if (waitMs > 0L) {
                    val secs = (waitMs + 999L) / 1000L
                    tvError.text = "Too many attempts. Try again in ${secs}s"
                    tvError.visibility = View.VISIBLE
                    enteredCode = ""
                    updateDotDisplay()
                    return
                }
                vaultManager.unlock(code)
                PinLockout.reset(this)
                recordCodeUnlockTimestamp()
                val intent = Intent(this@MainActivity, VaultActivity::class.java)
                startActivity(intent)
                finish()
            }
        } catch (_: Exception) {
            val lockMs = PinLockout.recordFailure(this)
            tvError.text = if (lockMs > 0L) {
                "Wrong code. Locked for ${(lockMs + 999L) / 1000L}s"
            } else {
                "Wrong code. Please try again."
            }
            tvError.visibility = View.VISIBLE
            enteredCode = ""
            updateDotDisplay()
            shuffleAndBindNumberPad()
        }
    }

    private fun recordCodeUnlockTimestamp() {
        prefs.edit {
            putLong("last_code_time", System.currentTimeMillis())
            putLong("last_code_elapsed", SystemClock.elapsedRealtime())
        }
    }

    private fun isPinReauthRequired(): Boolean {
        val lastWall = prefs.getLong("last_code_time", 0L)
        val lastElapsed = prefs.getLong("last_code_elapsed", -1L)
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()

        val wallClockTampered = lastWall > 0L && nowWall < lastWall
        val wallExpired = lastWall <= 0L || (nowWall - lastWall) >= TWENTY_FOUR_HOURS_MS
        val monoExpired = lastElapsed >= 0L && nowElapsed >= lastElapsed &&
            (nowElapsed - lastElapsed) >= TWENTY_FOUR_HOURS_MS
        return wallClockTampered || wallExpired || monoExpired
    }

    private fun checkBiometricStatus() {
        val biometricEnabled = prefs.getBoolean("fingerprint_enabled", false)
        val encryptedKey = prefs.getString("encrypted_vault_key", null)
        val isExpired = isPinReauthRequired()

        if (biometricEnabled && !encryptedKey.isNullOrBlank()) {
            if (isExpired) {
                btnBiometric?.visibility = View.GONE
                tvInstruction.text = "24h policy: Please enter 6-digit master code"
            } else {
                btnBiometric?.visibility = View.VISIBLE
                btnBiometric?.setOnClickListener { triggerBiometricUnlock(encryptedKey) }
                triggerBiometricUnlock(encryptedKey)
            }
        }
    }

    private fun triggerBiometricUnlock(encryptedKey: String) {
        val payload = runCatching { Base64.decode(encryptedKey, Base64.NO_WRAP) }.getOrNull()
        if (payload == null) {
            Toast.makeText(this, "Invalid biometric key. Please enter PIN.", Toast.LENGTH_SHORT).show()
            return
        }
        BiometricHelper.decryptKeyWithBiometric(
            activity = this,
            encryptedPayload = payload,
            onSuccess = { keyBytes: ByteArray ->
                val key = SecretKeySpec(keyBytes, "AES")
                keyBytes.fill(0)
                vaultManager.unlockWithKey(key)
                startActivity(Intent(this@MainActivity, VaultActivity::class.java))
                finish()
            },
            onError = { msg: String ->
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
            }
        )
    }

    companion object {
        private const val TWENTY_FOUR_HOURS_MS: Long = 24L * 60L * 60L * 1000L
    }
}

internal object PinLockout {
    private const val PREFS_NAME = "secure_pass_prefs"
    private const val KEY_ATTEMPTS = "failed_pin_attempts"
    private const val KEY_LOCKOUT_UNTIL_WALL = "lockout_until_ms"
    private const val KEY_LOCKOUT_SET_WALL = "lockout_set_wall_ms"
    private const val KEY_LOCKOUT_UNTIL_ELAPSED = "lockout_until_elapsed"
    private const val KEY_LOCKOUT_DURATION = "lockout_duration_ms"
    private const val FREE_ATTEMPTS = 3
    private const val BASE_BACKOFF_MS = 30_000L
    private const val MAX_BACKOFF_MS = 15L * 60L * 1000L

    fun remainingLockoutMs(context: android.content.Context): Long {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val untilWall = prefs.getLong(KEY_LOCKOUT_UNTIL_WALL, 0L)
        if (untilWall <= 0L) return 0L

        val setWall = prefs.getLong(KEY_LOCKOUT_SET_WALL, 0L)
        val untilElapsed = prefs.getLong(KEY_LOCKOUT_UNTIL_ELAPSED, 0L)
        val duration = prefs.getLong(KEY_LOCKOUT_DURATION, 0L)
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()

        val monoRemaining = if (untilElapsed > 0L && nowElapsed < untilElapsed) {
            untilElapsed - nowElapsed
        } else {
            0L
        }
        val wallRemaining = if (setWall > 0L && nowWall < setWall) {
            duration
        } else {
            (untilWall - nowWall).coerceAtLeast(0L)
        }
        return maxOf(monoRemaining, wallRemaining)
    }

    fun recordFailure(context: android.content.Context): Long {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val attempts = prefs.getInt(KEY_ATTEMPTS, 0) + 1
        val lockoutMs = if (attempts >= FREE_ATTEMPTS) {
            val shift = (attempts - FREE_ATTEMPTS).coerceAtMost(5)
            (BASE_BACKOFF_MS shl shift).coerceAtMost(MAX_BACKOFF_MS)
        } else {
            0L
        }
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        prefs.edit {
            putInt(KEY_ATTEMPTS, attempts)
            if (lockoutMs > 0L) {
                putLong(KEY_LOCKOUT_SET_WALL, nowWall)
                putLong(KEY_LOCKOUT_UNTIL_WALL, nowWall + lockoutMs)
                putLong(KEY_LOCKOUT_UNTIL_ELAPSED, nowElapsed + lockoutMs)
                putLong(KEY_LOCKOUT_DURATION, lockoutMs)
            }
        }
        return lockoutMs
    }

    fun reset(context: android.content.Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        prefs.edit {
            remove(KEY_ATTEMPTS)
            remove(KEY_LOCKOUT_SET_WALL)
            remove(KEY_LOCKOUT_UNTIL_WALL)
            remove(KEY_LOCKOUT_UNTIL_ELAPSED)
            remove(KEY_LOCKOUT_DURATION)
        }
    }
}
