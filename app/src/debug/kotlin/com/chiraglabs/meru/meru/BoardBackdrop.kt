package com.chiraglabs.meru.meru

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.view.WindowManager
import android.webkit.WebView
import androidx.core.view.WindowCompat

/**
 * Dev app only: a Meru canvas board's own backdrop (its fake app, every Meru
 * part removed) full screen, so the live bead and card can be checked over
 * exactly what the board drew them over. Turn "inside" on first.
 *
 *   adb shell am start -n com.chiraglabs.sadhana.dev/com.chiraglabs.meru.meru.BoardBackdropActivity --es board Day03Bubble
 */
class BoardBackdropActivity : Activity() {
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        val board = intent.getStringExtra("board") ?: "Day03Bubble"
        setContentView(
            WebView(this).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = true
                // The board's px are dp: no font scaling, no zoom.
                settings.textZoom = 100
                settings.loadWithOverviewMode = false
                settings.useWideViewPort = false
                loadUrl("file:///android_asset/boards/$board.html")
            },
        )
    }
}
