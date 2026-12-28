package com.etonify.meow_client

import android.os.Bundle
import androidx.activity.ComponentActivity
import com.etonify.meow_client.singbox.SingboxController

/**
 * Translucent trampoline launched by the home-screen widget's PendingIntent.
 * Runs the same toggle as the Quick Settings tile and finishes immediately,
 * so tapping the widget does not open the Flutter UI (except the system VPN
 * consent dialog on the very first start, and when there is no config yet).
 */
class EtonifyWidgetToggleActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            finish()
            return
        }
        runCatching { EtonifyToggle.toggle(this) }
            .onFailure { error ->
                SingboxController.log("error", "widget toggle failed: ${error.message}")
            }
        finish()
    }
}
