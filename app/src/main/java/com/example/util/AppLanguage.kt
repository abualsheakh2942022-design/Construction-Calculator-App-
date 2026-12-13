package com.example.util

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Supported app languages and their corresponding text/layout direction.
 *
 * - [ARABIC] uses Right-to-Left (RTL) layout and `res/values-ar/strings.xml`.
 * - [ENGLISH] uses Left-to-Right (LTR) layout and `res/values-en/strings.xml`.
 * - [SYSTEM] follows the device locale (RTL for Arabic/Hebrew/Persian/Urdu, LTR otherwise).
 */
enum class AppLanguage(val tag: String) {
    ARABIC("ar"),
    ENGLISH("en"),
    SYSTEM("system");

    fun resolveLocale(systemLocale: Locale = defaultSystemLocale()): Locale = when (this) {
        ARABIC -> Locale.Builder().setLanguage("ar").build()
        ENGLISH -> Locale.Builder().setLanguage("en").build()
        SYSTEM -> systemLocale
    }

    fun isRtl(systemLocale: Locale = defaultSystemLocale()): Boolean {
        val locale = resolveLocale(systemLocale)
        return locale.language.lowercase(Locale.ROOT) in RTL_LANGUAGE_CODES
    }

    fun resolveLayoutDirection(systemLocale: Locale = defaultSystemLocale()): LayoutDirection =
        if (isRtl(systemLocale)) LayoutDirection.Rtl else LayoutDirection.Ltr

    companion object {
        private val RTL_LANGUAGE_CODES = setOf("ar", "fa", "he", "iw", "ur", "yi", "ps", "sd", "ckb")

        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.tag.equals(tag, ignoreCase = true) } ?: ARABIC

        fun defaultSystemLocale(): Locale {
            val locales = android.content.res.Resources.getSystem().configuration.locales
            return if (!locales.isEmpty) locales[0] else Locale.getDefault()
        }
    }
}

/**
 * Immutable holder exposed through [LocalAppLanguageController] so any Composable can read
 * the active language, active layout direction, or request a language switch.
 */
@Immutable
data class AppLanguageController(
    val currentLanguage: AppLanguage = AppLanguage.ARABIC,
    val isRtl: Boolean = true,
    val onSelectLanguage: (AppLanguage) -> Unit = {}
)

val LocalAppLanguageController = staticCompositionLocalOf { AppLanguageController() }

/**
 * Persistent preference manager backed by SharedPreferences (zero extra dependencies).
 * Defaults to [AppLanguage.ARABIC] to preserve the app's existing experience.
 */
object AppLanguageManager {
    private const val PREFS_NAME = "app_language_prefs"
    private const val KEY_LANGUAGE = "selected_language"

    private val _language = MutableStateFlow(AppLanguage.ARABIC)
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    fun initialize(context: Context) {
        _language.value = loadSavedLanguage(context)
    }

    fun loadSavedLanguage(context: Context): AppLanguage {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return AppLanguage.fromTag(prefs.getString(KEY_LANGUAGE, AppLanguage.ARABIC.tag))
    }

    fun setLanguage(context: Context, newLanguage: AppLanguage) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_LANGUAGE, newLanguage.tag).apply()
        _language.value = newLanguage
    }

    /**
     * Wraps an Activity base [Context] inside `attachBaseContext()` with the selected [Locale]
     * and explicit layout direction. Keeps `LocalContext` as the real Activity so
     * CredentialManager, Photo Picker, and Intents continue working natively.
     */
    fun wrapContext(baseContext: Context, appLanguage: AppLanguage): Context {
        val targetLocale = appLanguage.resolveLocale()
        Locale.setDefault(targetLocale)
        val config = Configuration(baseContext.resources.configuration)
        config.setLocale(targetLocale)
        config.setLayoutDirection(targetLocale)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            config.setLocales(LocaleList(targetLocale))
        }
        return baseContext.createConfigurationContext(config)
    }
}

/**
 * Explicitly supplies [LocalLayoutDirection] (RTL for Arabic, LTR for English) and
 * [LocalAppLanguageController] to the entire Compose hierarchy.
 */
@Composable
fun ProvideAppLanguage(
    language: AppLanguage,
    onSelectLanguage: (AppLanguage) -> Unit,
    content: @Composable () -> Unit
) {
    val systemLocale = AppLanguage.defaultSystemLocale()
    val layoutDirection = language.resolveLayoutDirection(systemLocale)
    val isRtl = layoutDirection == LayoutDirection.Rtl

    val controller = remember(language, isRtl, onSelectLanguage) {
        AppLanguageController(
            currentLanguage = language,
            isRtl = isRtl,
            onSelectLanguage = onSelectLanguage
        )
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides layoutDirection,
        LocalAppLanguageController provides controller,
        content = content
    )
}
