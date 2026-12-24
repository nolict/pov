package com.pov.browser

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

/** What Readability found on a page. Everything in it comes from the site and is not trusted. */
data class ReaderArticle(
    val url: String,
    val title: String,
    val byline: String,
    val language: String,
    val rightToLeft: Boolean,
    val html: String,
    val textLength: Int,
)

enum class ReaderColors(val background: String, val text: String, val muted: String, val link: String) {
    AUTO("", "", "", ""),
    LIGHT("#FFFFFF", "#1F2428", "#5F6B73", "#00796B"),
    SEPIA("#F5ECD9", "#43382A", "#75664F", "#8A4B14"),
    DARK("#1E272C", "#DCE7EA", "#9AAAB2", "#4DB6AC"),
}

/** How articles look, for all profiles. */
class ReaderSettings(context: Context) {
    private val prefs = context.getSharedPreferences("pov_settings", Context.MODE_PRIVATE)

    var zoom by mutableIntStateOf(prefs.getInt(KEY_ZOOM, 100).coerceIn(ZOOM_RANGE))
        private set
    var colors by mutableStateOf(
        ReaderColors.entries.firstOrNull { it.name == prefs.getString(KEY_COLORS, null) } ?: ReaderColors.AUTO,
    )
        private set

    fun changeZoom(steps: Int) {
        zoom = (zoom + steps * ZOOM_STEP).coerceIn(ZOOM_RANGE)
        prefs.edit().putInt(KEY_ZOOM, zoom).apply()
    }

    fun pick(value: ReaderColors) {
        colors = value
        prefs.edit().putString(KEY_COLORS, value.name).apply()
    }

    companion object {
        val ZOOM_RANGE = 70..200
        private const val ZOOM_STEP = 10
        private const val KEY_ZOOM = "reader_zoom"
        private const val KEY_COLORS = "reader_colors"
    }
}

/** Runs [readability] on a copy of the page, so the page itself stays as it is. */
internal fun readerExtractJs(readability: String, readerable: String): String = """
(function () {
  var module;
  $readability
  $readerable
  try {
    if (!isProbablyReaderable(document)) return null;
    var copy = document.cloneNode(true);
    // Folded sections, as on mobile Wikipedia, belong to the article.
    copy.querySelectorAll('[hidden="until-found"]').forEach(function (e) { e.removeAttribute("hidden"); });
    var found = new Readability(copy).parse();
    if (!found || !found.content) return null;
    return JSON.stringify({
      title: found.title || document.title, byline: found.byline || "", lang: found.lang || "",
      dir: found.dir || "", html: found.content, length: found.length || 0
    });
  } catch (e) {
    return null;
  }
})()
"""

internal fun parseReaderArticle(url: String, result: String?): ReaderArticle? {
    val raw = decodeJavascriptResult(result) ?: return null
    return runCatching {
        val obj = JSONObject(raw)
        ReaderArticle(
            url = url,
            title = obj.optString("title"),
            byline = obj.optString("byline").trim(),
            language = obj.optString("lang"),
            rightToLeft = obj.optString("dir") == "rtl",
            html = obj.getString("html"),
            textLength = obj.optInt("length"),
        )
    }.getOrNull()
}

internal fun readingMinutes(article: ReaderArticle): Int {
    val language = article.language.lowercase().substringBefore('-')
    val perMinute = if (language in setOf("zh", "ja", "ko")) 500 else 1_100
    return (article.textLength / perMinute).coerceAtLeast(1)
}

private fun escapeHtml(text: String): String =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/** The article as a page of its own. The policy comes first, so nothing of the site can run, load frames or send forms. */
internal fun readerHtml(article: ReaderArticle, colors: ReaderColors, info: String): String = """
<!doctype html><html lang="${escapeHtml(article.language)}" dir="${if (article.rightToLeft) "rtl" else "ltr"}"><head>
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src https: http: data:; media-src https: http:; style-src 'unsafe-inline'; form-action 'none'; base-uri 'none'">
<meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><meta name="referrer" content="no-referrer">
<style>
html{background:${colors.background};color:${colors.text}}
body{margin:0 auto;max-width:42rem;padding:12px 20px 48px;font:1.125rem/1.65 sans-serif;overflow-wrap:break-word}
h1{font-size:1.65rem;line-height:1.25;margin:.4em 0}h2,h3,h4{line-height:1.3;margin:1.6em 0 .5em}
.pov-info{color:${colors.muted};font-size:.85rem;margin:0 0 1.8em}
a{color:${colors.link}}p{margin:0 0 1.1em}
img,video,svg{max-width:100%;height:auto;border-radius:8px}
figure{margin:1.4em 0}figcaption{color:${colors.muted};font-size:.85rem;line-height:1.4}
blockquote{margin:1.2em 0;padding-inline-start:1em;border-inline-start:3px solid ${colors.link}}
pre{overflow-x:auto;font-size:.85rem;line-height:1.45}
table{display:block;overflow-x:auto;border-collapse:collapse;font-size:.9rem}td,th{border:1px solid ${colors.muted};padding:6px 8px}
iframe,object,embed,form,input,button{display:none}
</style></head><body><h1 dir="auto">${escapeHtml(article.title)}</h1><p class="pov-info" dir="auto">${escapeHtml(info)}</p>
${article.html}
</body></html>
""".trim()
