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
    private const val MARKER = "parwani_hint_fix_v1"
    private const val OLD_DEFAULT = "number:true|language_priority:false|layout:true|symbols:true|language:true"

    @JvmStatic
    fun applyIfNeeded(context: Context) {
        try {
            val prefs = context.prefs()
            if (prefs.getBoolean(MARKER, false)) return
            val stored = prefs.getString(Settings.PREF_POPUP_KEYS_HINT_ORDER, null)
            if (stored == OLD_DEFAULT) {
                prefs.edit { putString(Settings.PREF_POPUP_KEYS_HINT_ORDER, Defaults.PREF_POPUP_KEYS_HINT_ORDER) }
            }
            prefs.edit { putBoolean(MARKER, true) }
        } catch (e: Exception) {
            // Never break startup for a defaults migration.
        }
    }
}
