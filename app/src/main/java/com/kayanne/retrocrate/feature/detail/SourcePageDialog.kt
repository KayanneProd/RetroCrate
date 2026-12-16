package com.kayanne.retrocrate.feature.detail

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Message
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.kayanne.retrocrate.core.designsystem.Spacing
import org.json.JSONTokener
import java.io.ByteArrayInputStream

private const val TAG = "SourcePage"

// A source's game page shown in-app because the site now puts a human check (Cloudflare) in front
// of it — Vimm's Lair does. The player clears the check on their own device (usually it passes by
// itself; sometimes it's one tap), and the moment the real page with its download form appears we
// read the form and hand the file link, with this browser's session, to the normal downloader.
// The app never tries to get past the check itself.
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SourcePageDialog(
    pageUrl: String,
    sourceName: String,
    onDownload: (url: String, headers: Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val currentOnDownload by rememberUpdatedState(onDownload)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val siteHost = Uri.parse(pageUrl).host.orEmpty().removePrefix("www.")
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = Spacing.m, end = Spacing.s, top = Spacing.s, bottom = Spacing.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "$sourceName security check",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "If a box appears, tap it. Your download starts by itself.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Cancel",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.setSupportMultipleWindows(true)
                            settings.javaScriptCanOpenWindowsAutomatically = false
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                                runCatching { WebViewCompat.addDocumentStartJavaScript(this, NEUTER_FINGERPRINT_JS, setOf("*")) }
                            }
                            var handedOver = false
                            fun handOver(url: String, referer: String?) {
                                if (handedOver) return
                                handedOver = true
                                val headers = buildMap {
                                    put("User-Agent", settings.userAgentString)
                                    referer?.let { put("Referer", it) }
                                    cookiesFor(url, pageUrl)?.let { put("Cookie", it) }
                                }
                                Log.i(TAG, "handing over download $url")
                                currentOnDownload(url, headers)
                            }
                            // If the player taps the page's own Download button, take that too.
                            setDownloadListener { url, _, _, _, _ -> handOver(url, this.url) }
                            webChromeClient = object : WebChromeClient() {
                                override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean = false
                            }
                            webViewClient = object : WebViewClient() {
                                // No ads or trackers: only the site, its download servers and the
                                // human check (with the libraries it needs) may load.
                                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                    val uri = request?.url ?: return null
                                    if (isAllowedOnSourcePage(uri, siteHost)) return null
                                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                }

                                // Stay on the site: links and scripts can't navigate anywhere else.
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val uri = request?.url ?: return true
                                    if (!request.isForMainFrame) return false
                                    val allowed = hostMatches(uri, siteHost) || hostMatches(uri, "challenges.cloudflare.com")
                                    if (!allowed) Log.i(TAG, "blocked navigation -> $uri")
                                    return !allowed
                                }

                                // Every time a page finishes (the check page, then the real game page
                                // it submits to), look for the download form.
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    view?.evaluateJavascript(FIND_DOWNLOAD_JS) { raw ->
                                        val link = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull().orEmpty()
                                        if (link.startsWith("http")) handOver(link, url)
                                    }
                                }

                                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                    (view?.parent as? ViewGroup)?.removeView(view)
                                    view?.destroy()
                                    currentOnDismiss()
                                    return true
                                }
                            }
                            loadUrl(pageUrl)
                        }
                    },
                    onRelease = { runCatching { it.destroy() } },
                )
            }
        }
    }
}

// Finds the page's download form (the one carrying the mediaId field) and returns it as a GET link,
// with every form field, or "" when the page isn't showing it yet (still on the check).
private const val FIND_DOWNLOAD_JS =
    "(function(){try{var i=document.querySelector('input[name=mediaId]');if(!i)return '';" +
        "var f=i.form||i.closest('form');if(!f||!f.action)return '';" +
        "var q=new URLSearchParams(new FormData(f)).toString();" +
        "return f.action+(f.action.indexOf('?')<0?'?':'&')+q;}catch(e){return '';}})()"

private fun cookiesFor(vararg urls: String): String? {
    val manager = CookieManager.getInstance()
    val parts = urls.mapNotNull { manager.getCookie(it) }
        .flatMap { it.split(';') }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.substringBefore('=') }
    return parts.takeIf { it.isNotEmpty() }?.joinToString("; ")
}

private fun hostMatches(uri: Uri, domain: String): Boolean {
    val host = uri.host?.lowercase() ?: return false
    return host == domain || host.endsWith(".$domain")
}

private val CHECK_HOSTS = listOf(
    "cloudflare.com", "cloudflareinsights.com",
    "gstatic.com", "googleapis.com", "jsdelivr.net", "jquery.com",
)

internal fun isAllowedOnSourcePage(uri: Uri, siteHost: String): Boolean {
    if (uri.host == null) return true // data:, blob:
    return hostMatches(uri, siteHost) || CHECK_HOSTS.any { hostMatches(uri, it) }
}
