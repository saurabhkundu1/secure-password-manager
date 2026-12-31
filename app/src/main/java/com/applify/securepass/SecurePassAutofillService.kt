package com.applify.securepass

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.Presentations
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId
import android.widget.RemoteViews
import java.util.Locale

class SecurePassAutofillService : AutofillService() {
    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback
    ) {
        try {
            val structure = request.fillContexts.lastOrNull()?.structure
                ?: return callback.onSuccess(null)
            val ids = mutableListOf<AutofillId>()
            var userId: AutofillId? = null
            val passwordFields = mutableListOf<AutofillId>()
            val emailFields = mutableListOf<AutofillId>()
            val textFields = mutableListOf<AutofillId>()
            var detectedWebDomain: String? = null

            fun visit(node: AssistStructure.ViewNode) {
                if (detectedWebDomain.isNullOrBlank()) {
                    val domain = node.webDomain
                    if (!domain.isNullOrBlank()) {
                        detectedWebDomain = domain.trim().lowercase(Locale.ROOT)
                    }
                }
                val hints = node.autofillHints?.toSet().orEmpty()
                val id = node.autofillId
                val inputClass = node.inputType and InputType.TYPE_MASK_CLASS
                val variation = node.inputType and InputType.TYPE_MASK_VARIATION
                if (id != null && userId == null && hints.any { it in setOf("username", "emailAddress", "email") }) {
                    userId = id
                }
                if (id != null && (hints.contains("password") ||
                        (inputClass == InputType.TYPE_CLASS_TEXT && variation in setOf(
                            InputType.TYPE_TEXT_VARIATION_PASSWORD,
                            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        )))
                ) {
                    passwordFields.add(id)
                }
                if (id != null && node.autofillType == View.AUTOFILL_TYPE_TEXT && inputClass == InputType.TYPE_CLASS_TEXT) {
                    if (variation in setOf(
                            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
                        )
                    ) {
                        emailFields.add(id)
                    } else if (variation !in setOf(
                            InputType.TYPE_TEXT_VARIATION_PASSWORD,
                            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        )
                    ) {
                        textFields.add(id)
                    }
                }
                for (i in 0 until node.childCount) visit(node.getChildAt(i))
            }

            for (i in 0 until structure.windowNodeCount) {
                visit(structure.getWindowNodeAt(i).rootViewNode)
            }
            val passwordId = passwordFields.singleOrNull() ?: return callback.onSuccess(null)
            if (userId == null) {
                userId = emailFields.singleOrNull() ?: textFields.singleOrNull()
            }
            userId?.let(ids::add)
            ids.add(passwordId)
            if (ids.isEmpty()) return callback.onSuccess(null)

            val targetPackage = structure.activityComponent?.packageName.orEmpty()
            val trustedWebDomain = if (targetPackage in KNOWN_BROWSERS && !detectedWebDomain.isNullOrBlank()) {
                detectedWebDomain
            } else {
                null
            }
            val host = trustedWebDomain ?: targetPackage
            val unlock = Intent(this, AutofillUnlockActivity::class.java).apply {
                putExtra("host", host)
                putExtra("target", targetPackage)
                putExtra("userId", userId)
                putExtra("passwordId", passwordId)
            }
            val requestCode = (System.nanoTime() and 0x7fffffffL).toInt()
            val pending = PendingIntent.getActivity(
                this,
                requestCode,
                unlock,
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
            )
            val presentation = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
                setTextViewText(android.R.id.text1, "Unlock SecurePass")
            }
            val response = FillResponse.Builder()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                response.setAuthentication(
                    ids.toTypedArray(),
                    pending.intentSender,
                    Presentations.Builder().setMenuPresentation(presentation).build()
                )
            } else {
                setLegacyAuthentication(response, ids.toTypedArray(), pending.intentSender, presentation)
            }
            callback.onSuccess(response.build())
        } catch (_: Exception) {
            callback.onFailure("SecurePass could not read the unlocked vault")
        }
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) = callback.onSuccess()

    @Suppress("DEPRECATION")
    private fun setLegacyAuthentication(
        response: FillResponse.Builder,
        ids: Array<AutofillId>,
        authentication: android.content.IntentSender,
        presentation: RemoteViews
    ) {
        response.setAuthentication(ids, authentication, presentation)
    }

    private companion object {
        val KNOWN_BROWSERS = setOf(
            "com.android.chrome",
            "com.chrome.beta",
            "com.chrome.dev",
            "com.chrome.canary",
            "org.mozilla.firefox",
            "org.mozilla.firefox_beta",
            "org.mozilla.fenix",
            "org.mozilla.fennec_fdroid",
            "org.mozilla.focus",
            "us.spotco.fennec_dos",
            "com.brave.browser",
            "com.microsoft.emmx",
            "com.opera.browser",
            "com.opera.mini.native",
            "com.vivaldi.browser",
            "com.kiwibrowser.browser",
            "com.duckduckgo.mobile.android",
            "com.sec.android.app.sbrowser",
            "org.bromite.bromite",
            "org.cromite.cromite",
            "app.vanadium.browser",
            "org.torproject.torbrowser"
        )
    }
}
