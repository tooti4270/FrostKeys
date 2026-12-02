// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.dialogs

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.edit
import helium314.keyboard.keyboard.ColorSetting
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import java.util.EnumMap

/** A bundled keyboard cover: a background image plus a full key color scheme that is
 *  applied as a user color theme, so the cover colors the keys too (like Ziipin's skins). */
data class Cover(
    val id: String,
    val nameRes: Int,
    val keys: Int,
    val text: Int,
    val hint: Int,
    val functional: Int,
    val action: Int,
    val actionIcon: Int,
) {
    val themeName get() = "cover_$id"

    fun colorSettings() = listOf(
        ColorSetting(KeyboardTheme.COLOR_KEYS, false, keys),
        ColorSetting(KeyboardTheme.COLOR_FUNCTIONAL_KEYS, false, functional),
        ColorSetting(KeyboardTheme.COLOR_SPACEBAR, false, keys),
        ColorSetting(KeyboardTheme.COLOR_TEXT, false, text),
        ColorSetting(KeyboardTheme.COLOR_HINT_TEXT, false, hint),
        ColorSetting(KeyboardTheme.COLOR_SPACEBAR_TEXT, false, text),
        ColorSetting(KeyboardTheme.COLOR_BACKGROUND, false, functional),
        ColorSetting(KeyboardTheme.COLOR_ACCENT, false, action),
        ColorSetting(KeyboardTheme.COLOR_SUGGESTION_TEXT, false, text),
        ColorSetting(KeyboardTheme.COLOR_GESTURE, false, action),
    )

    fun allColors(): EnumMap<ColorType, Int> {
        val map = EnumMap<ColorType, Int>(ColorType::class.java)
        map[ColorType.KEY_BACKGROUND] = keys
        map[ColorType.KEY_TEXT] = text
        map[ColorType.KEY_HINT_TEXT] = hint
        map[ColorType.KEY_ICON] = text
        map[ColorType.SHIFT_KEY_ICON] = text
        map[ColorType.FUNCTIONAL_KEY_BACKGROUND] = functional
        map[ColorType.FUNCTIONAL_KEY_TEXT] = text
        map[ColorType.SPACE_BAR_BACKGROUND] = keys
        map[ColorType.SPACE_BAR_TEXT] = text
        map[ColorType.ACTION_KEY_BACKGROUND] = action
        map[ColorType.ACTION_KEY_ICON] = actionIcon
        map[ColorType.ACTION_KEY_POPUP_KEYS_BACKGROUND] = functional
        map[ColorType.KEY_PREVIEW_BACKGROUND] = keys
        map[ColorType.KEY_PREVIEW_TEXT] = text
        map[ColorType.POPUP_KEYS_BACKGROUND] = functional
        map[ColorType.POPUP_KEY_TEXT] = text
        map[ColorType.POPUP_KEY_ICON] = text
        map[ColorType.STRIP_BACKGROUND] = functional
        map[ColorType.SUGGESTED_WORD] = text
        map[ColorType.SUGGESTION_TYPED_WORD] = text
        map[ColorType.SUGGESTION_VALID_WORD] = text
        map[ColorType.SUGGESTION_AUTO_CORRECT] = action
        map[ColorType.EMOJI_KEY_TEXT] = text
        map[ColorType.EMOJI_CATEGORY] = hint
        map[ColorType.EMOJI_CATEGORY_SELECTED] = action
        map[ColorType.TOOL_BAR_KEY] = text
        map[ColorType.TOOL_BAR_KEY_ENABLED_BACKGROUND] = action
        map[ColorType.TOOL_BAR_EXPAND_KEY] = text
        map[ColorType.TOOL_BAR_EXPAND_KEY_BACKGROUND] = functional
        map[ColorType.GESTURE_TRAIL] = action
        map[ColorType.GESTURE_PREVIEW] = keys
        map[ColorType.NAVIGATION_BAR] = functional
        map[ColorType.MORE_SUGGESTIONS_BACKGROUND] = functional
        map[ColorType.MORE_SUGGESTIONS_WORD_BACKGROUND] = keys
        map[ColorType.MORE_SUGGESTIONS_HINT] = hint
        map[ColorType.CLIPBOARD_SUGGESTION_BACKGROUND] = functional
        map[ColorType.CLIPBOARD_PIN] = action
        map[ColorType.REMOVE_SUGGESTION_ICON] = text
        map[ColorType.AUTOFILL_BACKGROUND_CHIP] = functional
        map[ColorType.ONE_HANDED_MODE_BUTTON] = text
        return map
    }
}

val COVERS = listOf(
    Cover("black_stone", R.string.cover_black_stone, 0xFF1B1B1E.toInt(), 0xFFF2F2F2.toInt(), 0xFF9A9AA0.toInt(), 0xFF101012.toInt(), 0xFF3A3A3E.toInt(), 0xFFFFFFFF.toInt()),
    Cover("gold_classic", R.string.cover_gold_classic, 0xFF171208.toInt(), 0xFFF5D67B.toInt(), 0xFFB9974F.toInt(), 0xFF100C05.toInt(), 0xFFD4AF37.toInt(), 0xFF1A1405.toInt()),
    Cover("ios_pink", R.string.cover_ios_pink, 0xFFFFFFFF.toInt(), 0xFF5A3D44.toInt(), 0xFFB98A97.toInt(), 0xFFF7DCE3.toInt(), 0xFFF2A7BB.toInt(), 0xFF5A3D44.toInt()),
    Cover("black_glass", R.string.cover_black_glass, 0xFF131820.toInt(), 0xFFE8F4FF.toInt(), 0xFF7D8AA0.toInt(), 0xFF0B0E13.toInt(), 0xFFC62828.toInt(), 0xFFFFFFFF.toInt()),
    Cover("pink_heart", R.string.cover_pink_heart, 0xFFFFF0F5.toInt(), 0xFFA4133C.toInt(), 0xFFC97B94.toInt(), 0xFFFFD6E4.toInt(), 0xFFFF5D8F.toInt(), 0xFFFFFFFF.toInt()),
    Cover("space_purple", R.string.cover_space_purple, 0xFF251345.toInt(), 0xFFE6D7FF.toInt(), 0xFF9D84D6.toInt(), 0xFF180B30.toInt(), 0xFF7C4DFF.toInt(), 0xFFFFFFFF.toInt()),
    Cover("vintage_clock", R.string.cover_vintage_clock, 0xFF2E1F16.toInt(), 0xFFFFD9A0.toInt(), 0xFFA97C50.toInt(), 0xFF211610.toInt(), 0xFFB07D3C.toInt(), 0xFF1D130A.toInt()),
    Cover("ice_blue", R.string.cover_ice_blue, 0xFF14365C.toInt(), 0xFFDFF1FF.toInt(), 0xFF7FB2DD.toInt(), 0xFF0E2A47.toInt(), 0xFF4DB2FF.toInt(), 0xFF06233F.toInt()),
    Cover("chick", R.string.cover_chick, 0xFFFFFAF0.toInt(), 0xFF7A4A21.toInt(), 0xFFBD8F57.toInt(), 0xFFFFE9C9.toInt(), 0xFFFFB340.toInt(), 0xFF5C360F.toInt()),
    Cover("red_car", R.string.cover_red_car, 0xFF170D0D.toInt(), 0xFFFFE9E9.toInt(), 0xFFA08A8A.toInt(), 0xFF0F0A0A.toInt(), 0xFFD21F26.toInt(), 0xFFFFFFFF.toInt()),
    Cover("knitted", R.string.cover_knitted, 0xFFF7F2E7.toInt(), 0xFF4A4238.toInt(), 0xFF9A8F7A.toInt(), 0xFFE7DDCB.toInt(), 0xFF7FA6C9.toInt(), 0xFFFFFFFF.toInt()),
    Cover("valentine", R.string.cover_valentine, 0xFFFFF5F7.toInt(), 0xFFB3122E.toInt(), 0xFFCF7D8F.toInt(), 0xFFFFD9E2.toInt(), 0xFFE63950.toInt(), 0xFFFFFFFF.toInt()),
    Cover("never_give_up", R.string.cover_never_give_up, 0xD91B1B20.toInt(), 0xFFFFFFFF.toInt(), 0xFFB8B8C0.toInt(), 0xD90C0C10.toInt(), 0xFFE02020.toInt(), 0xFFFFFFFF.toInt()),
    Cover("bugs_red", R.string.cover_bugs_red, 0xD916161A.toInt(), 0xFFFFFFFF.toInt(), 0xFF9ED8DC.toInt(), 0xD90B0B0E.toInt(), 0xFFE0231F.toInt(), 0xFFFFFFFF.toInt()),
    Cover("stay_focused", R.string.cover_stay_focused, 0xD9FFFFFF.toInt(), 0xFF141414.toInt(), 0xFF6E6E6E.toInt(), 0xD9E4E4E4.toInt(), 0xFFE01A1A.toInt(), 0xFFFFFFFF.toInt()),
    Cover("stay_lowkey", R.string.cover_stay_lowkey, 0xD9FFFFFF.toInt(), 0xFF141414.toInt(), 0xFF707070.toInt(), 0xD9E6E6E6.toInt(), 0xFFD81F26.toInt(), 0xFFFFFFFF.toInt()),
    Cover("wolf_shadow", R.string.cover_wolf_shadow, 0xD90A0A0D.toInt(), 0xFFF2F2F2.toInt(), 0xFF9A9AA2.toInt(), 0xD9050508.toInt(), 0xFFC00E14.toInt(), 0xFFFFFFFF.toInt()),
    Cover("ski_mask", R.string.cover_ski_mask, 0xD91D1D20.toInt(), 0xFFF5F5F5.toInt(), 0xFFA5A5AD.toInt(), 0xD9111114.toInt(), 0xFFC8102E.toInt(), 0xFFFFFFFF.toInt()),
    Cover("white_ghost", R.string.cover_white_ghost, 0xD9F5F5F5.toInt(), 0xFF101010.toInt(), 0xFF787878.toInt(), 0xD9E1E1E1.toInt(), 0xFFE01E26.toInt(), 0xFFFFFFFF.toInt()),
    Cover("blue_cat", R.string.cover_blue_cat, 0xD90A1434.toInt(), 0xFFEAF6FF.toInt(), 0xFF7FC4FF.toInt(), 0xD9060D26.toInt(), 0xFF1E90FF.toInt(), 0xFFFFFFFF.toInt()),
    Cover("dark_clown", R.string.cover_dark_clown, 0xD9141013.toInt(), 0xFFFFFFFF.toInt(), 0xFFACACB4.toInt(), 0xD9080608.toInt(), 0xFFD20F22.toInt(), 0xFFFFFFFF.toInt()),
    Cover("smile_cry", R.string.cover_smile_cry, 0xD90A1022.toInt(), 0xFFF4F7FF.toInt(), 0xFF8FB4FF.toInt(), 0xD9050816.toInt(), 0xFF2456E6.toInt(), 0xFFFFFFFF.toInt()),
    Cover("dark_angel", R.string.cover_dark_angel, 0xD90B0E14.toInt(), 0xFFEFFAFF.toInt(), 0xFF7FE7F2.toInt(), 0xD905070C.toInt(), 0xFF17BFD6.toInt(), 0xFF052A30.toInt()),
    Cover("goku_street", R.string.cover_goku_street, 0xD9121016.toInt(), 0xFFFFFFFF.toInt(), 0xFFCDBDFF.toInt(), 0xD907070A.toInt(), 0xFFE63A1E.toInt(), 0xFFFFFFFF.toInt()),
    Cover("gojo_neon", R.string.cover_gojo_neon, 0xD90A0A1A.toInt(), 0xFFF2F6FF.toInt(), 0xFF7FB2FF.toInt(), 0xD9050512.toInt(), 0xFFFF2E4D.toInt(), 0xFFFFFFFF.toInt()),
)

const val PREF_APPLIED_COVER = "applied_cover"

@Composable
fun CoversDialog(onDismissRequest: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    var applied by remember { mutableStateOf(prefs.getString(PREF_APPLIED_COVER, null)) }
    Dialog(onDismissRequest = onDismissRequest) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.covers), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.heightIn(max = 460.dp)
                ) {
                    items(COVERS) { cover ->
                        val bitmap = remember(cover.id) {
                            runCatching {
                                ctx.assets.open("covers/${cover.id}.jpg").use { BitmapFactory.decodeStream(it) }
                            }.getOrNull()?.asImageBitmap()
                        }
                        Column(
                            Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .then(
                                    if (applied == cover.id)
                                        Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp))
                                    else Modifier
                                )
                                .clickable {
                                    // Remember the theme the user had before the
                                    // FIRST cover, so Remove can restore it (the
                                    // old code hard-reset to the stock theme).
                                    val previousCover = prefs.getString(PREF_APPLIED_COVER, null)
                                    if (previousCover == null) {
                                        prefs.edit {
                                            putString("cover_prev_theme_colors",
                                                prefs.getString(Settings.PREF_THEME_COLORS, Defaults.PREF_THEME_COLORS))
                                            putString("cover_prev_theme_colors_night",
                                                prefs.getString(Settings.PREF_THEME_COLORS_NIGHT, Defaults.PREF_THEME_COLORS_NIGHT))
                                        }
                                    } else if (previousCover != cover.id) {
                                        // Clean up the previous cover's orphaned theme.
                                        val oldTheme = "cover_$previousCover"
                                        prefs.edit {
                                            remove(Settings.PREF_USER_COLORS_PREFIX + oldTheme)
                                            remove(Settings.PREF_USER_ALL_COLORS_PREFIX + oldTheme)
                                            remove(Settings.PREF_USER_MORE_COLORS_PREFIX + oldTheme)
                                        }
                                    }
                                    // background image files (day/night, portrait/landscape)
                                    for (night in listOf(false, true)) for (landscape in listOf(false, true)) {
                                        val target = Settings.getCustomBackgroundFile(ctx, night, landscape)
                                        runCatching {
                                            target.delete()
                                            ctx.assets.open("covers/${cover.id}.jpg").use { input ->
                                                target.outputStream().use { input.copyTo(it) }
                                            }
                                        }
                                    }
                                    // the cover's own key colors, as a user color theme
                                    KeyboardTheme.writeUserColors(prefs, cover.themeName, cover.colorSettings())
                                    KeyboardTheme.writeUserAllColors(prefs, cover.themeName, cover.allColors())
                                    KeyboardTheme.writeUserMoreColors(prefs, cover.themeName, 2)
                                    prefs.edit {
                                        putString(Settings.PREF_THEME_COLORS, cover.themeName)
                                        putString(Settings.PREF_THEME_COLORS_NIGHT, cover.themeName)
                                        putString(PREF_APPLIED_COVER, cover.id)
                                    }
                                    Settings.clearCachedBackgroundImages()
                                    KeyboardSwitcher.getInstance().setThemeNeedsReload()
                                    applied = cover.id
                                    Toast.makeText(ctx, R.string.cover_applied, Toast.LENGTH_SHORT).show()
                                }
                        ) {
                            if (bitmap != null)
                                Image(
                                    bitmap = bitmap,
                                    contentDescription = stringResource(cover.nameRes),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                                )
                            Text(
                                stringResource(cover.nameRes),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = {
                    for (night in listOf(false, true)) for (landscape in listOf(false, true))
                        runCatching { Settings.getCustomBackgroundFile(ctx, night, landscape).delete() }
                    applied?.let { id ->
                        val themeName = "cover_$id"
                        prefs.edit {
                            remove(Settings.PREF_USER_COLORS_PREFIX + themeName)
                            remove(Settings.PREF_USER_ALL_COLORS_PREFIX + themeName)
                            remove(Settings.PREF_USER_MORE_COLORS_PREFIX + themeName)
                        }
                    }
                    prefs.edit {
                        putString(Settings.PREF_THEME_COLORS,
                            prefs.getString("cover_prev_theme_colors", null) ?: Defaults.PREF_THEME_COLORS)
                        putString(Settings.PREF_THEME_COLORS_NIGHT,
                            prefs.getString("cover_prev_theme_colors_night", null) ?: Defaults.PREF_THEME_COLORS_NIGHT)
                        remove("cover_prev_theme_colors")
                        remove("cover_prev_theme_colors_night")
                        remove(PREF_APPLIED_COVER)
                    }
                    Settings.clearCachedBackgroundImages()
                    KeyboardSwitcher.getInstance().setThemeNeedsReload()
                    applied = null
                    Toast.makeText(ctx, R.string.cover_removed, Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.cover_remove)) }
                TextButton(onClick = onDismissRequest) { Text(stringResource(android.R.string.cancel)) }
            }
        }
    }
}
