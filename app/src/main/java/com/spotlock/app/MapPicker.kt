package com.spotlock.app

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader

class MapBridge(private val onPick: (lat: Double, lon: Double, address: String) -> Unit) {

    @JavascriptInterface
    fun onPick(lat: Double, lon: Double, address: String?) {
        val text = address?.trim().orEmpty()
        Handler(Looper.getMainLooper()).post { onPick(lat, lon, text) }
    }
}

private const val ASSET_HOST = "appassets.androidplatform.net"
private const val PAGE_URL = "https://$ASSET_HOST/assets/map.html"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MapPicker(
    modifier: Modifier = Modifier,
    onPick: (lat: Double, lon: Double, address: String) -> Unit
) {
    // The page ships in the APK. It is served to the WebView through a local
    // https address, because a file:// page cannot call web services such as
    // the address search, and some phones refuse to show it at all.
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    Box(modifier = modifier.background(Color.White)) {
        val message = error
        if (message == null) {
            key(attempt) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        val loader = WebViewAssetLoader.Builder()
                            .addPathHandler(
                                "/assets/",
                                WebViewAssetLoader.AssetsPathHandler(context)
                            )
                            .build()

                        WebView(context).apply {
                            setBackgroundColor(AndroidColor.WHITE)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView,
                                    request: WebResourceRequest
                                ): WebResourceResponse? {
                                    return loader.shouldInterceptRequest(request.url)
                                }

                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    err: WebResourceError
                                ) {
                                    if (request.isForMainFrame) {
                                        error = "The map page did not load: " +
                                            (err.description?.toString() ?: "unknown error")
                                    }
                                }

                                override fun onReceivedHttpError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    res: WebResourceResponse
                                ) {
                                    if (request.isForMainFrame) {
                                        error = "The map page did not load: " +
                                            "server error ${res.statusCode}"
                                    }
                                }
                            }
                            addJavascriptInterface(MapBridge(onPick), "AndroidBridge")
                            loadUrl(PAGE_URL)
                        }
                    }
                )
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(Color.White)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(48.dp))
                Text(
                    "The map did not open.",
                    fontSize = 18.sp,
                    color = Color(0xFF111827)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    message,
                    fontSize = 13.sp,
                    color = Color(0xFF6B7280)
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = {
                    error = null
                    attempt++
                }) {
                    Text("Try again")
                }
            }
        }
    }
}
