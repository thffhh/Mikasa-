package com.mikasa.ai.calls

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import com.mikasa.ai.databinding.ActivityDialerBinding

/** Minimal ACTION_DIAL handler required when the user explicitly selects Mikasa as default dialer. */
class DialerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDialerBinding

    private val callPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) placeCall()
        else Toast.makeText(this, "Call permission is required to place a call.", Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDialerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        val number = intent.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty()
        binding.etPhoneNumber.setText(number)
        binding.btnPlaceCall.setOnClickListener {
            if (binding.etPhoneNumber.text.toString().filter(Char::isDigit).isBlank()) {
                Toast.makeText(this, "Phone number enter kijiye.", Toast.LENGTH_SHORT).show()
            } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                placeCall()
            } else {
                callPermission.launch(Manifest.permission.CALL_PHONE)
            }
        }
    }

    private fun placeCall() {
        val number = binding.etPhoneNumber.text.toString().trim()
        if (number.isBlank()) return
        try {
            val telecom = getSystemService(TelecomManager::class.java)
            telecom.placeCall(Uri.fromParts("tel", number, null), Bundle())
        } catch (_: Exception) {
            // A non-default app falls back to Android's own dialer for final confirmation.
            startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
        }
    }
}
