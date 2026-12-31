package com.applify.securepass

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.service.autofill.Dataset
import android.service.autofill.Field
import android.service.autofill.FillResponse
import android.service.autofill.Presentations
import android.view.ViewGroup
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RemoteViews
import android.widget.Toast
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.applify.securepass.data.VaultManager

class AutofillUnlockActivity : Activity() {
    private var wasUnlocked: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        wasUnlocked = VaultManager.globalKey != null

        val pin = EditText(this).apply {
            hint = "Six-digit vault PIN"
            inputType = 18
            setSingleLine()
        }
        val unlock = Button(this).apply { text = "Unlock and fill" }
        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            addView(pin, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(unlock, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            view.setPadding(
                bars.left + 32,
                bars.top + 32,
                bars.right + 32,
                bars.bottom + 32
            )
            insets
        }
        setContentView(rootLayout)

        unlock.setOnClickListener {
            val waitMs = PinLockout.remainingLockoutMs(this)
            if (waitMs > 0L) {
                val secs = (waitMs + 999L) / 1000L
                Toast.makeText(this, "Too many attempts. Try again in ${secs}s", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            try {
                val manager = VaultManager(this)
                manager.unlock(pin.text.toString())
                PinLockout.reset(this)
                val entries = manager.loadEntries()
                val host = intent.getStringExtra("host").orEmpty()
                val target = intent.getStringExtra("target").orEmpty()
                val userId = intent.autofillIdExtra<AutofillId>("userId")
                val passwordId = intent.autofillIdExtra<AutofillId>("passwordId")
                val matches = entries.filter { item ->
                    val saved = runCatching {
                        (if (item.website.contains("://")) item.website else "https://${item.website}").toUri().host
                    }.getOrNull()
                    saved.equals(host, true) || item.website.equals(target, true)
                }
                pin.text?.clear()
                if (matches.isEmpty()) {
                    Toast.makeText(this, "No matching login found", Toast.LENGTH_SHORT).show()
                    setResult(RESULT_CANCELED)
                    finish()
                    return@setOnClickListener
                }
                val response = FillResponse.Builder()
                matches.forEach { item ->
                    val presentation = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
                        setTextViewText(android.R.id.text1, "${item.website} · ${item.username}")
                    }
                    response.addDataset(loginDataset(presentation, userId, passwordId, item.username, item.password))
                }
                val result = Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, response.build())
                setResult(RESULT_OK, result)
                finish()
            } catch (_: Exception) {
                val lockMs = PinLockout.recordFailure(this)
                val msg = if (lockMs > 0L) {
                    "Wrong PIN. Locked for ${(lockMs + 999L) / 1000L}s"
                } else {
                    "Could not unlock vault. Check your PIN."
                }
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onDestroy() {
        if (!wasUnlocked) {
            VaultManager.clearGlobalKey()
        }
        super.onDestroy()
    }

    private fun loginDataset(
        presentation: RemoteViews,
        userId: AutofillId?,
        passwordId: AutofillId?,
        username: String,
        password: String
    ): Dataset {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            @Suppress("DEPRECATION")
            return Dataset.Builder(presentation).apply {
                userId?.let { setValue(it, AutofillValue.forText(username)) }
                passwordId?.let { setValue(it, AutofillValue.forText(password)) }
            }.build()
        }
        val presentations = Presentations.Builder().setMenuPresentation(presentation).build()
        return Dataset.Builder(presentations).apply {
            userId?.let { setField(it, Field.Builder().setValue(AutofillValue.forText(username)).setPresentations(presentations).build()) }
            passwordId?.let { setField(it, Field.Builder().setValue(AutofillValue.forText(password)).setPresentations(presentations).build()) }
        }.build()
    }

    @Suppress("DEPRECATION")
    private inline fun <reified T : Parcelable> Intent.autofillIdExtra(name: String): T? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) getParcelableExtra(name, T::class.java)
        else getParcelableExtra(name)
}
