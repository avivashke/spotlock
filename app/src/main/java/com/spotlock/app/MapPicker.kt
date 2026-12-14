package com.spotlock.app

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

class MapBridge(private val onPick: (lat: Double, lon: Double) -> Unit) {

    @JavascriptInterface
    fun onPick(lat: Double, lon: Double) {
        Handler(Looper.getMainLooper()).post { onPick(lat, lon) }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MapPicker(modifier: Modifier = Modifier, onPick: (lat: Double, lon: Double) -> Unit) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = WebViewClient()
                addJavascriptInterface(MapBridge(onPick), "AndroidBridge")
                loadUrl("file:///android_asset/map.html")
            }
        }
    )
}
