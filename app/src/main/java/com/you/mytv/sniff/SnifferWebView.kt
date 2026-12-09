package com.you.mytv.sniff

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebSettings
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.you.mytv.sources.StreamUrl

/**
 * Hidden WebView + injected JS hooks (jwplayer/Hls hooks, auto-click, anti-bot stubs).
 * Sniffs HLS/MP4 URLs from embed pages, matching Brody's TV sniffer architecture.
 */
class SnifferWebView(private val context: Context) {

    private var webView: WebView? = null
    private var onFoundCallback: ((StreamUrl) -> Unit)? = null
    private val scope = CoroutineScope(Dispatchers.IO)

    fun onFound(callback: (StreamUrl) -> Unit) {
        onFoundCallback = callback
    }

    fun attachTo(container: ViewGroup) {
        if (webView != null) return
        val wv = WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(1, 1) // Hidden, 1x1 px
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = false
                allowContentAccess = false
            }
            webChromeClient = WebChromeClient()
            webViewClient = SnifferWebViewClient()
            addJavascriptInterface(SnifferJSInterface(), "Sniffer")
        }
        webView = wv
        container.addView(wv)
    }

    fun load(url: String, wrapReferrer: String? = null) {
        webView?.apply {
            val headers = java.util.HashMap<String, String>()
            wrapReferrer?.let { headers["Referer"] = it }
            headers["User-Agent"] = "Mozilla/5.0 (Linux; Android 10; TV) AppleWebKit/537.36"
            loadUrl(url, headers)
        }
    }

    fun stop() {
        webView?.destroy()
        webView = null
    }

    inner class SnifferWebViewClient : WebViewClient() {
        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            // Inject sniffing JS after page load
            injectSnifferJS(view!!)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
            return false
        }
    }

    private fun injectSnifferJS(view: WebView) {
        val js = """
            (function() {
                // Hook Hls.js
                if (window.Hls) {
                    var origLoadSource = window.Hls.prototype.loadSource;
                    window.Hls.prototype.loadSource = function(url) {
                        window.Sniffer.onFound(url, 'hls');
                        return origLoadSource.apply(this, arguments);
                    };
                }
                // Hook jwplayer
                if (window.jwplayer) {
                    var origSetup = window.jwplayer;
                    window.jwplayer = function(id) {
                        var instance = origSetup.apply(this, arguments);
                        var origLoad = instance.load;
                        instance.load = function(playlist) {
                            if (playlist && playlist.sources) {
                                playlist.sources.forEach(function(s) {
                                    if (s.file && (s.file.includes('.m3u8') || s.file.includes('.mp4'))) {
                                        window.Sniffer.onFound(s.file, 'jwplayer');
                                    }
                                });
                            }
                            return origLoad.apply(this, arguments);
                        };
                        return instance;
                    };
                }
                // Hook video elements
                document.addEventListener('play', function(e) {
                    if (e.target.src && (e.target.src.includes('.m3u8') || e.target.src.includes('.mp4'))) {
                        window.Sniffer.onFound(e.target.src, 'video');
                    }
                }, true);
                // Auto-click common play buttons
                setTimeout(function() {
                    document.querySelectorAll('button, .play, [class*="play"], [id*="play"]').forEach(function(el) {
                        if (el.offsetParent !== null) el.click();
                    });
                }, 2000);
            })();
        """.trimIndent()
        view.evaluateJavascript(js, null)
    }

    inner class SnifferJSInterface {
        @JavascriptInterface
        fun onFound(url: String, source: String) {
            scope.launch {
                // Filter to only HLS/MP4
                if (url.contains(".m3u8") || url.contains(".mp4") || url.contains("manifest.mpd")) {
                    val streamUrl = StreamUrl(
                        url = url,
                        sourceName = "Sniffed:$source",
                        referer = webView?.url,
                        userAgent = "Mozilla/5.0 (Linux; Android 10; TV) AppleWebKit/537.36"
                    )
                    onFoundCallback?.invoke(streamUrl)
                }
            }
        }
    }
}