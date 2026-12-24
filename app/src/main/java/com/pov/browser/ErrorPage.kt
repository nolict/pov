package com.pov.browser

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

private const val ICON_ALERT =
    "M11 15h2v2h-2zm0-8h2v6h-2zm.99-5C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8z"
private const val ICON_SEARCH =
    "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5C16,5.91 13.09,3 9.5,3S3,5.91 3,9.5S5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57L14,14.71v0.79l5,4.99L20.49,19L15.5,14zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5S14,7.01 14,9.5S11.99,14 9.5,14z"
private const val ICON_OFFLINE =
    "M23.64 7c-.45-.34-4.93-4-11.64-4-1.5 0-2.89.19-4.15.48L18.18 13.8 23.64 7zm-6.6 8.22L3.27 1.44 2 2.72l2.05 2.06C1.91 5.76.59 6.82.36 7l11.63 14.49.01.01.01-.01 3.9-4.86 3.32 3.32 1.27-1.27-3.46-3.46z"
private const val ICON_CLOCK =
    "M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8zm.5-13H11v6l5.25 3.15.75-1.23-4.5-2.67z"
private const val ICON_UNLOCKED =
    "M12 17c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm6-9h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6h1.9c0-1.71 1.39-3.1 3.1-3.1s3.1 1.39 3.1 3.1v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm0 12H6V10h12v10z"

/** Why a page did not open, as far as the user can do something about it. */
internal enum class PageError(@StringRes val title: Int, @StringRes val hint: Int, val icon: String) {
    OFFLINE(R.string.error_offline, R.string.error_offline_hint, ICON_OFFLINE),
    NOT_FOUND(R.string.error_not_found, R.string.error_not_found_hint, ICON_SEARCH),
    TIMEOUT(R.string.error_timeout, R.string.error_timeout_hint, ICON_CLOCK),
    REFUSED(R.string.error_refused, R.string.error_refused_hint, ICON_ALERT),
    CERTIFICATE(R.string.error_certificate, R.string.error_certificate_hint, ICON_UNLOCKED),
    INSECURE(R.string.error_insecure, R.string.error_insecure_hint, ICON_UNLOCKED),
    LOGIN(R.string.error_login, R.string.error_login_hint, ICON_UNLOCKED),
    OTHER(R.string.error_other, R.string.error_other_hint, ICON_ALERT);

    companion object {
        /** [code] is Chromium's name of the error; Android's own numbers put different causes together. */
        fun of(code: String): PageError = when {
            "INTERNET_DISCONNECTED" in code -> OFFLINE
            "NAME_NOT_RESOLVED" in code || "NAME_RESOLUTION_FAILED" in code -> NOT_FOUND
            "TIMED_OUT" in code -> TIMEOUT
            "ERR_CERT" in code || "ERR_SSL" in code -> CERTIFICATE
            "CLEARTEXT" in code -> INSECURE
            "ERR_CONNECTION" in code || "UNREACHABLE" in code || "EMPTY_RESPONSE" in code -> REFUSED
            code == "HTTP 401" -> LOGIN
            else -> OTHER
        }
    }
}

/** A plain page without scripts, so it scrolls, refreshes and shows in the tab cards like any other. */
internal fun errorPageHtml(context: Context, url: String, code: String): String {
    val error = PageError.of(code)
    // The same address can never work without encryption, as Pov does not allow that.
    val secure = error == PageError.INSECURE
    val target = if (secure) url.replaceFirst("http://", "https://") else url
    val action = context.getString(if (secure) R.string.error_try_https else R.string.error_retry)
    return """
<!doctype html><html lang="${appLanguage(context)}"><head>
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'">
<meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><meta name="color-scheme" content="light dark">
<title>${escapeHtml(context.getString(error.title))}</title>
<style>
:root { ${cssColors(systemColors(context, dark = false))} }
@media (prefers-color-scheme: dark) { :root { ${cssColors(systemColors(context, dark = true))} } }
body { margin: 0 auto; max-width: 420px; padding: 20vh 36px 24px; text-align: center; font: 14px/20px sans-serif; background: var(--background); color: var(--muted); }
.icon { width: 96px; height: 96px; margin: 0 auto 24px; border-radius: 25%; background: var(--tile); display: grid; place-items: center; }
svg { width: 44px; height: 44px; fill: var(--muted); }
h1 { margin: 0 0 10px; font-size: 22px; line-height: 28px; font-weight: 600; color: var(--text); }
p { margin: 0 0 10px; }
.address { color: var(--text); overflow-wrap: anywhere; display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 3; overflow: hidden; }
a { display: inline-block; margin: 14px 0 24px; padding: 14px 24px; border-radius: 24px; font-weight: 500; text-decoration: none; background: var(--primary); color: var(--on-primary); -webkit-tap-highlight-color: transparent; }
a:active { opacity: .8; }
small { display: block; font-size: 12px; line-height: 16px; overflow-wrap: anywhere; }
</style></head><body>
<div class="icon"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="${error.icon}"/></svg></div>
<h1>${escapeHtml(context.getString(error.title))}</h1>
<p class="address">${escapeHtml(url)}</p>
<p>${escapeHtml(context.getString(error.hint))}</p>
<a href="${escapeHtml(target)}">${escapeHtml(action)}</a>
<small>${escapeHtml(code.removePrefix("net::"))}</small>
</body></html>
""".trimIndent()
}

private fun appLanguage(context: Context): String = context.resources.configuration.locales[0].toLanguageTag()

private fun cssColors(scheme: ColorScheme): String = listOf(
    "background" to scheme.background,
    "text" to scheme.onBackground,
    "muted" to scheme.onSurfaceVariant,
    "tile" to scheme.surfaceContainerHigh,
    "primary" to scheme.primary,
    "on-primary" to scheme.onPrimary,
).joinToString(" ") { (name, color) -> "--$name: ${css(color)};" }

private fun css(color: Color): String = "#%06X".format(java.util.Locale.ROOT, color.toArgb() and 0xFFFFFF)
