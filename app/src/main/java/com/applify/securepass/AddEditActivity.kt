package com.applify.securepass

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.applify.securepass.data.SitePreset
import com.applify.securepass.data.VaultItem
import com.applify.securepass.data.VaultManager
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.textfield.TextInputEditText
import java.util.Objects

class AddEditActivity : BaseLockActivity() {

    private lateinit var etWebsite: TextInputEditText
    private lateinit var etUsername: TextInputEditText
    private lateinit var etPassword: TextInputEditText
    private lateinit var etTotpSecret: TextInputEditText
    private lateinit var etNotes: TextInputEditText
    private lateinit var progressStrength: ProgressBar
    private lateinit var tvStrengthText: TextView
    private lateinit var chipGroupPresets: ChipGroup
    private lateinit var vaultManager: VaultManager
    private var editingItemId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeHelper.applyTheme(this)
        super.onCreate(savedInstanceState)
        if (VaultManager.globalKey == null) {
            lockVault()
            return
        }
        enableEdgeToEdge()
        setContentView(R.layout.activity_add_edit)

        val addEditRoot: View = findViewById(R.id.addEditRoot)
        val baseLeft = addEditRoot.paddingLeft
        val baseTop = addEditRoot.paddingTop
        val baseRight = addEditRoot.paddingRight
        val baseBottom = addEditRoot.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(addEditRoot) { v, windowInsets ->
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

        vaultManager = VaultManager(this)
        val activeKey = VaultManager.globalKey ?: run {
            lockVault()
            return
        }
        vaultManager.unlockWithKey(activeKey)

        etWebsite = findViewById(R.id.etWebsite)
        etUsername = findViewById(R.id.etUsername)
        etPassword = findViewById(R.id.etPassword)
        etTotpSecret = findViewById(R.id.etTotpSecret)
        etNotes = findViewById(R.id.etNotes)
        progressStrength = findViewById(R.id.progressStrength)
        tvStrengthText = findViewById(R.id.tvStrengthText)
        chipGroupPresets = findViewById(R.id.chipGroupPresets)
        val btnGenerate: Button = findViewById(R.id.btnGeneratePassword)
        val btnSave: Button = findViewById(R.id.btnSave)

        setupQuickAddPresets()

        if (intent.hasExtra("ITEM_ID")) {
            editingItemId = intent.getStringExtra("ITEM_ID")
            findViewById<TextView>(R.id.tvFormTitle).text = "Edit login"
            findViewById<TextView>(R.id.tvFormSubtitle).text = "Update this entry in your encrypted vault."
            btnSave.text = "Save changes"
            editingItemId?.let { loadExistingItem(it) }
        }

        // Initial strength check
        updatePasswordStrength(etPassword.text?.toString() ?: "")

        etPassword.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                updatePasswordStrength(s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnGenerate.setOnClickListener { showPasswordGeneratorDialog() }
        btnSave.setOnClickListener { saveEntry() }
    }

    private fun setupQuickAddPresets() {
        chipGroupPresets.removeAllViews()
        for (preset in SitePreset.PRESETS) {
            val chip = Chip(this)
            chip.text = preset.name
            chip.isClickable = true
            chip.setOnClickListener {
                etWebsite.setText(preset.domain)
                val generatedPwd = preset.generatePassword()
                etPassword.setText(generatedPwd)
                Toast.makeText(
                    this,
                    "Applied ${preset.name} rules & generated password!",
                    Toast.LENGTH_SHORT
                ).show()
            }
            chipGroupPresets.addView(chip)
        }
    }

    private fun loadExistingItem(itemId: String) {
        try {
            if (!vaultManager.isUnlocked()) {
                lockVault()
                return
            }
            var found = false
            for (item in vaultManager.loadEntries()) {
                if (Objects.equals(item.id, itemId)) {
                    etWebsite.setText(item.website)
                    etUsername.setText(item.username)
                    etPassword.setText(item.password)
                    etTotpSecret.setText(item.totpSecret)
                    etNotes.setText(item.notes)
                    found = true
                    break
                }
            }
            if (!found) {
                Toast.makeText(this, "Entry not found", Toast.LENGTH_SHORT).show()
                finish()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error loading existing item", e)
            Toast.makeText(this, "Failed to load entry", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun saveEntry() {
        val website = etWebsite.text?.toString()?.trim() ?: ""
        val username = etUsername.text?.toString()?.trim() ?: ""
        val password = etPassword.text?.toString() ?: ""
        val totpSecret = etTotpSecret.text?.toString()?.trim() ?: ""
        val notes = etNotes.text?.toString()?.trim() ?: ""

        if (website.isEmpty() || username.isEmpty() || password.isEmpty()) {
            Toast.makeText(this, "Please fill all required fields", Toast.LENGTH_SHORT).show()
            return
        }
        if (totpSecret.isNotEmpty()) {
            try {
                Totp.code(totpSecret)
            } catch (e: IllegalArgumentException) {
                Toast.makeText(this, e.message ?: "Invalid authenticator secret", Toast.LENGTH_LONG).show()
                return
            }
        }

        try {
            if (!vaultManager.isUnlocked()) {
                lockVault()
                return
            }
            val entries = vaultManager.loadEntries()

            val itemId = editingItemId
            if (itemId != null) {
                for (item in entries) {
                    if (Objects.equals(item.id, itemId)) {
                        item.website = website
                        item.username = username
                        item.password = password
                        item.totpSecret = totpSecret
                        item.notes = notes
                        item.lastChanged = System.currentTimeMillis()
                        break
                    }
                }
            } else {
                entries.add(VaultItem(website, username, password, notes).apply { this.totpSecret = totpSecret })
            }

            vaultManager.saveEntries(entries)
            Toast.makeText(this, "Entry saved!", Toast.LENGTH_SHORT).show()
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, "Error: " + e.message, Toast.LENGTH_LONG).show()
            Log.e(TAG, "Error saving entry", e)
        }
    }

    private fun showPasswordGeneratorDialog() {
        val builder = AlertDialog.Builder(this)
        builder.setTitle(R.string.password_generator_title)
        val dialogView = layoutInflater.inflate(R.layout.dialog_password_generator, null)
        builder.setView(dialogView)

        val radioPassphrase: RadioButton = dialogView.findViewById(R.id.radioPassphrase)
        val characterOptions: View = dialogView.findViewById(R.id.characterOptions)
        val passphraseOptions: View = dialogView.findViewById(R.id.passphraseOptions)
        val spinnerPresets: Spinner = dialogView.findViewById(R.id.spinnerPresets)
        val etLength: TextInputEditText = dialogView.findViewById(R.id.etLength)
        val etWordCount: TextInputEditText = dialogView.findViewById(R.id.etWordCount)
        val cbUpper: CheckBox = dialogView.findViewById(R.id.cbUpper)
        val cbLower: CheckBox = dialogView.findViewById(R.id.cbLower)
        val cbDigits: CheckBox = dialogView.findViewById(R.id.cbDigits)
        val cbSymbols: CheckBox = dialogView.findViewById(R.id.cbSymbols)
        val cbAvoidConfusable: CheckBox = dialogView.findViewById(R.id.cbAvoidConfusable)

        dialogView.findViewById<RadioGroup>(R.id.generatorMode).setOnCheckedChangeListener { _, checkedId ->
            characterOptions.visibility = if (checkedId == R.id.radioCharacterPassword) View.VISIBLE else View.GONE
            passphraseOptions.visibility = if (checkedId == R.id.radioPassphrase) View.VISIBLE else View.GONE
        }

        val presetNames = mutableListOf("Custom Rules")
        presetNames.addAll(SitePreset.PRESETS.map { "${it.name} (${it.length}-char)" })

        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, presetNames)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinnerPresets.adapter = adapter

        spinnerPresets.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position > 0) {
                    val preset = SitePreset.PRESETS[position - 1]
                    etLength.setText(preset.length.toString())
                    cbUpper.isChecked = preset.useUpper
                    cbLower.isChecked = preset.useLower
                    cbDigits.isChecked = preset.useDigits
                    cbSymbols.isChecked = preset.useSymbols
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        builder.setPositiveButton("Generate") { _, _ ->
            val generated = if (radioPassphrase.isChecked) {
                val wordCount = (etWordCount.text?.toString()?.toIntOrNull()
                    ?: PasswordGenerator.DEFAULT_PASSPHRASE_WORD_COUNT)
                    .coerceIn(PasswordGenerator.MIN_PASSPHRASE_WORD_COUNT, PasswordGenerator.MAX_PASSPHRASE_WORD_COUNT)
                val words = resources.openRawResource(R.raw.passphrase_words).bufferedReader().use { it.readLines() }
                PasswordGenerator.generatePassphrase(words, wordCount)
            } else {
                val length = try {
                    val lengthStr = etLength.text?.toString() ?: "16"
                    lengthStr.toInt()
                } catch (e: NumberFormatException) {
                    16
                }
                PasswordGenerator.generate(
                    length,
                    cbUpper.isChecked, cbLower.isChecked,
                    cbDigits.isChecked, cbSymbols.isChecked,
                    cbAvoidConfusable.isChecked
                )
            }
            etPassword.setText(generated)
        }
        builder.setNegativeButton("Cancel", null)
        builder.show()
    }

    private fun updatePasswordStrength(password: String?) {
        val result = PasswordStrengthEstimator.estimate(password)
        progressStrength.progress = result.score
        tvStrengthText.text = "${result.level.label} · ${result.feedback}"
        val color = result.level.colorHex
        tvStrengthText.setTextColor(color)
        progressStrength.progressTintList = ColorStateList.valueOf(color)
    }

    companion object {
        private const val TAG = "AddEditActivity"
    }
}
