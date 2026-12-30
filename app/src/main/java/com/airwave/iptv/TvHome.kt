package com.airwave.iptv

import com.airwave.iptv.data.tr
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import androidx.tvprovider.media.tv.Channel as HomeRow
import androidx.tvprovider.media.tv.ChannelLogoUtils
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import com.airwave.iptv.data.Channel
import com.airwave.iptv.data.Repo
import com.airwave.iptv.data.UserStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * A "Favourites" row for Airwave on the Android TV home screen: one card per favourite, which
 * starts that channel. Kept in step with the favourites as they change.
 *
 * Which rows a home screen shows is the TV's decision. Classic Android TV shows an app's first
 * row once the viewer agrees; the newer Google TV home mostly ignores rows from apps.
 */
object TvHome {
    private const val ROW = "favourites"
    /** Home screens show a handful of cards; more only slows them down. */
    private const val MOST = 30
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @OptIn(FlowPreview::class)
    fun start(context: Context) {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !app.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return
        scope.launch {
            combine(Repo.state, UserStore.favourites) { state, ids -> state.catalog?.let { catalog -> ids.mapNotNull(catalog::channel) } }
                .filterNotNull().distinctUntilChanged().debounce(1500)
                .collect { favourites -> runCatching { publish(app, favourites) } }
        }
    }

    private fun publish(context: Context, favourites: List<Channel>) {
        val resolver = context.contentResolver
        val row = row(context) ?: return
        resolver.delete(TvContractCompat.buildPreviewProgramsUriForChannel(row), null, null)
        val cards = cards(row, favourites)
        if (cards.isNotEmpty()) resolver.bulkInsert(TvContractCompat.PreviewPrograms.CONTENT_URI, cards.toTypedArray())
    }

    /** The id of Airwave's row, made on first use. The TV may ask the viewer before showing it. */
    private fun row(context: Context): Long? {
        val resolver = context.contentResolver
        resolver.query(TvContractCompat.Channels.CONTENT_URI, arrayOf(BaseColumns._ID, TvContractCompat.Channels.COLUMN_INTERNAL_PROVIDER_ID), null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == ROW) return c.getLong(0)
        }
        val made = HomeRow.Builder()
            .setType(TvContractCompat.Channels.TYPE_PREVIEW)
            .setDisplayName(tr("Favourites"))
            .setAppLinkIntentUri(Asks.openUri)
            .setInternalProviderId(ROW)
            .build()
        val id = resolver.insert(TvContractCompat.Channels.CONTENT_URI, made.toContentValues())?.let(ContentUris::parseId) ?: return null
        BitmapFactory.decodeResource(context.resources, R.drawable.brand_mark)?.let { ChannelLogoUtils.storeChannelLogo(context, id, it) }
        TvContractCompat.requestChannelBrowsable(context, id)
        return id
    }

    /** One card per favourite, in the viewer's own order. */
    internal fun cards(row: Long, favourites: List<Channel>): List<ContentValues> = favourites.take(MOST).mapIndexed { i, c ->
        PreviewProgram.Builder()
            .setChannelId(row)
            .setType(TvContractCompat.PreviewPrograms.TYPE_CHANNEL)
            .setTitle(c.name)
            .setLive(true)
            .setIntentUri(Asks.watchUri(c.id))
            .setInternalProviderId(c.id)
            .setWeight(MOST - i)
            .apply {
                c.logo?.let { setPosterArtUri(Uri.parse(it)).setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9) }
            }
            .build().toContentValues()
    }
}
