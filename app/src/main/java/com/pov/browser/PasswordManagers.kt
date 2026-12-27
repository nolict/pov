package com.pov.browser

import android.content.Context
import android.os.Build
import android.view.View
import android.view.autofill.AutofillManager
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/**
 * Lets pages use the password manager that the user chose in Android, in all profiles. Pov stores no password itself.
 */
class PasswordManagers private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("pov_settings", Context.MODE_PRIVATE)

    var fillPasswords by mutableStateOf(prefs.getBoolean(KEY_FILL, true))
        private set

    /** Off at first: a password manager refuses the passkeys of a browser it does not trust, and Google does not know Pov. */
    var passkeys by mutableStateOf(prefs.getBoolean(KEY_PASSKEYS, false))
        private set

    /** Before Android 14 a browser cannot name the site that asks. */
    val passkeysSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)

    fun enableFill(enabled: Boolean) {
        fillPasswords = enabled
        prefs.edit().putBoolean(KEY_FILL, enabled).apply()
    }

    fun enablePasskeys(enabled: Boolean) {
        passkeys = enabled
        prefs.edit().putBoolean(KEY_PASSKEYS, enabled).apply()
    }

    fun applyTo(webView: WebView) {
        // What a WebView sets itself; with "auto" Android leaves its pages out.
        webView.importantForAutofill =
            if (fillPasswords) View.IMPORTANT_FOR_AUTOFILL_YES else View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        if (!passkeysSupported) return
        WebSettingsCompat.setWebAuthenticationSupport(
            webView.settings,
            if (passkeys) WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER else WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_NONE,
        )
    }

    companion object {
        private const val KEY_FILL = "fill_passwords"
        private const val KEY_PASSKEYS = "passkeys"
        private var instance: PasswordManagers? = null

        /** On the main thread. */
        fun get(context: Context): PasswordManagers =
            instance ?: PasswordManagers(context.applicationContext).also { instance = it }

        /** The name of the app that fills passwords, null when none is chosen, and empty when Android does not tell. */
        fun chosenApp(context: Context): String? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return ""
            val service = context.getSystemService(AutofillManager::class.java)?.autofillServiceComponentName ?: return null
            return runCatching {
                context.packageManager.getServiceInfo(service, 0).loadLabel(context.packageManager).toString()
            }.getOrDefault("")
        }
    }
}
