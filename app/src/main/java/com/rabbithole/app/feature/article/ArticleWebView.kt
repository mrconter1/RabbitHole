package com.rabbithole.app.feature.article

import android.annotation.SuppressLint
import android.graphics.Color
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.rabbithole.app.RabbitholeApp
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

    /**
     * Supplies the reading position (0..1) to restore once the page finishes loading.
     * A provider rather than a value so the restore always sees the freshest position,
     * regardless of composition/effect ordering around WebView (re)creation.
     */
    var restoreProgress: () -> Float = { 0f }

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

    /**
     * The article text as shown, for Morse playback: paragraphs, list items, headings and
     * quotes that are visible (no hidden rows, footnote marks, tables or captions). It
     * starts after the introduction, or at the first block on screen when the reader has
     * scrolled further, and ends before References / See also and the like.
     *
     * The text is the page's words joined by single spaces; the page keeps where each
     * word is, so [highlightPlaybackWord] can mark word i of this text.
     */
    fun extractPlaybackText(onText: (String) -> Unit) {
        val wv = webView ?: return onText("")
        wv.evaluateJavascript(PLAYBACK_TEXT_JS) { result ->
            val text = runCatching { JSONArray("[$result]").getString(0) }.getOrDefault("")
            onText(text)
        }
    }

    /** Marks word [index] of the last extracted text and scrolls it into view; -1 clears. */
    fun highlightPlaybackWord(index: Int) {
        webView?.evaluateJavascript("window.rhMorseMark && window.rhMorseMark($index);", null)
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
    /** Once per load: the article's reading blocks as JSON (see INJECT_JS). */
    onStructure: (json: String) -> Unit = {},
    /** After each scroll settles: first and last block index on screen (-1 if none). */
    onViewport: (first: Int, last: Int) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val styled = remember(html, dark, textScalePercent) {
        buildStyledHtml(html, dark, textScalePercent)
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            val imageCache = (context.applicationContext as RabbitholeApp).container.imageCache
            WebView(context).apply {
                setBackgroundColor(Color.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true // honour the viewport meta (device width)
                isHorizontalScrollBarEnabled = false
                // No stretch effect when pulling past the top or bottom of the article.
                overScrollMode = android.view.View.OVER_SCROLL_NEVER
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
                    fun onStructure(json: String) {
                        post { onStructure(json) }
                    }

                    @JavascriptInterface
                    fun onViewport(first: String, last: String) {
                        val f = first.toIntOrNull() ?: return
                        val l = last.toIntOrNull() ?: return
                        post { onViewport(f, l) }
                    }

                    @JavascriptInterface
                    fun onScroll(progress: String, thumb: String) {
                        val p = progress.toFloatOrNull() ?: return
                        val t = thumb.toFloatOrNull() ?: return
                        post { onScroll(p, t) }
                    }
                }, "RabbitBridge")

                webViewClient = object : WebViewClient() {
                    // Article images go through our 30-day disk cache so they still show
                    // offline for a while. Runs on a WebView worker thread, so blocking is fine.
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest,
                    ): WebResourceResponse? {
                        val url = request.url
                        if (request.method != "GET" || url.scheme != "https") return null
                        if (url.host != "upload.wikimedia.org") return null
                        val hit = imageCache.get(url.toString()) ?: return null
                        return WebResourceResponse(hit.mime, null, hit.bytes.inputStream())
                    }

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
                        // Images load after onPageFinished and grow the page, which
                        // would leave a single early restore at the wrong spot; re-apply
                        // a few times, but stop the moment the user touches the page.
                        val p = controller.restoreProgress()
                        if (p > 0.005f) {
                            view.evaluateJavascript(
                                "(function(){var p=$p,done=false;" +
                                    "window.addEventListener('touchstart',function(){done=true;}," +
                                    "{passive:true,once:true});" +
                                    "function go(){if(done)return;var d=document.documentElement;" +
                                    "window.scrollTo(0,(Math.max(d.scrollHeight,document.body.scrollHeight)" +
                                    "-window.innerHeight)*p);}" +
                                    "setTimeout(go,80);setTimeout(go,350);setTimeout(go,900);})();",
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

private const val PLAYBACK_TEXT_JS = """
(function(){
  try {
    var sel = 'p, li, h2, h3, blockquote, figure, table';
    var cand = document.querySelectorAll(sel);
    var blocks = [];
    for (var i = 0; i < cand.length; i++) {
      var el = cand[i];
      if (el.parentElement && el.parentElement.closest && el.parentElement.closest(sel)) continue;
      if (!el.offsetHeight) continue;
      if (el.closest && el.closest('.infobox, .sidebar, .navbox, .hatnote, .reflist, .references, .gallery')) continue;
      blocks.push(el);
    }
    var STOP = /^(references|see also|notes|external links|further reading|bibliography|sources|citations|footnotes|referenser|se även|noter|källor|externa länkar|vidare läsning|litteratur)$/i;
    var introEnd = blocks.length, firstOnScreen = 0;
    for (var j = 0; j < blocks.length; j++) {
      if (blocks[j].tagName === 'H2') { introEnd = j; break; }
    }
    if (introEnd === blocks.length) introEnd = 0; // no sections: play it all
    for (var k = 0; k < blocks.length; k++) {
      if (blocks[k].getBoundingClientRect().bottom > 0) { firstOnScreen = k; break; }
    }
    // Words come from the visible text nodes, so each one keeps its place on the page.
    // A word may run across nodes (<b>foo</b>bar); a block boundary always ends one.
    var words = [], texts = [], cur = null, curText = '';
    function endWord(){ if (cur) { words.push(cur); texts.push(curText); cur = null; curText = ''; } }
    var shown = new Map();
    function visible(node){
      var e = node.parentElement;
      if (!e) return false;
      if (!shown.has(e)) shown.set(e, e.getClientRects().length > 0);
      return shown.get(e);
    }
    for (var m = Math.max(introEnd, firstOnScreen); m < blocks.length; m++) {
      var b = blocks[m], tag = b.tagName;
      if (tag === 'FIGURE' || tag === 'TABLE') continue;
      if (tag === 'H2' && STOP.test((b.innerText || '').replace(/\s+/g, ' ').trim())) break;
      var walker = document.createTreeWalker(b, NodeFilter.SHOW_TEXT);
      var node;
      while ((node = walker.nextNode())) {
        if (!visible(node)) continue;
        var t = node.nodeValue, p = 0;
        while (p < t.length) {
          if (/\s/.test(t[p])) { endWord(); p++; continue; }
          var q = p;
          while (q < t.length && !/\s/.test(t[q])) q++;
          if (!cur) cur = [];
          cur.push([node, p, q]);
          curText += t.substring(p, q);
          p = q;
        }
      }
      endWord();
    }
    window.rhMorseWords = words;
    if (!window.rhMorseMark) {
      var style = document.createElement('style');
      style.textContent = '::highlight(rhmorse){background-color:#FFB35C;color:#100F14;}';
      document.head.appendChild(style);
      window.rhMorseMark = function(i){
        if (!window.CSS || !CSS.highlights) return;
        var w = (window.rhMorseWords || [])[i];
        if (!w) { CSS.highlights.delete('rhmorse'); return; }
        var r = document.createRange();
        r.setStart(w[0][0], w[0][1]);
        r.setEnd(w[w.length - 1][0], w[w.length - 1][2]);
        CSS.highlights.set('rhmorse', new Highlight(r));
        var box = r.getBoundingClientRect(), h = window.innerHeight;
        if (box.top < h * 0.12 || box.bottom > h * 0.7) {
          window.scrollBy({top: box.top - h * 0.3, behavior: 'smooth'});
        }
      };
    }
    return texts.join(' ');
  } catch (e) { return ''; }
})()
"""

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
    // Images outside figures/thumbs (lead images in infoboxes, bare images in
    // paragraphs) get no layout from our CSS. Size-gate them by intended width:
    // real photos fill the column, medium images center at natural size, and
    // small inline icons (flags, math) are left in the text flow.
    for (var m=0;m<imgs.length;m++){
      var im = imgs[m];
      if (im.closest && im.closest('figure,.thumb,.gallerybox,.mwe-math-element')) continue;
      var w = parseInt(im.getAttribute('width')||'0',10) || im.naturalWidth || 0;
      if (w >= 200){
        im.style.display='block';
        im.style.marginLeft='auto';
        im.style.marginRight='auto';
        im.style.width='100%';
        im.style.height='auto';
      } else if (w >= 140){
        im.style.display='block';
        im.style.marginLeft='auto';
        im.style.marginRight='auto';
      }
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

    // Reading blocks: paragraphs, list items, headings, quotes, figures and tables
    // that are actually shown, in page order, with word count and section index.
    // Reported once; afterwards only block indexes travel, keeping events small.
    var sel = 'p, li, h2, h3, blockquote, figure, table';
    var cand = document.querySelectorAll(sel);
    var blocks = [], meta = [], sections = ['(intro)'], sec = 0;
    for (var q = 0; q < cand.length; q++) {
      var el = cand[q];
      if (el.parentElement && el.parentElement.closest && el.parentElement.closest(sel)) continue; // nested
      if (!el.offsetHeight) continue; // hidden (navboxes, collapsed rows)
      var tag = el.tagName.toLowerCase();
      if (tag === 'h2') { sections.push((el.textContent || '').trim()); sec = sections.length - 1; }
      var words = ((el.textContent || '').trim().match(/\S+/g) || []).length;
      blocks.push(el);
      meta.push([tag, words, sec]);
    }
    if (window.RabbitBridge) RabbitBridge.onStructure(JSON.stringify({sections: sections, blocks: meta}));

    var lastVp = '';
    function rhReportViewport(){
      var h = window.innerHeight, first = -1, last = -1;
      for (var k = 0; k < blocks.length; k++) {
        var r = blocks[k].getBoundingClientRect();
        if (r.bottom > 0 && r.top < h) { if (first < 0) first = k; last = k; }
        else if (first >= 0) break; // blocks are in page order: past the screen
      }
      var key = first + ':' + last;
      if (key === lastVp) return;
      lastVp = key;
      if (window.RabbitBridge) RabbitBridge.onViewport(String(first), String(last));
    }
    var vpTimer = null;
    window.addEventListener('scroll', function(){
      clearTimeout(vpTimer); vpTimer = setTimeout(rhReportViewport, 400); // after the scroll settles
    }, {passive:true});
    setTimeout(rhReportViewport, 1200); // after the position restore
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
        html{background:$bg;margin:0;padding:0;}
        body{background:$bg;color:$fg;margin:0;padding:12px 6px 96px 6px;
          font-family:-apple-system,Roboto,'Segoe UI',sans-serif;line-height:1.6;font-size:17px;
          -webkit-text-size-adjust:none;word-wrap:break-word;overflow-wrap:break-word;}
        /* The page must never be wider than the phone: anything too wide (galleries,
           timelines, fixed-width divs, long formulas) used to widen the whole document,
           leaving empty space to scroll sideways into. html's overflow goes to the
           viewport; body uses clip (not hidden) so it does not become its own scroller
           and window scrolling, which the reading position relies on, keeps working. */
        /* No width/padding on html: padding there made the page 12px wider than the
           phone (412 -> 424), and mobile WebView widens its layout to fit, leaving a
           sliver to pan sideways into. Padding lives on body only (border-box). */
        html{overflow-x:hidden;overscroll-behavior:none;}
        body{overflow-x:clip;box-sizing:border-box;width:100%;max-width:100%;}
        div,section,p,ul,ol,dl,figure,pre,video,iframe,svg,.gallery,.mwe-math-element{
          max-width:100% !important;box-sizing:border-box;}
        pre{white-space:pre-wrap;}
        .mwe-math-element,.gallery,.timeline-wrapper{overflow-x:auto;}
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
        img{max-width:100%;height:auto;border-radius:6px;background:#000;box-sizing:border-box;}
        /* SVG-derived images (icons, diagrams, math) are dark line art drawn for a
           light page; on black they disappear. Give them warm paper instead. */
        img[src*=".svg"],.mwe-math-element img,img.mwe-math-fallback-image-inline{
          background:#ECE7E1 !important;padding:3px;border-radius:4px;}
        /* Wikipedia floats thumbnails and infoboxes beside the text, which on a
           phone squeezes the text into a sliver next to the photo. Un-float every
           media container so images span the column and text continues below.
           !important beats both the skin's class rules and inline style="float:...". */
        figure,.thumb,.tright,.tleft,.floatright,.floatleft,
        .mw-halign-right,.mw-halign-left,.mw-halign-center,
        [style*="float:right"],[style*="float: right"],
        [style*="float:left"],[style*="float: left"]{
          float:none !important;clear:both !important;}
        figure,.thumb{
          display:block;width:auto !important;max-width:100% !important;
          margin:16px auto !important;text-align:center;}
        /* display:table (not the generic block-table rule below) so width:100% actually
           stretches the inner table box; as a block table it shrink-wraps its content
           and hugs the left edge. Fixed layout guarantees it never overflows the column. */
        .infobox,.sidebar{display:table !important;float:none !important;width:100% !important;
          margin:14px 0 !important;table-layout:fixed;}
        .infobox-image,.infobox-caption,.infobox-above,.sidebar-image,.sidebar-caption{
          text-align:center !important;}
        /* Photos fill the column width, centered. Scoped to figure/thumb images so
           inline images (math, flag icons) keep their natural size and text flow.
           Gallery tiles set their own small container widths, so 100% stays tile-sized. */
        figure img,.thumb img{
          display:block;width:100% !important;height:auto !important;margin:0 auto;}
        figcaption{color:$muted;font-size:14px;padding:6px 8px 0 8px;}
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

    // The viewport meta goes in both cases: Wikipedia's page HTML has its own <head>
    // without one, so the layout width was not pinned to the phone's width.
    val viewport = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
    return if (absolute.contains("</head>", ignoreCase = true)) {
        absolute.replaceFirst(Regex("</head>", RegexOption.IGNORE_CASE), "$viewport$style</head>")
    } else {
        "<html><head>$viewport$style</head><body>$absolute</body></html>"
    }
}
