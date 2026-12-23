package de.felixdieterle.babaphone

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import de.felixdieterle.babaphone.databinding.ActivitySettingsBinding

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var sharedPreferences: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.settings)

        sharedPreferences = getSharedPreferences("BabaPhonePrefs", Context.MODE_PRIVATE)

        val sensitivity = sharedPreferences.getInt(PREF_SENSITIVITY, 50)
        val volume = sharedPreferences.getInt(PREF_VOLUME, 80)
        val mobileDataEnabled = sharedPreferences.getBoolean(PREF_MOBILE_DATA_ENABLED, false)
        val backendUrl = sharedPreferences.getString(PREF_BACKEND_URL, DEFAULT_BACKEND_URL) ?: DEFAULT_BACKEND_URL

        binding.sensitivitySeekBar.progress = sensitivity
        binding.volumeSeekBar.progress = volume
        binding.sensitivityValue.text = "$sensitivity%"
        binding.volumeValue.text = "$volume%"
        binding.mobileDataSwitch.isChecked = mobileDataEnabled
        binding.backendUrlInput.setText(backendUrl)

        binding.sensitivitySeekBar.setOnSeekBarChangeListener(
            createSeekBarListener(binding.sensitivityValue, PREF_SENSITIVITY)
        )
        binding.volumeSeekBar.setOnSeekBarChangeListener(
            createSeekBarListener(binding.volumeValue, PREF_VOLUME)
        )

        binding.mobileDataSwitch.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferences.edit().putBoolean(PREF_MOBILE_DATA_ENABLED, isChecked).apply()
            if (isChecked) saveBackendUrl() else binding.backendUrlError.visibility = View.GONE
        }

        binding.backendUrlInput.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) saveBackendUrl()
        }
    }

    private fun createSeekBarListener(
        valueTextView: TextView,
        preferenceKey: String
    ) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
            valueTextView.text = "$progress%"
            if (fromUser) {
                sharedPreferences.edit().putInt(preferenceKey, progress).apply()
            }
        }

        override fun onStartTrackingTouch(seekBar: SeekBar?) {}

        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
    }

    private fun saveBackendUrl(): Boolean {
        val url = binding.backendUrlInput.text.toString().trim().trimEnd('/')
        val valid = url.startsWith("http://") || url.startsWith("https://")
        val showError = !valid && binding.mobileDataSwitch.isChecked
        binding.backendUrlError.visibility = if (showError) View.VISIBLE else View.GONE
        if (valid) {
            sharedPreferences.edit().putString(PREF_BACKEND_URL, url).apply()
        }
        return valid
    }

    override fun onPause() {
        super.onPause()
        saveBackendUrl()
    }

    override fun onSupportNavigateUp(): Boolean {
        val valid = saveBackendUrl()
        if (!valid && binding.mobileDataSwitch.isChecked) {
            Toast.makeText(this, getString(R.string.backend_url_invalid), Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, getString(R.string.settings_saved), Toast.LENGTH_SHORT).show()
        }
        finish()
        return true
    }

    companion object {
        const val PREF_SENSITIVITY = "sensitivity"
        const val PREF_VOLUME = "volume"
        const val PREF_MOBILE_DATA_ENABLED = "mobile_data_enabled"
        const val PREF_BACKEND_URL = "backend_url"
        const val DEFAULT_BACKEND_URL = "https://babaphone-backend.example.com"
    }
}
