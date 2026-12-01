/*
 * ParWani Type: curated first-run defaults, per Ali's order 2026-12-01:
 * ONE version for everyone — the gold cover is applied on first run
 * (double-tap pair and space-swipe language switching are simply the
 * app defaults in Defaults.kt; copy/paste are already pinned in the
 * toolbar and the Ziipin dialer is already the default numpad).
 * Applied once, guarded by a marker pref; afterwards the user can
 * change everything freely.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package helium314.keyboard.latin.utils

import android.content.Context
import androidx.core.content.edit
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.settings.dialogs.COVERS
import helium314.keyboard.settings.dialogs.PREF_APPLIED_COVER

object ParwaniReleaseDefaults {
    private const val MARKER = "parwani_release_defaults_v1"

    @JvmStatic
    fun applyIfNeeded(context: Context) {
        try {
            if (!BuildConfig.CURATED_DEFAULTS) return
            val prefs = context.prefs()
            if (prefs.getBoolean(MARKER, false)) return

            // Gold cover: background image files + its key-color theme,
            // exactly like picking it in the Covers gallery.
            val cover = COVERS.firstOrNull { it.id == "gold_classic" }
            if (cover != null) {
                for (night in listOf(false, true)) for (landscape in listOf(false, true)) {
                    val target = Settings.getCustomBackgroundFile(context, night, landscape)
                    runCatching {
                        target.delete()
                        context.assets.open("covers/${cover.id}.jpg").use { input ->
                            target.outputStream().use { input.copyTo(it) }
                        }
                    }
                }
                KeyboardTheme.writeUserColors(prefs, cover.themeName, cover.colorSettings())
                KeyboardTheme.writeUserAllColors(prefs, cover.themeName, cover.allColors())
                KeyboardTheme.writeUserMoreColors(prefs, cover.themeName, 2)
                prefs.edit {
                    putString(Settings.PREF_THEME_COLORS, cover.themeName)
                    putString(Settings.PREF_THEME_COLORS_NIGHT, cover.themeName)
                    putString(PREF_APPLIED_COVER, cover.id)
                }
                Settings.clearCachedBackgroundImages()
            }

            prefs.edit { putBoolean(MARKER, true) }
        } catch (e: Exception) {
            // Defaults are a first-run nicety; never break IME startup.
        }
    }
}

/**
 * One-time migration for installs created before the hint-source fix:
 * if the stored hint order is exactly the old upstream default (i.e. the
 * user never customized it), replace it with the new default that enables
 * language_priority, so the Persian pair hints (and double-tap) work.
 */
object ParwaniHintFix {
    private const val MARKER = "parwani_hint_fix_v2"

    @JvmStatic
    fun applyIfNeeded(context: Context) {
        try {
            val prefs = context.prefs()
            if (prefs.getBoolean(MARKER, false)) return
            fix(prefs, Settings.PREF_POPUP_KEYS_HINT_ORDER)
            fix(prefs, Settings.PREF_POPUP_KEYS_ORDER)
            prefs.edit { putBoolean(MARKER, true) }
        } catch (e: Exception) {
            // Never break startup for a defaults migration.
        }
    }

    // Force-enable the language_priority source in a stored order string:
    // the Persian pair letters (غ on ع, ض on ص, ...) live in the locale file,
    // which is loaded as priority popup keys. Without this source the keys
    // show no pair hints and double-tap finds no partner, no matter what the
    // (possibly stale) stored string says.
    private fun fix(prefs: android.content.SharedPreferences, key: String) {
        val stored = prefs.getString(key, null) ?: return
        val entries = stored.split("|").map { entry ->
            val kv = entry.split(":", limit = 2)
            if (kv.size == 2 && kv[0] == "language_priority") "language_priority:true" else entry
        }
        val fixed = entries.joinToString("|")
        if (fixed != stored) prefs.edit { putString(key, fixed) }
    }
}

/**
 * Curated batch v2 (Ali's order 2026-12-01 evening, for the gold user):
 * suggestions OFF, the suggestion strip becomes a toolbar strip
 * (TOOLBAR_KEYS mode) pinned with Copy / Cut / Paste / Emoji / Clipboard,
 * and the language-switch key OFF. One-time, curated builds only; the
 * v2 marker is separate so installs that already ran v1 get this too.
 */
object ParwaniCuratedV2 {
    private const val MARKER = "parwani_curated_v2"

    @JvmStatic
    fun applyIfNeeded(context: Context) {
        try {
            if (!BuildConfig.CURATED_DEFAULTS) return
            val prefs = context.prefs()
            if (prefs.getBoolean(MARKER, false)) return
            prefs.edit {
                putBoolean(Settings.PREF_SHOW_SUGGESTIONS, false)
                putString(Settings.PREF_TOOLBAR_MODE, "TOOLBAR_KEYS")
                putBoolean(Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY, false)
                // language changes ONLY by swiping on the space bar (Ali's order):
                // swipe = switch language, long-press space popup off
                putString(Settings.PREF_SPACE_HORIZONTAL_SWIPE, "SWITCH_LANGUAGE")
                putBoolean(Settings.PREF_SPACE_TO_CHANGE_LANG, false)
                putString(Settings.PREF_PINNED_TOOLBAR_KEYS, curatedPinnedToolbarPref())
            }
            prefs.edit { putBoolean(MARKER, true) }
        } catch (e: Exception) {
            // Never break startup for a defaults migration.
        }
    }

    private fun curatedPinnedToolbarPref(): String =
        ToolbarKey.entries.filterNot { it == ToolbarKey.CLOSE_HISTORY }.joinToString("|") {
            it.name + ":" + (it == ToolbarKey.COPY || it == ToolbarKey.CUT || it == ToolbarKey.PASTE ||
                it == ToolbarKey.EMOJI || it == ToolbarKey.CLIPBOARD)
        }
}
