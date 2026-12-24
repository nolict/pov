package com.pov.browser

import android.webkit.JavascriptInterface
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import org.json.JSONObject

internal const val PAGE_FILE_BRIDGE = "PovFile"
private const val MIN_FREE_BYTES = 64L shl 20
private const val CHUNK_BYTES = 1 shl 20

/** A file that a page made itself, on its way out of the page. The random name keeps other pages from writing to it. */
internal class PageFile(val file: File) {
    val token: String get() = file.name
}

/** Receives a [PageFile] in pieces on a WebView thread. [current] is the only one that may be written. */
internal class PageFileBridge(
    private val current: () -> PageFile?,
    private val onDone: (page: PageFile, name: String, mimeType: String, complete: Boolean) -> Unit,
) {
    @JavascriptInterface
    fun write(token: String, base64: String): Boolean {
        val page = current()?.takeIf { it.token == token } ?: return false
        return try {
            if (page.file.absoluteFile.parentFile!!.usableSpace < MIN_FREE_BYTES) return false
            FileOutputStream(page.file, true).use { it.write(java.util.Base64.getDecoder().decode(base64)) }
            true
        } catch (_: IOException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    @JavascriptInterface
    fun close(token: String, name: String, mimeType: String, complete: Boolean) {
        onDone(current()?.takeIf { it.token == token } ?: return, name, mimeType, complete)
    }
}

/**
 * Android reports such a download without its name, and pages often revoke the address right after the click.
 * So this remembers both; it holds a file no longer than the page itself does, except for the last one clicked.
 */
internal const val PAGE_FILE_JS = """
    (function () {
      if (window.__povFile) return;
      var files = new Map(), last = null, link = HTMLAnchorElement.prototype;
      var create = URL.createObjectURL, revoke = URL.revokeObjectURL, click = link.click, send = link.dispatchEvent;
      function note(a) {
        var url = String(a.href);
        if (/^(blob|data):/.test(url)) last = { url: url, name: a.download, file: files.get(url) };
      }
      Object.defineProperty(window, '__povFile', { value: function (url) {
        var found = last && (last.url === url || /^data:/.test(last.url) && /^data:/.test(url)) ? last : null;
        last = null;
        return { name: found ? found.name : '', file: found && found.file || files.get(url) };
      } });
      URL.createObjectURL = function (file) {
        var url = create.apply(this, arguments);
        if (file instanceof Blob) files.set(url, file);
        return url;
      };
      URL.revokeObjectURL = function (url) { files.delete(String(url)); return revoke.apply(this, arguments); };
      link.click = function () { note(this); return click.apply(this, arguments); };
      link.dispatchEvent = function (event) { if (event && event.type === 'click') note(this); return send.apply(this, arguments); };
      window.addEventListener('click', function (event) {
        var target = event.composedPath()[0], a = target && target.closest && target.closest('a[href]');
        if (a) note(a);
      }, true);
    })()
"""

/** Makes the page hand over the file behind [url]; every piece waits for the one before it to be on disk. */
internal fun sendPageFileJs(token: String, url: String): String = """
    (async function (token, url) {
      // Many sites forbid themselves to fetch such an address.
      function decode(url) {
        var comma = url.indexOf(','), type = url.slice(5, comma), text = unescape(url.slice(comma + 1));
        if (/;base64${'$'}/i.test(type)) text = atob(text);
        return new Blob([Uint8Array.from(text, function (c) { return c.charCodeAt(0); })], { type: type.split(';')[0] });
      }
      var bridge = window.$PAGE_FILE_BRIDGE;
      try {
        var found = window.__povFile ? window.__povFile(url) : { name: '' };
        var file = found.file || (/^data:/.test(url) ? decode(url) : await (await fetch(url)).blob());
        for (var at = 0; at < file.size; at += $CHUNK_BYTES) {
          var text = await new Promise(function (resolve, reject) {
            var reader = new FileReader();
            reader.onload = function () { resolve(reader.result.slice(reader.result.indexOf(',') + 1)); };
            reader.onerror = reject;
            reader.readAsDataURL(file.slice(at, at + $CHUNK_BYTES));
          });
          if (!bridge.write(token, text)) throw 0;
        }
        bridge.close(token, String(found.name || ''), String(file.type || ''), true);
      } catch (e) {
        bridge.close(token, '', '', false);
      }
    })(${JSONObject.quote(token)}, ${JSONObject.quote(url)})
""".trimIndent()
