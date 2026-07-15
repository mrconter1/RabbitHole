package com.rabbithole.app.feature.article

import android.annotation.SuppressLint
import android.graphics.Color
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray

/** Imperative handle to the article [WebView] for scrolling and in-page find. */
class ArticleWebViewController {
    internal var webView: WebView? = null

    fun scrollToAnchor(anchor: String) {
        val safe = anchor.replace("'", "\\'")
        webView?.evaluateJavascript(
            "(function(){var e=document.getElementById('$safe');if(e){e.scrollIntoView({behavior:'smooth'});}})();",
            null,
        )
    }

    fun find(query: String) {
        if (query.isBlank()) webView?.clearMatches() else webView?.findAllAsync(query)
    }

    fun findNext(forward: Boolean) = webView?.findNext(forward)

    fun clearFind() = webView?.clearMatches()
}

@Composable
fun rememberArticleWebViewController(): ArticleWebViewController =
    remember { ArticleWebViewController() }

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ArticleWebView(
    html: String,
    baseUrl: String,
    dark: Boolean,
    textScalePercent: Int,
    controller: ArticleWebViewController,
    onLinkClick: (title: String) -> Unit,
    onImageClick: (src: String) -> Unit,
    onSections: (List<Section>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val styled = remember(html, dark, textScalePercent) {
        buildStyledHtml(html, dark, textScalePercent)
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(Color.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadWithOverviewMode = true
                settings.textZoom = textScalePercent
                settings.loadsImagesAutomatically = true
                settings.blockNetworkImage = false
                // Wikimedia serves images to browser UAs; keep the default browser UA
                // and append a descriptive token so requests are never treated as a bot library.
                settings.userAgentString = settings.userAgentString + " Rabbithole/0.1"
                isVerticalScrollBarEnabled = true

                addJavascriptInterface(object {
                    @JavascriptInterface
                    fun onSections(json: String) {
                        val list = parseSections(json)
                        post { onSections(list) }
                    }

                    @JavascriptInterface
                    fun onImageClick(src: String) {
                        val full = normalizeUrl(src)
                        post { onImageClick(full) }
                    }
                }, "RabbitBridge")

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ): Boolean {
                        val title = extractWikiTitle(request.url)
                        return if (title != null) {
                            post { onLinkClick(title) }
                            true
                        } else {
                            // Block navigation away from the article shell.
                            true
                        }
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        view.evaluateJavascript(INJECT_JS, null)
                    }
                }
                controller.webView = this
            }
        },
        update = { view ->
            view.settings.textZoom = textScalePercent
            controller.webView = view
            view.loadDataWithBaseURL(baseUrl, styled, "text/html", "utf-8", null)
        },
    )
}

private fun parseSections(json: String): List<Section> = buildList {
    runCatching {
        val arr = JSONArray(json)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val title = o.optString("title")
            if (title.isNotBlank()) {
                add(Section(o.optString("anchor"), title, o.optInt("level", 2)))
            }
        }
    }
}

private fun normalizeUrl(src: String): String = when {
    src.startsWith("//") -> "https:$src"
    else -> src
}

/** Returns the article title if [uri] points at a Wikipedia article, else null. */
private fun extractWikiTitle(uri: Uri): String? {
    val path = uri.path ?: return null
    val marker = "/wiki/"
    val idx = path.indexOf(marker)
    if (idx < 0) return null
    val raw = path.substring(idx + marker.length)
    if (raw.isBlank()) return null
    val decoded = Uri.decode(raw).replace('_', ' ')
    // Skip non-article namespaces (File:, Help:, Category:, Special:, etc.)
    if (decoded.contains(':')) return null
    return decoded
}

private const val INJECT_JS = """
(function(){
  try {
    var hs = document.querySelectorAll('h2, h3');
    var out = [];
    for (var i=0;i<hs.length;i++){
      var h = hs[i];
      var id = h.id || (h.parentElement ? h.parentElement.id : '') || '';
      var t = (h.textContent||'').trim();
      if (t) out.push({anchor:id, title:t, level: h.tagName === 'H2' ? 2 : 3});
    }
    if (window.RabbitBridge) RabbitBridge.onSections(JSON.stringify(out));
    var imgs = document.querySelectorAll('img');
    for (var j=0;j<imgs.length;j++){
      (function(img){
        img.addEventListener('click', function(e){
          e.preventDefault();
          var s = img.currentSrc || img.src;
          if (window.RabbitBridge) RabbitBridge.onImageClick(s);
        });
      })(imgs[j]);
    }
  } catch(e) {}
})();
"""

private fun buildStyledHtml(raw: String, dark: Boolean, @Suppress("UNUSED_PARAMETER") textScalePercent: Int): String {
    val bg = if (dark) "#0E0F13" else "#FFFFFF"
    val fg = if (dark) "#E6E8F0" else "#15171E"
    val muted = if (dark) "#A9AEC2" else "#565B6E"
    val link = if (dark) "#8B98FF" else "#3B52E0"
    val border = if (dark) "#232634" else "#E1E4EE"
    val style = """
        <style>
        html,body{background:$bg;color:$fg;margin:0;padding:12px 6px 96px 6px;
          font-family:-apple-system,Roboto,'Segoe UI',sans-serif;line-height:1.6;font-size:17px;
          -webkit-text-size-adjust:none;word-wrap:break-word;overflow-wrap:break-word;}
        a{color:$link;text-decoration:none;}
        h1,h2,h3{line-height:1.3;font-weight:600;}
        h2{border-bottom:1px solid $border;padding-bottom:4px;margin-top:28px;}
        img{max-width:100%;height:auto;border-radius:6px;background:#000;}
        figure{margin:12px 0;}
        figcaption{color:$muted;font-size:14px;}
        table{max-width:100%;display:block;overflow-x:auto;border-collapse:collapse;font-size:14px;}
        td,th{border:1px solid $border;padding:4px 8px;}
        sup,.mw-editsection,.noprint,.navbox,.metadata,.mbox-image,style{display:none !important;}
        .infobox{max-width:100%;font-size:14px;}
        blockquote{border-left:3px solid $border;margin:12px 0;padding-left:12px;color:$muted;}
        </style>
    """.trimIndent()

    // Make protocol-relative Wikimedia asset URLs absolute https so images always resolve.
    val absolute = raw
        .replace("\"//upload.wikimedia.org", "\"https://upload.wikimedia.org")
        .replace(" //upload.wikimedia.org", " https://upload.wikimedia.org")
        .replace("\"//maps.wikimedia.org", "\"https://maps.wikimedia.org")

    return if (absolute.contains("</head>", ignoreCase = true)) {
        absolute.replaceFirst(Regex("</head>", RegexOption.IGNORE_CASE), "$style</head>")
    } else {
        "<html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">$style</head><body>$absolute</body></html>"
    }
}
