package com.airwave.iptv

import android.app.Application
import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.tvprovider.media.tv.TvContractCompat
import com.airwave.iptv.data.Updates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What reaches the app from outside it: new versions, the TV's home screen, spoken requests. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class OutsideTest {

    @Test fun `version numbers compare as numbers`() {
        assertTrue(Updates.isNewer("1.10", "1.9"))
        assertTrue(Updates.isNewer("2.0", "1.12.3"))
        assertTrue(Updates.isNewer("1.3.1", "1.3"))
        assertFalse(Updates.isNewer("1.3", "1.3"))
        assertFalse(Updates.isNewer("1.3", "1.3.0"))
        assertFalse(Updates.isNewer("1.2", "1.3"))
    }

    @Test fun `the newest APK in the project folder is the one offered`() {
        val listing = """[
          {"name":"README.md","size":9000,"type":"file","download_url":"https://raw.githubusercontent.com/o/r/main/README.md"},
          {"name":"AirwaveIPTV-1.2.apk","size":3132688,"type":"file","download_url":"https://raw.githubusercontent.com/o/r/main/AirwaveIPTV-1.2.apk"},
          {"name":"AirwaveIPTV-1.10.apk","size":4100000,"type":"file","download_url":"https://raw.githubusercontent.com/o/r/main/AirwaveIPTV-1.10.apk"},
          {"name":"AirwaveIPTV-1.9.apk","size":4000000,"type":"file","download_url":"https://raw.githubusercontent.com/o/r/main/AirwaveIPTV-1.9.apk"},
          {"name":"AirwaveIPTV-9.9.apk","size":1,"type":"file","download_url":"http://plain.example/AirwaveIPTV-9.9.apk"},
          {"name":"AirwaveIPTV-latest.apk","size":1,"type":"file","download_url":"https://raw.githubusercontent.com/o/r/main/AirwaveIPTV-latest.apk"},
          {"name":"app","size":0,"type":"dir","download_url":null}
        ]"""
        val found = Updates.newestInListing(listing)!!
        assertEquals("1.10", found.version)
        assertEquals("https://raw.githubusercontent.com/o/r/main/AirwaveIPTV-1.10.apk", found.url)
        assertEquals(4_100_000L, found.bytes)
        assertNull("a folder without builds offers nothing", Updates.newestInListing("""[{"name":"README.md","download_url":"https://x.example/README.md"}]"""))
    }

    @Test fun `a GitHub release with an APK attached counts too`() {
        val release = """{"tag_name":"v1.4","assets":[
          {"name":"notes.txt","browser_download_url":"https://github.com/o/r/releases/download/v1.4/notes.txt","size":10},
          {"name":"airwave.apk","browser_download_url":"https://github.com/o/r/releases/download/v1.4/airwave.apk","size":4200000}]}"""
        val found = Updates.newestInRelease(release)!!
        assertEquals("the tag gives the version when the file name doesn't", "1.4", found.version)
        assertEquals(4_200_000L, found.bytes)
        assertNull(Updates.newestInRelease("""{"tag_name":"v1.4","assets":[]}"""))
        assertNull(Updates.newestInRelease("""{"message":"Not Found"}"""))
    }

    @Test fun `requests from outside are read from their intents`() {
        assertEquals(Ask.Watch("Asianet.in@HD"), Asks.read(Intent(Intent.ACTION_VIEW, Asks.watchUri("Asianet.in@HD"))))
        assertEquals("ids with awkward characters survive the trip", Ask.Watch("A B/C.in@SD"), Asks.read(Intent(Intent.ACTION_VIEW, Asks.watchUri("A B/C.in@SD"))))
        assertNull("opening the app from its row asks for nothing", Asks.read(Intent(Intent.ACTION_VIEW, Asks.openUri)))
        assertNull(Asks.read(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org/watch/x"))))
        assertEquals(Ask.Find("asianet news"), Asks.read(Intent(Asks.PLAY_FROM_SEARCH).putExtra(SearchManager.QUERY, "asianet news")))
        assertNull(Asks.read(Intent(Asks.PLAY_FROM_SEARCH)))
        assertNull(Asks.read(Intent(Intent.ACTION_MAIN)))
    }

    @Test fun `spoken requests lose their command words`() {
        assertEquals("asianet news", spokenName("Play Asianet News on Airwave"))
        assertEquals("sun tv", spokenName("watch Sun TV please"))
        assertEquals("9xm", spokenName("Switch to the 9XM channel."))
        assertEquals("manorama news", spokenName("Manorama News"))
        assertEquals("a name that starts with a command word is kept whole when nothing follows", "play", spokenName("play"))
    }

    @Test fun `a spoken name plays only when one channel clearly fits`() {
        val catalog = TestData.catalog()
        val sun = catalog.spoken("sun tv")!!
        assertEquals("Sun TV", sun.first[sun.second].name)
        val one = catalog.spoken("mazhavil")!!
        assertEquals("the only match", "Mazhavil Manorama HD", one.first[one.second].name)
        assertNull("several fit: Search shows them", catalog.spoken("news"))
        assertNull(catalog.spoken("no such channel"))
        assertNull("adult channels are not reachable by voice", catalog.spoken("night owl"))
    }

    @Test fun `the TV home row carries one card per favourite, in order, each opening its channel`() {
        val favourites = TestData.catalog().channels.take(3)
        val cards = TvHome.cards(7L, favourites)
        assertEquals(3, cards.size)
        assertEquals(favourites.map { it.name }, cards.map { it.getAsString(TvContractCompat.PreviewPrograms.COLUMN_TITLE) })
        assertEquals(favourites.map { Asks.watchUri(it.id).toString() }, cards.map { it.getAsString(TvContractCompat.PreviewPrograms.COLUMN_INTENT_URI) })
        assertTrue(cards.all { it.getAsLong(TvContractCompat.PreviewPrograms.COLUMN_CHANNEL_ID) == 7L })
        val weights = cards.map { it.getAsInteger(TvContractCompat.PreviewPrograms.COLUMN_WEIGHT) }
        assertEquals("the first favourite is the first card", weights.sortedDescending(), weights)
        assertNotNull(Asks.read(Intent(Intent.ACTION_VIEW, Uri.parse(cards[0].getAsString(TvContractCompat.PreviewPrograms.COLUMN_INTENT_URI)))))
        assertEquals("a long list is cut to what a home screen shows", 30, TvHome.cards(7L, List(80) { favourites[0] }).size)
    }
}
