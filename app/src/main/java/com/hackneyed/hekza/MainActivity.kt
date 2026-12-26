package com.hackneyed.hekza

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import com.hackneyed.hekza.di.ServiceLocator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hackneyed.hekza.ui.HekzaApp
import com.hackneyed.hekza.ui.theme.HekzaTheme

class MainActivity : ComponentActivity() {
    private var incomingTorrent by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }

        if (savedInstanceState == null) incomingTorrent = torrentFrom(intent)

        setContent {
            HekzaTheme {
                // Paint the Compose root even before the first frame renders,
                // so there is never a transparent gap over the launch window.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface),
                ) {
                    HekzaApp(
                        incomingTorrent = incomingTorrent,
                        onIncomingTorrentHandled = { incomingTorrent = null },
                    )
                }
            }
        }
        ServiceLocator.engine.resumeInterrupted()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        torrentFrom(intent)?.let { incomingTorrent = it }
    }

    /** A .torrent document shared with Hekza by another app. */
    private fun torrentFrom(intent: Intent?): Uri? =
        intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data
}
