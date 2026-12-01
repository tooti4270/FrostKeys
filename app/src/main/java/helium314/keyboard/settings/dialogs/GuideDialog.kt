// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.dialogs

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import helium314.keyboard.latin.R

private data class GuideSection(val image: String?, val titleRes: Int, val bodyRes: Int)

private val GUIDE_SECTIONS = listOf(
    GuideSection("keyboard", R.string.guide_s1_title, R.string.guide_s1_body),
    GuideSection(null, R.string.guide_s2_title, R.string.guide_s2_body),
    GuideSection("translate", R.string.guide_s3_title, R.string.guide_s3_body),
    GuideSection("covers", R.string.guide_s4_title, R.string.guide_s4_body),
    GuideSection("dialer", R.string.guide_s5_title, R.string.guide_s5_body),
    GuideSection(null, R.string.guide_s6_title, R.string.guide_s6_body),
    GuideSection(null, R.string.guide_s7_title, R.string.guide_s7_body),
    GuideSection(null, R.string.guide_s8_title, R.string.guide_s8_body),
    GuideSection(null, R.string.guide_s9_title, R.string.guide_s9_body),
    GuideSection(null, R.string.guide_s10_title, R.string.guide_s10_body),
    GuideSection(null, R.string.guide_s11_title, R.string.guide_s11_body),
    GuideSection(null, R.string.guide_s12_title, R.string.guide_s12_body),
    GuideSection(null, R.string.guide_s13_title, R.string.guide_s13_body),
    GuideSection(null, R.string.guide_s14_title, R.string.guide_s14_body),
    GuideSection(null, R.string.guide_s15_title, R.string.guide_s15_body),
    GuideSection(null, R.string.guide_s16_title, R.string.guide_s16_body),
    GuideSection(null, R.string.guide_s17_title, R.string.guide_s17_body),
    GuideSection(null, R.string.guide_s18_title, R.string.guide_s18_body),
    GuideSection(null, R.string.guide_s19_title, R.string.guide_s19_body),
    GuideSection(null, R.string.guide_s20_title, R.string.guide_s20_body),
)

/** A complete, very simple illustrated guide to every part of the app,
 *  written for first-time users (Ali's order, 2026-12-01). */
@Composable
fun GuideDialog(onDismissRequest: () -> Unit) {
    val ctx = LocalContext.current
    Dialog(onDismissRequest = onDismissRequest) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.guide_title), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    for (section in GUIDE_SECTIONS) {
                        if (section.image != null) {
                            val bitmap = remember(section.image) {
                                runCatching {
                                    ctx.assets.open("guide/${section.image}.jpg")
                                        .use { BitmapFactory.decodeStream(it) }
                                }.getOrNull()?.asImageBitmap()
                            }
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap,
                                    contentDescription = stringResource(section.titleRes),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(14.dp))
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                        Text(
                            stringResource(section.titleRes),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(section.bodyRes),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                }
                TextButton(onClick = onDismissRequest) {
                    Text(stringResource(android.R.string.ok))
                }
            }
        }
    }
}
