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
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs

data class Cover(val id: String, val nameRes: Int, val theme: String)

val COVERS = listOf(
    Cover("black_stone", R.string.cover_black_stone, KeyboardTheme.THEME_BLACK),
    Cover("gold_classic", R.string.cover_gold_classic, KeyboardTheme.THEME_BLACK),
    Cover("ios_pink", R.string.cover_ios_pink, KeyboardTheme.THEME_LIGHT),
    Cover("black_glass", R.string.cover_black_glass, KeyboardTheme.THEME_BLACK),
    Cover("pink_heart", R.string.cover_pink_heart, KeyboardTheme.THEME_LIGHT),
    Cover("space_purple", R.string.cover_space_purple, KeyboardTheme.THEME_BLACK),
    Cover("vintage_clock", R.string.cover_vintage_clock, KeyboardTheme.THEME_BROWN),
    Cover("ice_blue", R.string.cover_ice_blue, KeyboardTheme.THEME_DARK),
    Cover("chick", R.string.cover_chick, KeyboardTheme.THEME_LIGHT),
    Cover("red_car", R.string.cover_red_car, KeyboardTheme.THEME_BLACK),
    Cover("knitted", R.string.cover_knitted, KeyboardTheme.THEME_LIGHT),
    Cover("valentine", R.string.cover_valentine, KeyboardTheme.THEME_LIGHT),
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
                                    // copy the cover image to the background-image files (day/night, portrait/landscape)
                                    for (night in listOf(false, true)) for (landscape in listOf(false, true)) {
                                        val target = Settings.getCustomBackgroundFile(ctx, night, landscape)
                                        runCatching {
                                            ctx.assets.open("covers/${cover.id}.jpg").use { input ->
                                                target.outputStream().use { input.copyTo(it) }
                                            }
                                        }
                                    }
                                    prefs.edit {
                                        putString(Settings.PREF_THEME_COLORS, cover.theme)
                                        putString(Settings.PREF_THEME_COLORS_NIGHT, cover.theme)
                                        putString(PREF_APPLIED_COVER, cover.id)
                                    }
                                    Settings.clearCachedBackgroundImages()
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
                    prefs.edit {
                        putString(Settings.PREF_THEME_COLORS, Defaults.PREF_THEME_COLORS)
                        putString(Settings.PREF_THEME_COLORS_NIGHT, Defaults.PREF_THEME_COLORS_NIGHT)
                        remove(PREF_APPLIED_COVER)
                    }
                    Settings.clearCachedBackgroundImages()
                    applied = null
                }) { Text(stringResource(R.string.cover_remove)) }
                TextButton(onClick = onDismissRequest) { Text(stringResource(android.R.string.cancel)) }
            }
        }
    }
}
