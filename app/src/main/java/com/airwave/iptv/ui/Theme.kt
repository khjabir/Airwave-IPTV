package com.airwave.iptv.ui

import com.airwave.iptv.data.UserStore
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.MutableState
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airwave.iptv.R

/**
 * Colours taken from a Kerala evening: backwater at night for the page,
 * the gold border of a kasavu mundu for whatever is selected, its cotton for text.
 */
object Palette {
    val Night = Color(0xFF0A1C1F)
    val Deep = Color(0xFF0E2528)
    val Reed = Color(0xFF17373A)
    val ReedHi = Color(0xFF22494C)
    val Kasavu = Color(0xFFE8BC5E)
    val Cotton = Color(0xFFF4EFE2)
    val Mist = Color(0xFFA6BBB7)
    val Dusk = Color(0xFF6F8A87)
    val Chethi = Color(0xFFE2553F)
    val Ink = Color(0xFF0A1C1F)
    val Hairline = Color(0x14FFFFFF)
}

private val Anek = FontFamily(
    Font(R.font.anek_regular, FontWeight.Normal),
    Font(R.font.anek_medium, FontWeight.Medium),
    Font(R.font.anek_semibold, FontWeight.SemiBold),
)
private val AnekWide = FontFamily(Font(R.font.anek_display, FontWeight.SemiBold))

object Type {
    val display = TextStyle(fontFamily = AnekWide, fontWeight = FontWeight.SemiBold, fontSize = 32.sp, lineHeight = 38.sp)
    val heading = TextStyle(fontFamily = AnekWide, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp)
    val title = TextStyle(fontFamily = Anek, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp)
    val body = TextStyle(fontFamily = Anek, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp)
    val label = TextStyle(fontFamily = Anek, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)
    val button = TextStyle(fontFamily = Anek, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
    val small = TextStyle(fontFamily = Anek, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp)
}

/** Sizes that differ between a sofa and a hand. */
@Immutable
class Dimens(
    val isTv: Boolean,
    /** Space kept clear at the screen edges. TVs can crop the outer few percent of the picture. */
    val edge: Dp,
    val top: Dp,
    val cardWidth: Dp,
    val cardGap: Dp,
    val rowGap: Dp,
    val tileWidth: Dp,
)

private val TvDimens = Dimens(isTv = true, edge = 48.dp, top = 27.dp, cardWidth = 156.dp, cardGap = 14.dp, rowGap = 22.dp, tileWidth = 168.dp)
private val PhoneDimens = Dimens(isTv = false, edge = 16.dp, top = 12.dp, cardWidth = 132.dp, cardGap = 10.dp, rowGap = 20.dp, tileWidth = 148.dp)

val LocalDimens = staticCompositionLocalOf { PhoneDimens }

/** Left inset of screen content. Smaller next to the TV side menu, which already keeps it off the edge. */
val LocalContentStart = staticCompositionLocalOf<Dp?> { null }

@Composable
fun contentStart(): Dp = LocalContentStart.current ?: LocalDimens.current.edge

/** Channels that did not play on this device lately; their cards are drawn dimmed. */
val LocalBroken = compositionLocalOf<Set<String>> { emptySet() }

/**
 * A screen that has something of its own to step back out of (a list of choices, arranging
 * favourites) puts the way out here; the main screen's Back uses it before its own.
 */
val LocalScreenBack = compositionLocalOf<MutableState<(() -> Unit)?>> { mutableStateOf(null) }

fun isTelevision(context: Context, configuration: Configuration): Boolean {
    val mode = configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
    return mode == Configuration.UI_MODE_TYPE_TELEVISION ||
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
}

@Composable
fun AirwaveTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val dimens = remember(configuration) { if (isTelevision(context, configuration)) TvDimens else PhoneDimens }
    val broken by UserStore.broken.collectAsState()
    CompositionLocalProvider(LocalDimens provides dimens, LocalBroken provides broken, content = content)
}
