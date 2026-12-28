package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

import java.util.UUID

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

private const val APPCHECK_STATE_PREFS = "videocraft_appcheck_prefs"
private const val DEBUG_TOKEN_FROM_INTENT_KEY = "debug_token_from_intent"
private const val USER_DEBUG_MODE_KEY = "user_debug_mode_enabled"
private const val PENDING_RECAPTCHA_PLACEHOLDER = "recaptcha-site-key-pending-publish"

object AppCheckDiagnostics {
    @Volatile
    var activeProvider: String = "Sin inicializar"
        internal set

    @Volatile
    var lastInitError: String? = null
        internal set

    fun readStoredDebugSecret(context: Context): String? {
        return try {
            val persistenceKey = FirebaseApp.getInstance().persistenceKey
            val prefs = context.getSharedPreferences(
                "$DEBUG_STORE_PREFIX$persistenceKey",
                Context.MODE_PRIVATE
            )
            prefs.getString(DEBUG_SECRET_KEY, null)?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun enableAndGetDebugToken(context: Context): String {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        val persistenceKey = FirebaseApp.getInstance().persistenceKey
        val debugPrefs = context.getSharedPreferences(
            "$DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )
        val token = debugPrefs.getString(DEBUG_SECRET_KEY, null)?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString()
        debugPrefs.edit().putString(DEBUG_SECRET_KEY, token).commit()
        context.getSharedPreferences(APPCHECK_STATE_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(USER_DEBUG_MODE_KEY, true)
            .commit()
        return token
    }
}

private fun resolveRecaptchaSiteKey(context: Context): String? {
    val resId = context.resources.getIdentifier(RECAPTCHA_SITE_KEY_RES, "string", context.packageName)
    if (resId == 0) {
        Log.e(TAG, "recaptcha_site_key string resource not found in package.")
        return null
    }
    val siteKey = context.getString(resId)
    if (siteKey.isBlank() || siteKey == PENDING_RECAPTCHA_PLACEHOLDER) {
        Log.w(TAG, "recaptcha_site_key is blank or still pending publish.")
        return null
    }
    return siteKey
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        if (BuildConfig.DEBUG) {
            val statePrefs = context.getSharedPreferences(APPCHECK_STATE_PREFS, Context.MODE_PRIVATE)
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)

            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit() ensures the secret is written before DebugAppCheckProviderFactory reads it
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                statePrefs.edit()
                    .putBoolean(DEBUG_TOKEN_FROM_INTENT_KEY, true)
                    .commit()
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                AppCheckDiagnostics.activeProvider = "Debug (Intent AI Studio)"
                AppCheckDiagnostics.lastInitError = null
                Log.d(TAG, "App Check debug secret configured from Intent; DebugAppCheckProviderFactory installed.")
            } else if (statePrefs.getBoolean(DEBUG_TOKEN_FROM_INTENT_KEY, false)) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                AppCheckDiagnostics.activeProvider = "Debug (guardado AI Studio)"
                AppCheckDiagnostics.lastInitError = null
                Log.d(TAG, "Reusing previously provisioned App Check debug token.")
            } else if (statePrefs.getBoolean(USER_DEBUG_MODE_KEY, false)) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                AppCheckDiagnostics.activeProvider = "Debug (manual en teléfono)"
                AppCheckDiagnostics.lastInitError = null
                Log.d(TAG, "Using user-enabled App Check debug token on device.")
            } else {
                // Standalone debug APK (e.g., downloaded from GitHub Actions onto a real phone):
                // prefer reCAPTCHA Enterprise when configured so AI calls pass App Check attestation.
                val siteKey = resolveRecaptchaSiteKey(context)
                if (siteKey != null) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    AppCheckDiagnostics.activeProvider = "reCAPTCHA Enterprise"
                    AppCheckDiagnostics.lastInitError = null
                    Log.d(TAG, "Standalone debug build: RecaptchaAppCheckProviderFactory installed.")
                } else {
                    Log.w(TAG, "No debug token and no reCAPTCHA site key; falling back to DebugAppCheckProviderFactory.")
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance()
                    )
                    AppCheckDiagnostics.activeProvider = "Debug (sin clave reCAPTCHA)"
                    AppCheckDiagnostics.lastInitError = null
                }
            }
        } else {
            val siteKey = resolveRecaptchaSiteKey(context)
            if (siteKey != null) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                )
                AppCheckDiagnostics.activeProvider = "reCAPTCHA Enterprise (Release)"
                AppCheckDiagnostics.lastInitError = null
                Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
            } else {
                AppCheckDiagnostics.activeProvider = "Sin proveedor (falta reCAPTCHA)"
            }
        }
    } catch (e: Exception) {
        AppCheckDiagnostics.lastInitError = e.localizedMessage ?: e.javaClass.simpleName
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}
