package com.jaafer12.tarjoman

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.jaafer12.tarjoman.ui.App
import com.jaafer12.tarjoman.ui.TarjomanTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        CrashLog.install(this)
        Telemetry.init(this) // before the screen: a crash already sent is not offered again
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { TarjomanTheme { App(vm) } }
        if (savedInstanceState == null) handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** The widget or the quick-settings tile: the screen starts the mic once it has the permission. */
    private fun handleQuickMic(intent: Intent?) {
        QuickMic.langOf(intent)?.let { vm.quickMic = it; intent?.action = null }
    }

    /** A voice message shared from WhatsApp (or any app): hear and translate it. */
    private fun handleShare(intent: Intent?) {
        handleQuickMic(intent)
        if (intent?.action != Intent.ACTION_SEND) return
        val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) ?: return
        vm.openSharedAudio(uri, intent.type)
        intent.action = null // handled
    }

    fun hasMic(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.stopAll()
    }
}
