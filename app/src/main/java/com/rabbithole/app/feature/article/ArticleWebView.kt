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

    /** Reading position (0..1) to restore once the page finishes loading. */
    var restoreProgress: Float = 0f

    fun scrollToAnchor(anchor: String) {
        val safe = anchor.replace("'", "\\'")
        webView?.evaluateJavascript(
            "(function(){var e=document.getElementById('$safe');if(e){e.scrollIntoView({behavior:'smooth'});}})();",
            null,
        )
    }

    /** Jump to a fraction (0..1) of the article's scrollable height (scrubbing). */
    fun scrollToProgress(progress: Float) {
        val p = progress.coerceIn(0f, 1f)
        webView?.evaluateJavascript(
            "(function(){var d=document.documentElement;" +
                "window.scrollTo(0,(Math.max(d.scrollHeight,document.body.scrollHeight)-window.innerHeight)*$p);})();",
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
    onScroll: (progress: Float, thumbFraction: Float) -> Unit,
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
                // Replaced by our own floating scrollbar (see onScroll below).
                isVerticalScrollBarEnabled = false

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

                    @JavascriptInterface
                    fun onScroll(progress: String, thumb: String) {
                        val p = progress.toFloatOrNull() ?: return
                        val t = thumb.toFloatOrNull() ?: return
                        post { onScroll(p, t) }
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
                        // Restore the saved reading position (fraction of scroll height).
                        val p = controller.restoreProgress
                        if (p > 0.005f) {
                            view.evaluateJavascript(
                                "setTimeout(function(){var d=document.documentElement;" +
                                    "window.scrollTo(0,(Math.max(d.scrollHeight,document.body.scrollHeight)-window.innerHeight)*$p);},80);",
                                null,
                            )
                        }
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
    // Collapse long infoboxes: keep the first rows, toggle the rest.
    var KEEP = 7;
    var boxes = document.querySelectorAll('table.infobox, table.sidebar');
    for (var b = 0; b < boxes.length; b++) {
      (function(box){
        var rows = box.querySelectorAll('tr');
        if (rows.length <= KEEP + 3) return;
        var hidden = [];
        for (var r = KEEP; r < rows.length; r++) {
          rows[r].style.display = 'none';
          hidden.push(rows[r]);
        }
        var btn = document.createElement('div');
        btn.className = 'rh-infobox-toggle';
        var moreLabel = 'Show ' + hidden.length + ' more rows';
        btn.textContent = moreLabel;
        var expanded = false;
        btn.addEventListener('click', function(e){
          e.preventDefault();
          expanded = !expanded;
          for (var h = 0; h < hidden.length; h++) {
            hidden[h].style.display = expanded ? '' : 'none';
          }
          btn.textContent = expanded ? 'Show less' : moreLabel;
        });
        box.parentNode.insertBefore(btn, box.nextSibling);
      })(boxes[b]);
    }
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
    // Report scroll position for the floating scrollbar.
    function rhReportScroll(){
      var doc = document.documentElement;
      var scrollTop = window.scrollY || doc.scrollTop || 0;
      var scrollHeight = Math.max(doc.scrollHeight, document.body.scrollHeight);
      var clientHeight = window.innerHeight || doc.clientHeight;
      var maxScroll = Math.max(scrollHeight - clientHeight, 1);
      var progress = Math.min(Math.max(scrollTop / maxScroll, 0), 1);
      var thumb = Math.min(Math.max(clientHeight / scrollHeight, 0.03), 1);
      if (window.RabbitBridge) RabbitBridge.onScroll(progress.toFixed(4), thumb.toFixed(4));
    }
    window.addEventListener('scroll', rhReportScroll, {passive:true});
    rhReportScroll();
  } catch(e) {}
})();
"""

private fun buildStyledHtml(raw: String, dark: Boolean, @Suppress("UNUSED_PARAMETER") textScalePercent: Int): String {
    val bg = if (dark) "#100F14" else "#FAF6F0"
    val fg = if (dark) "#ECE7E1" else "#1E1A14"
    val muted = if (dark) "#A69F94" else "#6A6258"
    val link = if (dark) "#FFB35C" else "#A35B00"
    val border = if (dark) "#2E2A38" else "#E0D8CB"
    val surface = if (dark) "#17161D" else "#FFFFFF"
    val style = """
        <style>
        html,body{background:$bg;color:$fg;margin:0;padding:12px 6px 96px 6px;
          font-family:-apple-system,Roboto,'Segoe UI',sans-serif;line-height:1.6;font-size:17px;
          -webkit-text-size-adjust:none;word-wrap:break-word;overflow-wrap:break-word;}
        /* The article HTML pulls in Wikipedia's own real stylesheet (mediawiki skin CSS,
           loaded over the network via a relative <link> that resolves against baseUrl).
           Its class-scoped rules (e.g. heading colors for the light skin) outrank our
           plain element selectors above on specificity alone, regardless of DOM order -
           so headings/text rendered near-black on our dark background. Force it with
           !important on every element so our theme always wins. */
        body,body *{color:$fg !important;}
        a,a *{color:$link !important;text-decoration:none;}
        h1,h2,h3{line-height:1.3;font-weight:600;font-family:Georgia,'Noto Serif',serif;}
        h2{border-bottom:1px solid $border;padding-bottom:4px;margin-top:28px;}
        img{max-width:100%;height:auto;border-radius:6px;background:#000;}
        /* SVG-derived images (icons, diagrams, math) are dark line art drawn for a
           light page; on black they disappear. Give them warm paper instead. */
        img[src*=".svg"],.mwe-math-element img,img.mwe-math-fallback-image-inline{
          background:#ECE7E1 !important;padding:3px;border-radius:4px;}
        figure{margin:12px 0;}
        figcaption{color:$muted;font-size:14px;}
        table{max-width:100%;display:block;overflow-x:auto;border-collapse:collapse;font-size:14px;}
        td,th{border:1px solid $border;padding:4px 8px;}
        sup,.mw-editsection,.noprint,.navbox,.metadata,.mbox-image,style{display:none !important;}
        .infobox{max-width:100%;font-size:14px;}
        /* Wikipedia ships light inline backgrounds on infoboxes/tables; force theme colors.
           !important is required to beat inline style attributes. */
        table,table th,table td,table tr,table caption,
        .infobox,.infobox *,.sidebar,.sidebar *,.wikitable,.wikitable *,
        .toccolours,.toccolours *,.thumbinner,.hatnote,.ambox,.ambox *{
          background:$surface !important;color:$fg !important;border-color:$border !important;}
        table a,.infobox a,.sidebar a,.wikitable a{color:$link !important;}
        .infobox img,table img{background:#000 !important;}
        .rh-infobox-toggle{color:$link !important;background:$surface !important;
          text-align:center;padding:10px 8px;font-size:14px;font-weight:600;
          border:1px solid $border;border-top:none;border-radius:0 0 10px 10px;
          margin-bottom:16px;cursor:pointer;-webkit-user-select:none;user-select:none;}
        /* Image/figure containers and caption boxes also ship light backgrounds. */
        figure,figcaption,.thumb,.thumbinner,.thumbcaption,.gallery,.gallerybox,
        .gallerytext,.tmulti,.multiimageinner,.trow,.tsingle,.theader,.thumbimage,
        .side-box,.side-box-text,.quotebox,.templatequote{
          background:$surface !important;color:$fg !important;border-color:$border !important;}
        figcaption,.thumbcaption,.gallerytext{color:$muted !important;}
        /* Re-assert image backgrounds AFTER the container overrides above. */
        img{background:#000 !important;}
        img[src*=".svg"],.mwe-math-element img,img.mwe-math-fallback-image-inline{
          background:#ECE7E1 !important;}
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
