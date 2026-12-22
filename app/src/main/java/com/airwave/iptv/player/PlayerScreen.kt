package com.airwave.iptv.player

import android.graphics.Color as AndroidColor
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.UserStore
import com.airwave.iptv.ui.ChannelCard
import com.airwave.iptv.ui.KeepFocusAt
import com.airwave.iptv.ui.LocalDimens
import com.airwave.iptv.ui.LogoPlate
import com.airwave.iptv.ui.Palette
import com.airwave.iptv.ui.PillButton
import com.airwave.iptv.ui.RoundIconButton
import com.airwave.iptv.ui.Spinner
import com.airwave.iptv.ui.Txt
import com.airwave.iptv.ui.Type
import com.airwave.iptv.ui.cautionFor
import com.airwave.iptv.ui.describe
import com.airwave.iptv.ui.openYouTube
import com.airwave.iptv.ui.requestWhenReady
import kotlinx.coroutines.delay
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext

private const val BANNER_MS = 4_500L
private const val PANEL_MS = 9_000L

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(session: PlayerSession, onExit: () -> Unit) {
    val d = LocalDimens.current
    val context = LocalContext.current
    val favouriteIds by UserStore.favourites.collectAsStateWithLifecycle()
    val channel = session.channel
    val favourite = channel.id in favouriteIds
    val toggleFavourite = {
        val added = UserStore.toggleFavourite(session.channel.id)
        Toast.makeText(context, if (added) "Added to Favourites" else "Removed from Favourites", Toast.LENGTH_SHORT).show()
        session.touch()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    setShutterBackgroundColor(AndroidColor.BLACK)
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                }
            },
            update = { view ->
                if (view.player !== session.player) view.player = session.player
                view.resizeMode = if (session.fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
            },
            modifier = Modifier.fillMaxSize(),
        )

        // A tap anywhere on the picture brings the controls up or puts them away.
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { session.togglePanel() } })

        if (session.status == Status.Playing && !session.hasPicture) SoundOnly(channel, Modifier.align(Alignment.Center))
        if (session.status == Status.Loading) Spinner(Modifier.align(Alignment.Center), size = 44.dp)
        if (session.status == Status.Failed && !session.panelVisible) {
            Failed(channel, canZap = session.queue.size > 1, onRetry = session::retry, onNext = { session.zap(1) }, modifier = Modifier.align(Alignment.Center))
        }

        AnimatedVisibility(session.bannerVisible && !session.panelVisible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomStart)) {
            Box(Modifier.fillMaxWidth().background(Scrim).windowInsetsPadding(WindowInsets.displayCutout).padding(start = d.edge, end = d.edge, top = 70.dp, bottom = if (d.isTv) 34.dp else 22.dp)) {
                NowPlaying(channel, session.index, session.queue.size)
            }
        }

        AnimatedVisibility(session.panelVisible, enter = fadeIn(), exit = fadeOut()) {
            Panel(session, favourite, toggleFavourite, onExit)
        }
    }

    BackHandler(enabled = session.panelVisible) { session.hidePanel() }
    LaunchedEffect(session.index, session.bannerVisible) {
        if (session.bannerVisible) { delay(BANNER_MS); session.hideBanner() }
    }
    LaunchedEffect(session.panelVisible, session.activity) {
        if (session.panelVisible) { delay(PANEL_MS); session.hidePanel() }
    }
}

private val Scrim = Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6061214)))

@Composable
private fun NowPlaying(channel: Channel, index: Int, total: Int, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        LogoPlate(channel, Modifier.size(width = 112.dp, height = 63.dp).clip(RoundedCornerShape(10.dp)))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Txt(channel.name, style = Type.heading, maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for (part in describe(channel)) Txt(part, color = Palette.Mist, maxLines = 1)
                if (total > 1) Txt("${index + 1} of $total", color = Palette.Dusk, maxLines = 1)
            }
        }
    }
}

/** Channel details, the actions, and the list being zapped through. */
@Composable
private fun Panel(session: PlayerSession, favourite: Boolean, onFavourite: () -> Unit, onExit: () -> Unit) {
    val d = LocalDimens.current
    val context = LocalContext.current
    val current = remember { FocusRequester() }
    val strip = rememberLazyListState(initialFirstVisibleItemIndex = (session.index - 1).coerceAtLeast(0))
    val favouriteIds by UserStore.favourites.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
        if (!d.isTv) {
            RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onExit, Modifier.windowInsetsPadding(WindowInsets.displayCutout).padding(16.dp))
        }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Scrim).windowInsetsPadding(WindowInsets.displayCutout)
                .padding(top = 90.dp, bottom = if (d.isTv) 27.dp else 14.dp),
        ) {
            Row(Modifier.padding(horizontal = d.edge).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                NowPlaying(session.channel, session.index, session.queue.size, Modifier.weight(1f))
                Spacer(Modifier.width(16.dp))
                Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!d.isTv && session.queue.size > 1) {
                        RoundIconButton(Icons.Filled.KeyboardArrowUp, "Previous channel", { session.zap(-1) })
                        RoundIconButton(Icons.Filled.KeyboardArrowDown, "Next channel", { session.zap(1) })
                    }
                    session.channel.youtube?.let { url ->
                        key("youtube") { PillButton(if (d.isTv) "Watch on YouTube" else "YouTube", onClick = { openYouTube(context, url) }, icon = Icons.Filled.PlayArrow) }
                    }
                    if (d.isTv) {
                        key("favourite") {
                            PillButton(
                                if (favourite) "In Favourites" else "Add to Favourites",
                                onClick = onFavourite,
                                icon = if (favourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                iconTint = if (favourite) Palette.Chethi else null,
                            )
                        }
                    } else {
                        RoundIconButton(
                            if (favourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            if (favourite) "Remove from Favourites" else "Add to Favourites",
                            onFavourite,
                            tint = if (favourite) Palette.Chethi else Palette.Cotton,
                        )
                    }
                    key("fill") {
                        PillButton(
                            (if (d.isTv) "Fill screen: " else "Fill: ") + (if (session.fill) "on" else "off"),
                            onClick = { session.fill = !session.fill; session.touch() },
                        )
                    }
                }
            }
            cautionFor(session.channel)?.let {
                Txt(it, color = Palette.Kasavu, modifier = Modifier.padding(start = d.edge, top = 6.dp))
            }
            Spacer(Modifier.height(if (d.isTv) 20.dp else 12.dp))
            KeepFocusAt(lead = d.edge) {
                LazyRow(
                    state = strip,
                    modifier = Modifier.fillMaxWidth().focusGroup(),
                    contentPadding = PaddingValues(horizontal = d.edge, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(d.cardGap),
                ) {
                    itemsIndexed(session.queue, key = { i, c -> "$i:${c.id}" }, contentType = { _, _ -> "card" }) { i, channel ->
                        ChannelCard(
                            channel = channel,
                            favourite = channel.id in favouriteIds,
                            nowPlaying = i == session.index,
                            onClick = { session.select(i); session.hidePanel() },
                            onLongClick = { UserStore.toggleFavourite(channel.id); session.touch() },
                            onFocus = session::touch,
                            modifier = Modifier.width(if (d.isTv) 132.dp else 116.dp).then(if (i == session.index) Modifier.focusRequester(current) else Modifier),
                        )
                    }
                }
            }
            if (d.isTv) {
                Txt("Up and Down change channel without opening this list", style = Type.small, color = Palette.Dusk, modifier = Modifier.padding(start = d.edge, top = 6.dp))
            }
        }
    }
    if (d.isTv) LaunchedEffect(Unit) { current.requestWhenReady() }
}

@Composable
private fun Failed(channel: Channel, canZap: Boolean, onRetry: () -> Unit, onNext: () -> Unit, modifier: Modifier = Modifier) {
    val d = LocalDimens.current
    val context = LocalContext.current
    val next = remember { FocusRequester() }
    Column(
        modifier.widthIn(max = 500.dp).clip(RoundedCornerShape(16.dp)).background(Palette.Deep).padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Txt("${channel.name} isn't answering", style = Type.title, maxLines = 2)
        Spacer(Modifier.height(6.dp))
        Txt(
            (if (channel.geoBlocked) "This stream is limited to viewers in its home country, or its broadcaster has taken it offline for now."
            else "The broadcaster's stream is offline or busy right now. It often comes back later.") +
                (if (channel.youtube != null) " Its official stream is also on YouTube." else ""),
            color = Palette.Mist,
        )
        Spacer(Modifier.height(18.dp))
        Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            key("retry") { PillButton("Try again", onClick = onRetry, icon = Icons.Filled.Refresh, modifier = if (canZap) Modifier else Modifier.focusRequester(next)) }
            if (canZap) key("next") { PillButton("Next channel", onClick = onNext, modifier = Modifier.focusRequester(next)) }
            channel.youtube?.let { url -> key("youtube") { PillButton("YouTube", onClick = { openYouTube(context, url) }, icon = Icons.Filled.PlayArrow) } }
        }
    }
    if (d.isTv) LaunchedEffect(channel.id) { next.requestWhenReady() }
}

/** Radio-style streams have no picture; show what is playing instead of a black screen. */
@Composable
private fun SoundOnly(channel: Channel, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        LogoPlate(channel, Modifier.size(width = 240.dp, height = 135.dp).clip(RoundedCornerShape(14.dp)))
        Spacer(Modifier.height(14.dp))
        Txt(channel.name, style = Type.heading, maxLines = 1)
        Txt("Sound only", color = Palette.Mist)
    }
}
