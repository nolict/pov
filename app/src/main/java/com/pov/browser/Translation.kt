package com.pov.browser

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class TranslationLanguage(val code: String, val label: String)

val TRANSLATION_LANGUAGES: List<TranslationLanguage> = listOf(
    TranslationLanguage("id", "Indonesia"),
    TranslationLanguage("en", "Inggris"),
    TranslationLanguage("ms", "Melayu"),
    TranslationLanguage("jw", "Jawa"),
    TranslationLanguage("su", "Sunda"),
    TranslationLanguage("zh-CN", "Mandarin (Sederhana)"),
    TranslationLanguage("zh-TW", "Mandarin (Tradisional)"),
    TranslationLanguage("ja", "Jepang"),
    TranslationLanguage("ko", "Korea"),
    TranslationLanguage("ar", "Arab"),
    TranslationLanguage("he", "Ibrani"),
    TranslationLanguage("hi", "Hindi"),
    TranslationLanguage("bn", "Bengali"),
    TranslationLanguage("ur", "Urdu"),
    TranslationLanguage("fa", "Persia"),
    TranslationLanguage("tr", "Turki"),
    TranslationLanguage("th", "Thai"),
    TranslationLanguage("vi", "Vietnam"),
    TranslationLanguage("tl", "Filipino"),
    TranslationLanguage("fr", "Prancis"),
    TranslationLanguage("de", "Jerman"),
    TranslationLanguage("es", "Spanyol"),
    TranslationLanguage("pt", "Portugis"),
    TranslationLanguage("it", "Italia"),
    TranslationLanguage("nl", "Belanda"),
    TranslationLanguage("ru", "Rusia"),
    TranslationLanguage("uk", "Ukraina"),
    TranslationLanguage("pl", "Polandia"),
    TranslationLanguage("cs", "Ceko"),
    TranslationLanguage("sk", "Slovakia"),
    TranslationLanguage("hu", "Hongaria"),
    TranslationLanguage("ro", "Rumania"),
    TranslationLanguage("bg", "Bulgaria"),
    TranslationLanguage("el", "Yunani"),
    TranslationLanguage("hr", "Kroasia"),
    TranslationLanguage("sr", "Serbia"),
    TranslationLanguage("sl", "Slovenia"),
    TranslationLanguage("bs", "Bosnia"),
    TranslationLanguage("mk", "Makedonia"),
    TranslationLanguage("sq", "Albania"),
    TranslationLanguage("lt", "Lituania"),
    TranslationLanguage("lv", "Latvia"),
    TranslationLanguage("et", "Estonia"),
    TranslationLanguage("fi", "Finlandia"),
    TranslationLanguage("sv", "Swedia"),
    TranslationLanguage("no", "Norwegia"),
    TranslationLanguage("da", "Denmark"),
    TranslationLanguage("is", "Islandia"),
    TranslationLanguage("ga", "Irlandia"),
    TranslationLanguage("cy", "Welsh"),
    TranslationLanguage("ca", "Katalan"),
    TranslationLanguage("eu", "Basque"),
    TranslationLanguage("gl", "Galicia"),
    TranslationLanguage("af", "Afrikaans"),
    TranslationLanguage("sw", "Swahili"),
    TranslationLanguage("ha", "Hausa"),
    TranslationLanguage("yo", "Yoruba"),
    TranslationLanguage("ig", "Igbo"),
    TranslationLanguage("zu", "Zulu"),
    TranslationLanguage("am", "Amharik"),
    TranslationLanguage("so", "Somali"),
    TranslationLanguage("mg", "Malagasi"),
    TranslationLanguage("ta", "Tamil"),
    TranslationLanguage("te", "Telugu"),
    TranslationLanguage("kn", "Kannada"),
    TranslationLanguage("ml", "Malayalam"),
    TranslationLanguage("mr", "Marathi"),
    TranslationLanguage("gu", "Gujarati"),
    TranslationLanguage("pa", "Punjabi"),
    TranslationLanguage("ne", "Nepal"),
    TranslationLanguage("si", "Sinhala"),
    TranslationLanguage("km", "Khmer"),
    TranslationLanguage("lo", "Lao"),
    TranslationLanguage("my", "Myanmar"),
    TranslationLanguage("mn", "Mongolia"),
    TranslationLanguage("kk", "Kazakh"),
    TranslationLanguage("uz", "Uzbek"),
    TranslationLanguage("ky", "Kirgiz"),
    TranslationLanguage("tg", "Tajik"),
    TranslationLanguage("tk", "Turkmen"),
    TranslationLanguage("az", "Azerbaijan"),
    TranslationLanguage("ka", "Georgia"),
    TranslationLanguage("hy", "Armenia"),
    TranslationLanguage("be", "Belarusia"),
    TranslationLanguage("ps", "Pashto"),
    TranslationLanguage("sd", "Sindhi"),
    TranslationLanguage("xh", "Xhosa"),
    TranslationLanguage("sn", "Shona"),
    TranslationLanguage("st", "Sesotho"),
    TranslationLanguage("mi", "Maori"),
    TranslationLanguage("sm", "Samoa"),
    TranslationLanguage("la", "Latin"),
    TranslationLanguage("eo", "Esperanto"),
)

enum class TranslationPhase { IDLE, OFFERED, TRANSLATING, TRANSLATED, ERROR }

enum class TranslationFailure { FAILED, NO_TEXT }

data class TranslationUiState(
    val phase: TranslationPhase = TranslationPhase.IDLE,
    val sourceLanguage: String = "",
    val targetLanguage: String = "",
    val bannerDismissed: Boolean = false,
    val failure: TranslationFailure? = null,
)

internal data class TranslationSession(
    val id: String,
    val target: String,
    var batchCount: Int = -1,
    val inFlight: MutableSet<Int> = mutableSetOf(),
    val completed: MutableSet<Int> = mutableSetOf(),
    var sourceLanguage: String? = null,
    val cancelled: AtomicBoolean = AtomicBoolean(false),
)

internal data class DetectedPage(val lang: String?, val sample: String)

internal data class TranslatableItem(val id: Int, val text: String)

fun defaultTranslateTarget(): String {
    val locale = Locale.getDefault()
    val language = locale.language.lowercase()
    if (language == "zh") {
        return if (locale.country.uppercase() in setOf("TW", "HK", "MO")) "zh-TW" else "zh-CN"
    }
    val code = normalizeLanguageCode(locale.toLanguageTag().ifBlank { language })
    return if (code != null && isSupportedLanguage(code)) code else "id"
}

fun isSupportedLanguage(code: String): Boolean =
    TRANSLATION_LANGUAGES.any { it.code.equals(code, ignoreCase = true) }

fun normalizeLanguageCode(raw: String?): String? {
    val value = raw?.trim()?.replace('_', '-')?.lowercase().orEmpty()
    if (value.isEmpty() || value == "und" || value == "unknown" || value.startsWith("x-")) return null
    if (value.startsWith("zh-cn") || value.startsWith("zh-hans")) return "zh-CN"
    if (value.startsWith("zh-tw") || value.startsWith("zh-hant") || value.startsWith("zh-hk") || value.startsWith("zh-mo")) return "zh-TW"
    if (value == "zh") return "zh"
    val primary = value.substringBefore('-')
    return when (primary) {
        "in" -> "id"
        "iw" -> "he"
        "jv" -> "jw"
        "fil" -> "tl"
        else -> if (primary.length in 2..3) primary else null
    }
}

fun sameLanguage(first: String?, second: String?): Boolean {
    val a = primaryLanguage(first) ?: return false
    val b = primaryLanguage(second) ?: return false
    return a == b
}

private fun primaryLanguage(code: String?): String? {
    val normalized = normalizeLanguageCode(code) ?: return null
    return when (normalized) {
        "zh-CN", "zh-TW", "zh" -> "zh"
        else -> normalized.substringBefore('-')
    }
}

fun languageLabel(code: String): String {
    if (code.isBlank()) return ""
    val normalized = normalizeLanguageCode(code) ?: code
    TRANSLATION_LANGUAGES.firstOrNull { it.code.equals(normalized, ignoreCase = true) }?.let { return it.label }
    if (normalized == "zh") return "Tionghoa"
    return runCatching {
        Locale.forLanguageTag(normalized).getDisplayLanguage(Locale.forLanguageTag("id"))
    }.getOrNull()?.replaceFirstChar { it.uppercase() }?.takeIf {
        it.isNotBlank() && !it.equals(normalized, ignoreCase = true)
    } ?: code.uppercase()
}

fun detectLanguageFromSample(lang: String?, sample: String): String? {
    normalizeLanguageCode(lang)?.let { return it }
    val text = sample.trim()
    if (text.isEmpty()) return null
    when {
        text.any { it in '\u3040'..'\u30FF' } -> return "ja"
        text.any { it in '\uAC00'..'\uD7AF' } -> return "ko"
        text.any { it in '\u4E00'..'\u9FFF' } -> return "zh"
        text.any { it in '\u0600'..'\u06FF' } -> return "ar"
        text.any { it in '\u0590'..'\u05FF' } -> return "he"
        text.any { it in '\u0400'..'\u04FF' } -> return "ru"
        text.any { it in '\u0E00'..'\u0E7F' } -> return "th"
        text.any { it in '\u0900'..'\u097F' } -> return "hi"
        text.any { it in '\u0370'..'\u03FF' } -> return "el"
    }
    val words = Regex("[A-Za-z]+").findAll(text.lowercase()).map { it.value }.toList()
    if (words.isEmpty()) return null
    val stopwords = mapOf(
        "en" to setOf("the", "and", "is", "of", "to", "in", "that", "for", "with", "you", "this", "are", "was", "have"),
        "id" to setOf("yang", "dan", "di", "ke", "dari", "untuk", "dengan", "ini", "itu", "tidak", "ada", "akan", "pada", "dalam"),
        "es" to setOf("el", "la", "los", "las", "de", "que", "y", "en", "un", "una", "por", "para", "con"),
        "fr" to setOf("le", "la", "les", "de", "que", "et", "en", "un", "une", "pour", "avec", "dans", "est"),
        "de" to setOf("der", "die", "das", "und", "ist", "in", "zu", "den", "von", "mit", "für", "nicht"),
        "pt" to setOf("o", "a", "os", "as", "de", "que", "e", "em", "um", "uma", "para", "com", "não"),
        "it" to setOf("il", "la", "gli", "le", "di", "che", "e", "in", "un", "una", "per", "con", "non"),
        "nl" to setOf("de", "het", "een", "en", "van", "in", "is", "op", "voor", "met", "niet"),
    )
    val scores = stopwords.mapValues { (_, list) -> words.count { it in list } }
        .filterValues { it >= 2 }
    val best = scores.maxByOrNull { it.value } ?: return null
    val tied = scores.values.count { it == best.value } > 1
    return if (tied) null else best.key
}

internal object GoogleTranslateClient {
    private const val ENDPOINT = "https://clients5.google.com/translate_a/t?client=dict-chrome-ex&sl=auto&tl="
    private const val FALLBACK_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    data class Result(val translations: List<String>, val sourceLanguage: String?)

    fun translate(texts: List<String>, target: String, userAgent: String): Result {
        if (texts.isEmpty()) return Result(emptyList(), null)
        val connection = URL(ENDPOINT + URLEncoder.encode(target, "UTF-8")).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.useCaches = false
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", userAgent.ifBlank { FALLBACK_USER_AGENT })
            connection.setRequestProperty("Accept", "application/json,text/plain,*/*")
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            val body = texts.joinToString("&") { "q=" + URLEncoder.encode(it, "UTF-8") }
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP ${connection.responseCode}")
            }
            val raw = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONArray(raw)
            if (root.length() != texts.size) throw IOException("Unexpected translation count")
            val translations = ArrayList<String>(texts.size)
            var source: String? = null
            for (i in 0 until root.length()) {
                val pair = root.optJSONArray(i) ?: throw IOException("Unexpected translation item")
                translations += pair.optString(0)
                if (source == null) {
                    val detected = pair.optString(1)
                    if (detected.isNotBlank()) source = normalizeLanguageCode(detected) ?: detected
                }
            }
            return Result(translations, source)
        } finally {
            connection.disconnect()
        }
    }
}

internal fun decodeJavascriptResult(result: String?): String? {
    if (result.isNullOrBlank() || result == "null") return null
    return if (result.startsWith("\"")) {
        runCatching { JSONTokener(result).nextValue() as? String }.getOrNull()
    } else {
        result
    }
}

internal fun parseDetectedPage(result: String?): DetectedPage? {
    val raw = decodeJavascriptResult(result) ?: return null
    return runCatching {
        val obj = JSONObject(raw)
        DetectedPage(
            lang = obj.optString("lang").takeIf { it.isNotBlank() },
            sample = obj.optString("sample"),
        )
    }.getOrNull()
}

internal fun parseTranslationPayload(payloadJson: String): List<TranslatableItem>? = runCatching {
    val array = JSONArray(payloadJson)
    val items = ArrayList<TranslatableItem>(array.length())
    for (i in 0 until array.length()) {
        val item = array.optJSONObject(i) ?: return@runCatching null
        val text = item.optString("text")
        if (text.isBlank()) return@runCatching null
        items.add(TranslatableItem(item.getInt("id"), text))
    }
    items
}.getOrNull()

internal fun buildTranslatedItemsJson(ids: List<Int>, translations: List<String>): String {
    val array = JSONArray()
    for (i in ids.indices) {
        array.put(JSONObject().put("id", ids[i]).put("text", translations.getOrElse(i) { "" }))
    }
    return array.toString()
}

internal fun translationBootstrapJs(session: String): String = """
    (function(session) {
      if (window.__povTranslate && typeof window.__povTranslate.restore === 'function') {
        try { window.__povTranslate.restore(); } catch (e) {}
      }
      var records = [];
      var root = document.body;
      if (!root) { window.PovTranslate.noText(session); return; }
      var skip = { SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, TEXTAREA: 1, CODE: 1, PRE: 1, SVG: 1, CANVAS: 1, OPTION: 1 };
      var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, null, false);
      var node;
      var totalChars = 0;
      while ((node = walker.nextNode()) && records.length < 2000) {
        var parent = node.parentElement;
        if (!parent || skip[parent.tagName] || parent.isContentEditable) continue;
        if (parent.closest && parent.closest('script,style,noscript,textarea,code,pre,svg,canvas,option,[contenteditable]')) continue;
        var text = node.nodeValue || '';
        if (!text.trim()) continue;
        var leadingMatch = text.match(/^\s*/);
        var trailingMatch = text.match(/\s*$/);
        var leading = leadingMatch ? leadingMatch[0] : '';
        var trailing = trailingMatch ? trailingMatch[0] : '';
        var core = text.substring(leading.length, text.length - trailing.length);
        if (!core || !/[A-Za-z0-9\u00C0-\uFFFF]/.test(core)) continue;
        if (totalChars + core.length > 80000) break;
        records.push({ node: node, original: text, leading: leading, trailing: trailing, core: core });
        totalChars += core.length;
      }
      if (!records.length) { window.PovTranslate.noText(session); return; }
      var batches = [];
      var batch = [];
      var batchChars = 0;
      for (var i = 0; i < records.length; i++) {
        var core = records[i].core;
        if (batch.length && (batchChars + core.length > 1800 || batch.length >= 30)) {
          batches.push(batch);
          batch = [];
          batchChars = 0;
        }
        batch.push({ id: i, text: core });
        batchChars += core.length;
      }
      if (batch.length) batches.push(batch);
      var scanTimer = 0;
      var active = true;
      var submitted = {};
      function elementOf(rec) {
        return rec.node && rec.node.parentElement ? rec.node.parentElement : null;
      }
      function isRecordVisible(rec) {
        var el = elementOf(rec);
        if (!el) return false;
        var rect = el.getBoundingClientRect();
        if (rect.width <= 0 || rect.height <= 0) return false;
        var margin = 300;
        return rect.bottom >= -margin && rect.top <= window.innerHeight + margin;
      }
      function batchVisible(batchItems) {
        var firstRec = records[batchItems[0].id];
        var lastRec = records[batchItems[batchItems.length - 1].id];
        var firstEl = firstRec ? elementOf(firstRec) : null;
        var lastEl = lastRec ? elementOf(lastRec) : null;
        var margin = 300;
        var maxY = window.innerHeight + margin;
        if (firstEl && lastEl) {
          var fr = firstEl.getBoundingClientRect();
          var lr = lastEl.getBoundingClientRect();
          if (fr.width > 0 && lr.width > 0 && fr.bottom < -margin && lr.bottom < -margin) return false;
          if (fr.width > 0 && lr.width > 0 && fr.top > maxY && lr.top > maxY) return false;
        }
        for (var i = 0; i < batchItems.length; i++) {
          var rec = records[batchItems[i].id];
          if (rec && isRecordVisible(rec)) return true;
        }
        return false;
      }
      function submit(batchIndex) {
        if (!active || submitted[batchIndex]) return;
        submitted[batchIndex] = true;
        window.PovTranslate.submitBatch(session, batchIndex, batches.length, JSON.stringify(batches[batchIndex]));
      }
      function scanVisible() {
        if (!active) return;
        for (var i = 0; i < batches.length; i++) {
          if (submitted[i]) continue;
          if (batchVisible(batches[i])) submit(i);
        }
      }
      function scheduleScan() {
        if (!active || scanTimer) return;
        scanTimer = setTimeout(function() {
          scanTimer = 0;
          scanVisible();
        }, 120);
      }
      window.__povTranslate = {
        applyBatch: function(s, index, json) {
          if (s !== session || !active) return;
          var items;
          try { items = JSON.parse(json); } catch (e) { return; }
          for (var j = 0; j < items.length; j++) {
            var item = items[j];
            var r = records[item.id];
            if (!r || !r.node || !r.node.parentNode) continue;
            r.node.nodeValue = r.leading + item.text + r.trailing;
          }
        },
        restore: function(s) {
          if (s !== undefined && s !== session) return;
          active = false;
          if (scanTimer) {
            clearTimeout(scanTimer);
            scanTimer = 0;
          }
          document.removeEventListener('scroll', scheduleScan, true);
          window.removeEventListener('resize', scheduleScan);
          for (var j = 0; j < records.length; j++) {
            var r = records[j];
            if (r.node && r.node.parentNode) r.node.nodeValue = r.original;
          }
        }
      };
      document.addEventListener('scroll', scheduleScan, true);
      window.addEventListener('resize', scheduleScan, { passive: true });
      scanVisible();
    })(${JSONObject.quote(session)});
""".trimIndent()

internal const val DESKTOP_MODE_JS = """
    (function() {
      var WIDTH = 1280;
      function applyViewport() {
        var metas = document.querySelectorAll('meta[name="viewport"]');
        if (!metas.length) {
          var meta = document.createElement('meta');
          meta.setAttribute('name', 'viewport');
          var head = document.head || document.documentElement;
          if (head) head.appendChild(meta);
          metas = [meta];
        }
        for (var i = 0; i < metas.length; i++) {
          metas[i].setAttribute('content', 'width=' + WIDTH);
        }
        var style = document.getElementById('__pov_desktop_style');
        if (!style) {
          style = document.createElement('style');
          style.id = '__pov_desktop_style';
          var styleHost = document.head || document.documentElement;
          if (styleHost) styleHost.appendChild(style);
        }
        style.textContent = 'html { min-width: ' + WIDTH + 'px !important; }';
      }
      applyViewport();
      try { window.dispatchEvent(new Event('resize')); } catch (e) {}
      try {
        Object.defineProperty(navigator, 'maxTouchPoints', { get: function() { return 0; } });
      } catch (e) {}
      try {
        Object.defineProperty(navigator, 'platform', { get: function() { return 'Linux x86_64'; } });
      } catch (e) {}
      try {
        var originalUaData = navigator.userAgentData;
        if (originalUaData) {
          Object.defineProperty(navigator, 'userAgentData', {
            get: function() {
              return {
                mobile: false,
                platform: 'Linux',
                brands: originalUaData.brands || [],
                getHighEntropyValues: function() {
                  return Promise.resolve({
                    mobile: false,
                    platform: 'Linux',
                    platformVersion: '',
                    architecture: 'x86',
                    bitness: '64',
                    model: '',
                    uaFullVersion: navigator.userAgent
                  });
                }
              };
            }
          });
        }
      } catch (e) {}
      try {
        Object.defineProperty(window, 'ontouchstart', { value: undefined });
      } catch (e) {}
    })()
"""

internal const val TRANSLATION_DETECT_JS = """
    (function() {
      var lang = document.documentElement ? (document.documentElement.getAttribute('lang') || '') : '';
      var sample = '';
      if (document.body) {
        sample = (document.body.innerText || document.body.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 800);
      }
      return { lang: lang, sample: sample };
    })()
"""

internal fun translationApplyJs(session: String, batchIndex: Int, itemsJson: String): String =
    "window.__povTranslate && window.__povTranslate.applyBatch(" +
        "${JSONObject.quote(session)}, $batchIndex, ${JSONObject.quote(itemsJson)})"

internal fun translationRestoreJs(session: String? = null): String =
    if (session == null) {
        "window.__povTranslate && window.__povTranslate.restore()"
    } else {
        "window.__povTranslate && window.__povTranslate.restore(${JSONObject.quote(session)})"
    }
