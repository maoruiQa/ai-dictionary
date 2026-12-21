package dev.aidict.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aidict.app.ui.AppNav
import dev.aidict.app.ui.theme.AiDictTheme

class MainActivity : ComponentActivity() {
    private var pendingLookup by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pendingLookup = intent.lookupText()
        val c = container
        setContent {
            val s by c.settings.flow.collectAsStateWithLifecycle()
            AiDictTheme(s.theme, s.fontScale) {
                AppNav(onboarded = s.onboarded, initialLookup = pendingLookup)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingLookup = intent.lookupText()
    }

    private fun Intent.lookupText(): String? = getStringExtra(EXTRA_LOOKUP)

    override fun onStart() {
        super.onStart()
        SyncWorker.syncSoon(this)
    }

    companion object { const val EXTRA_LOOKUP = "lookup" }
}
