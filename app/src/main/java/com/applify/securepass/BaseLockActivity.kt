package com.applify.securepass

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import com.applify.securepass.data.VaultManager

abstract class BaseLockActivity : AppCompatActivity() {

    private val lockHandler = Handler(Looper.getMainLooper())
    private val lockRunnable = Runnable { lockVault() }

    private var autoLockTime: Long = DEFAULT_AUTO_LOCK_MS
    private var pausedAt: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        loadAutoLockTime()
    }

    override fun onResume() {
        super.onResume()
        loadAutoLockTime()

        if (VaultManager.globalKey == null) {
            lockVault()
            return
        }

        if (autoLockTime > 0L && pausedAt > 0L &&
            SystemClock.elapsedRealtime() - pausedAt >= autoLockTime
        ) {
            pausedAt = 0L
            lockVault()
            return
        }

        pausedAt = 0L
        resetTimer()
    }

    override fun onPause() {
        super.onPause()
        pausedAt = SystemClock.elapsedRealtime()
        stopTimer()
    }

    override fun onDestroy() {
        stopTimer()
        super.onDestroy()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        resetTimer()
    }

    protected fun loadAutoLockTime() {
        val prefs = getSharedPreferences("secure_pass_prefs", MODE_PRIVATE)
        autoLockTime = prefs.getLong("auto_lock_time", DEFAULT_AUTO_LOCK_MS)
    }

    protected fun resetTimer() {
        stopTimer()
        if (autoLockTime > 0L) {
            lockHandler.postDelayed(lockRunnable, autoLockTime)
        }
    }

    protected fun stopTimer() {
        lockHandler.removeCallbacks(lockRunnable)
    }

    protected open fun lockVault() {
        stopTimer()
        VaultManager.clearGlobalKey()
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(intent)
        finish()
    }

    companion object {
        const val DEFAULT_AUTO_LOCK_MS: Long = 60_000L
    }
}
