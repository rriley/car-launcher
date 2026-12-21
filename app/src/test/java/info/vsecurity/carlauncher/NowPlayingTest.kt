package info.vsecurity.carlauncher

import info.vsecurity.carlauncher.NowPlaying.Choice
import info.vsecurity.carlauncher.NowPlaying.Session
import org.junit.Assert.assertEquals
import org.junit.Test

class NowPlayingTest {
    /** As on the head unit: the Bluetooth app leaves many dead sessions behind. */
    private val dead = List(20) { Session("com.tw.bt", playing = false, hasTitle = false) }

    /** Also from the unit's log: one Bluetooth session claims to play, without a title. */
    private val ghost = Session("com.tw.bt", playing = true, hasTitle = false)
    private val tlink = Session("com.zjinnova.zlink", playing = false, hasTitle = false)
    private val spotify = Session("com.spotify.music", playing = true, hasTitle = true)

    private fun choose(sessions: List<Session>, radioOn: Boolean = false, mirroring: Boolean = false) =
        NowPlaying.choose(sessions, radioOn, mirroring)

    @Test fun deadSessionsAreIgnored() = assertEquals(Choice.Nothing, choose(dead))

    @Test fun radioShowsOverDeadSessions() = assertEquals(Choice.Radio, choose(dead, radioOn = true))

    @Test fun playingSongWinsOverEverything() =
        assertEquals(Choice.App(21), choose(dead + tlink + spotify, radioOn = true, mirroring = true))

    /** The 0.4.0 bug: the untitled "playing" Bluetooth session hid Android Auto. */
    @Test fun mirroringWinsOverUntitledPlayingSession() =
        assertEquals(Choice.Mirroring(21, playing = true), choose(dead + ghost + tlink, mirroring = true))

    @Test fun pausedMirroringStillShows() =
        assertEquals(Choice.Mirroring(21, playing = false), choose(dead + ghost + tlink))

    @Test fun mirroringWinsOverPausedSong() = assertEquals(
        Choice.Mirroring(1, playing = true),
        choose(listOf(spotify.copy(playing = false), tlink), mirroring = true),
    )

    @Test fun untitledPlayingSessionWithoutMirroring() = assertEquals(Choice.App(20), choose(dead + ghost))

    @Test fun pausedSongIsKept() =
        assertEquals(Choice.App(20), choose(dead + spotify.copy(playing = false)))

    /** After a skip in Android Auto, the Bluetooth app shows the phone's new song. */
    private val phoneSong = Session("com.tw.bt", playing = true, hasTitle = true)

    @Test fun bluetoothSongDuringAndroidAutoIsControlledThroughTlink() {
        val sessions = dead + phoneSong + tlink
        val choice = choose(sessions, mirroring = true)
        assertEquals(Choice.App(20), choice)
        assertEquals(NowPlaying.Target.Keys(21), NowPlaying.target(choice, sessions))
    }

    @Test fun bluetoothAloneGoesThroughTheUnit() {
        val sessions = dead + phoneSong
        assertEquals(NowPlaying.Target.StockBluetooth, NowPlaying.target(choose(sessions), sessions))
    }

    @Test fun nothingChosenGetsSystemMediaKeys() =
        assertEquals(NowPlaying.Target.AnyApp, NowPlaying.target(Choice.Nothing, dead))

    @Test fun otherAppsGetCommands() {
        val sessions = dead + tlink + spotify
        assertEquals(NowPlaying.Target.Commands(21), NowPlaying.target(choose(sessions), sessions))
    }

    @Test fun pausedAndroidAutoGetsKeys() {
        val sessions = dead + ghost + tlink
        assertEquals(NowPlaying.Target.Keys(21), NowPlaying.target(choose(sessions), sessions))
    }
}
