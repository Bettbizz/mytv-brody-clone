package app.bizzflix.tv.sniff

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import app.bizzflix.tv.sources.StreamUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Hidden WebView that runs an embed page's own player and reports the HLS/MP4 URL it loads.
 *
 * Three detection layers (same idea as Brody's TV):
 *  1. `shouldInterceptRequest` sees every network request the page makes.
 *  2. Injected JS hooks Hls.js, jwplayer, fetch/XHR and <video> elements.
 *  3. Auto-click of play buttons so pages that wait for a tap still start.
 */
class SnifferWebView(private val context: Context) {

    private var webView: WebView? = null
    private var onFoundCallback: ((StreamUrl) -> Unit)? = null
    private val scope = CoroutineScope(Dispatchers.IO)
    private val seen = ConcurrentHashMap.newKeySet<String>()

    fun onFound(callback: (StreamUrl) -> Unit) {
        onFoundCallback = callback
    }

    fun isAttached(): Boolean = webView != null

    @SuppressLint("SetJavaScriptEnabled")
    fun attachTo(container: ViewGroup) {
        if (webView != null) return
        CookieManager.getInstance().setAcceptCookie(true)
        val wv = WebView(context).apply {
            // Full-size but invisible: sites that check viewport size still build their player,
            // and the user never sees or focuses it.
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            visibility = View.INVISIBLE
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                userAgentString = USER_AGENT
            }
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    Log.d(TAG, "console: ${message.message()} @ ${message.sourceId()}:${message.lineNumber()}")
                    return true
                }
            }
            webViewClient = SnifferClient()
            addJavascriptInterface(SnifferJSInterface(), "Sniffer")
        }
        webView = wv
        container.addView(wv)
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun load(url: String, wrapReferrer: String? = null) {
        val wv = webView ?: return
        val headers = HashMap<String, String>()
        wrapReferrer?.let { headers["Referer"] = it }
        headers["User-Agent"] = USER_AGENT
        wv.loadUrl(url, headers)
    }

    fun stop() {
        webView?.let { wv ->
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.removeAllViews()
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        }
        webView = null
        seen.clear()
        onFoundCallback = null
    }

    private fun report(url: String, how: String) {
        if (url.isBlank() || !url.startsWith("http")) return
        val lower = url.lowercase()
        if (lower.contains("youtube") || lower.contains("image.tmdb") || lower.contains("doubleclick")) return
        val isPlaylist = lower.contains(".m3u8") || lower.contains(".mpd") ||
            lower.contains("manifest") || lower.contains("/playlist")
        val isFile = lower.contains(".mp4") || lower.contains(".m4v")
        if (!isPlaylist && !isFile) return
        if (!seen.add(url)) return

        val page = webView?.url
        val stream = StreamUrl(
            url = url,
            sourceName = "Sniffed:$how",
            referer = page,
            origin = page?.let { runCatching { "https://${java.net.URI(it).host}" }.getOrNull() },
            userAgent = USER_AGENT,
            cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull(),
            isDirect = true,
            mimeType = when {
                lower.contains(".m3u8") -> "application/x-mpegURL"
                lower.contains(".mpd") || lower.contains("manifest") -> "application/dash+xml"
                else -> null
            }
        )
        onFoundCallback?.invoke(stream)
    }

    private inner class SnifferClient : WebViewClient() {

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            view?.let { injectSnifferJS(it) }
        }

        override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?
        ): WebResourceResponse? {
            val url = request?.url?.toString()
            if (url != null) {
                Log.d(TAG, "req: $url")
                if (url.contains(".m3u8", true) || url.contains(".mp4", true)) report(url, "network")
            }
            return null
        }

        override fun onLoadResource(view: WebView?, url: String?) {
            super.onLoadResource(view, url)
            url?.let { if (it.contains(".m3u8", true) || it.contains(".mp4", true)) report(it, "resource") }
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            return false
        }
    }

    private fun injectSnifferJS(view: WebView) {
        val js = """
            (function() {
                if (window.__mytvHooked) return;
                window.__mytvHooked = true;

                function send(u, how) {
                    try { if (u && typeof u === 'string') window.Sniffer.onFound(u, how); } catch (e) {}
                }
                function scan(text, how) {
                    if (!text) return;
                    try {
                        var re = /https?:\/\/[^"'\s\\<>]+?\.(m3u8|mp4)[^"'\s\\<>]*/gi;
                        var m; while ((m = re.exec(text)) !== null) send(m[0], how);
                    } catch (e) {}
                }

                // Hls.js
                function hookHls() {
                    if (!window.Hls || !window.Hls.prototype || window.Hls.prototype.__mytv) return;
                    window.Hls.prototype.__mytv = true;
                    var orig = window.Hls.prototype.loadSource;
                    window.Hls.prototype.loadSource = function(url) {
                        send(url, 'hls');
                        return orig.apply(this, arguments);
                    };
                }

                // jwplayer
                function hookJw() {
                    if (!window.jwplayer || window.jwplayer.__mytv) return;
                    var origJw = window.jwplayer;
                    var wrapped = function() {
                        var inst = origJw.apply(this, arguments);
                        if (inst && !inst.__mytv) {
                            inst.__mytv = true;
                            var origLoad = inst.load;
                            if (origLoad) {
                                inst.load = function(playlist) {
                                    try {
                                        var list = playlist && playlist.sources ? playlist.sources : (playlist && playlist.playlist ? playlist.playlist : []);
                                        for (var i = 0; i < list.length; i++) {
                                            var file = list[i].file || (list[i].sources && list[i].sources[0] && list[i].sources[0].file);
                                            if (file) send(file, 'jwplayer');
                                        }
                                    } catch (e) {}
                                    return origLoad.apply(this, arguments);
                                };
                            }
                        }
                        return inst;
                    };
                    for (var k in origJw) { try { wrapped[k] = origJw[k]; } catch (e) {} }
                    wrapped.__mytv = true;
                    window.jwplayer = wrapped;
                }

                // fetch / XHR
                if (window.fetch && !window.fetch.__mytv) {
                    var origFetch = window.fetch;
                    var wf = function() {
                        return origFetch.apply(this, arguments).then(function(r) {
                            try { r.clone().text().then(function(t) { scan(t, 'fetch'); }); } catch (e) {}
                            return r;
                        });
                    };
                    wf.__mytv = true;
                    window.fetch = wf;
                }
                if (window.XMLHttpRequest && !window.XMLHttpRequest.prototype.__mytv) {
                    window.XMLHttpRequest.prototype.__mytv = true;
                    var origOpen = window.XMLHttpRequest.prototype.open;
                    window.XMLHttpRequest.prototype.open = function() {
                        this.addEventListener('load', function() {
                            try { scan(this.responseText, 'xhr'); } catch (e) {}
                        });
                        return origOpen.apply(this, arguments);
                    };
                }

                // <video> sources
                document.addEventListener('play', function(e) {
                    var v = e.target;
                    if (!v) return;
                    if (v.src) send(v.src, 'video');
                    if (v.currentSrc) send(v.currentSrc, 'video');
                    if (v.querySelectorAll) {
                        v.querySelectorAll('source').forEach(function(s) { if (s.src) send(s.src, 'video'); });
                    }
                }, true);

                function autoClick() {
                    hookHls(); hookJw();
                    var sel = 'button, a, [role="button"], .play, [class*="play"], [id*="play"], [aria-label*="lay"], .server, [class*="server"]';
                    try {
                        document.querySelectorAll(sel).forEach(function(el) {
                            if (el.offsetParent === null) return;
                            var label = ((el.innerText || '') + ' ' + (el.getAttribute('aria-label') || '') + ' ' + (el.className || '')).toLowerCase();
                            if (/subtitle|download|share|report|settings|quality/.test(label)) return;
                            try { el.click(); } catch (e) {}
                        });
                    } catch (e) {}
                    try {
                        var v = document.querySelector('video');
                        if (v) {
                            v.muted = true;
                            if (v.src) send(v.src, 'video');
                            if (v.currentSrc) send(v.currentSrc, 'video');
                            var p = v.play(); if (p && p.catch) p.catch(function() {});
                        }
                    } catch (e) {}
                    try {
                        console.log('MYTV text=' + (document.body ? document.body.innerText.replace(/\s+/g, ' ').slice(0, 600) : ''));
                        console.log('MYTV controls=' + Array.from(document.querySelectorAll('button,a,[role="button"]')).map(function(e) {
                            return e.tagName + ':' + ((e.innerText || e.getAttribute('aria-label') || e.className || '') + '').replace(/\s+/g, ' ').slice(0, 40);
                        }).slice(0, 25).join(' | '));
                    } catch (e) {}
                }
                autoClick();
                setTimeout(autoClick, 1500);
                setTimeout(autoClick, 4000);
                setTimeout(autoClick, 8000);
            })();
        """.trimIndent()
        view.evaluateJavascript(js, null)
    }

    inner class SnifferJSInterface {
        @JavascriptInterface
        fun onFound(url: String, source: String) {
            scope.launch { report(url, source) }
        }
    }

    companion object {
        private const val TAG = "MyTVSniff"
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
