package com.yogeshpaliyal.halo.overlay

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yogeshpaliyal.halo.R
import com.yogeshpaliyal.halo.ui.HaloTheme

/**
 * Prominent disclosure for the Screen off action, shown before Halo sends the user to
 * Accessibility settings (Google Play's Accessibility API policy asks for this). It says what
 * the service does, that it reads nothing and collects nothing, and only opens settings when
 * the user taps Agree. Dismissing it in any other way counts as "no" and opens nothing.
 */
class ScreenOffConsentActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            HaloTheme {
                AlertDialog(
                    onDismissRequest = ::finish,
                    title = { Text(stringResource(R.string.screen_off_consent_title)) },
                    text = {
                        Column {
                            Text(stringResource(R.string.screen_off_consent_body))
                            Spacer(Modifier.height(12.dp))
                            Text(
                                stringResource(R.string.screen_off_consent_data),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = ::agree) { Text(stringResource(R.string.screen_off_consent_agree)) }
                    },
                    dismissButton = {
                        TextButton(onClick = ::finish) { Text(stringResource(R.string.screen_off_consent_decline)) }
                    },
                )
            }
        }
    }

    private fun agree() {
        runCatching {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Log.w(TAG, "Couldn't open Accessibility settings", it) }
        finish()
    }

    companion object {
        private const val TAG = "HaloScreenOff"

        fun open(context: Context) {
            val intent = Intent(context, ScreenOffConsentActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            runCatching { context.startActivity(intent) }
                .onFailure { Log.w(TAG, "Couldn't open the Screen off disclosure", it) }
        }
    }
}
