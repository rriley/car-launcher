package info.vsecurity.carlauncher

import info.vsecurity.carlauncher.NowPlaying.Choice
import info.vsecurity.carlauncher.NowPlaying.Session
import info.vsecurity.carlauncher.NowPlaying.Target
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Sessions are listed the way Android lists them: newest first, so the stock Bluetooth app's
 * live session comes before the dead ones it leaves behind.
 */
class NowPlayingTest {
    /** As on the head unit: the Bluetooth app leaves many dead sessions behind. */
    private val dead = List(20) { Session("com.tw.bt", playing = false, hasTitle = false) }

    /** From the logs: a Bluetooth session that says it plays, without a title. */
    private val ghost = Session("com.tw.bt", playing = true, hasTitle = false)

    /** After a skip in Android Auto, the Bluetooth app shows the phone's new song. */
    private val phoneSong = Session("com.tw.bt", playing = true, hasTitle = true)
    private val tlink = Session("com.zjinnova.zlink", playing = false, hasTitle = false)
    private val spotify = Session("com.spotify.music", playing = true, hasTitle = true)

    private fun choose(sessions: List<Session>, radioOn: Boolean = false, mirroring: Boolean = false) =
        NowPlaying.choose(sessions, radioOn, mirroring)

    private fun target(sessions: List<Session>, mirroring: Boolean = false) =
        NowPlaying.target(choose(sessions, mirroring = mirroring), sessions)

    // What the card shows

    @Test fun deadSessionsAreIgnored() = assertEquals(Choice.Nothing, choose(dead))

    @Test fun radioShowsOverDeadSessions() = assertEquals(Choice.Radio, choose(dead, radioOn = true))

    @Test fun radioWinsWhileThePhoneStillStreams() =
        assertEquals(Choice.Radio, choose(listOf(phoneSong) + dead, radioOn = true))

    @Test fun playingSongWinsOverMirroring() =
        assertEquals(Choice.App(0), choose(listOf(spotify, tlink) + dead, mirroring = true))

    /** The 0.4.0 bug: the untitled "playing" Bluetooth session hid Android Auto. */
    @Test fun mirroringWinsOverUntitledPlayingSession() =
        assertEquals(Choice.Mirroring(1, playing = true), choose(listOf(ghost, tlink) + dead, mirroring = true))

    @Test fun pausedMirroringStillShows() =
        assertEquals(Choice.Mirroring(1, playing = false), choose(listOf(ghost, tlink) + dead))

    @Test fun mirroringWinsOverPausedSong() = assertEquals(
        Choice.Mirroring(1, playing = true),
        choose(listOf(spotify.copy(playing = false), tlink), mirroring = true),
    )

    @Test fun untitledPlayingSessionWithoutMirroring() =
        assertEquals(Choice.App(0), choose(listOf(ghost) + dead))

    @Test fun pausedSongIsKept() =
        assertEquals(Choice.App(0), choose(listOf(spotify.copy(playing = false)) + dead))

    /**
     * The 0.4.5 bug (log of 22.12): an old session frozen as playing. Android lists it above the
     * live one, because it plays; only the live one changes.
     */
    @Test fun frozenSessionsAreIgnored() {
        val livePaused = phoneSong.copy(playing = false, changed = 9_000)
        val sessions = listOf(phoneSong, livePaused) + dead
        assertEquals(Choice.App(1), choose(sessions))
        assertEquals(Choice.Radio, choose(sessions, radioOn = true))
    }

    @Test fun liveSessionIsTheLastChanged() = assertEquals(
        setOf(1, 2),
        NowPlaying.live(
            listOf(
                Session("a", playing = true, hasTitle = true, changed = 5),
                Session("a", playing = false, hasTitle = false, changed = 7),
                Session("b", playing = false, hasTitle = false),
            ),
        ),
    )

    @Test fun firstListedUntilOneChanges() = assertEquals(
        setOf(0),
        NowPlaying.live(listOf(phoneSong) + dead),
    )

    // Where the buttons go

    @Test fun bluetoothSongDuringAndroidAutoIsControlledThroughTlink() {
        val sessions = listOf(phoneSong, tlink) + dead
        assertEquals(Choice.App(0), choose(sessions, mirroring = true))
        assertEquals(Target.Keys(1), target(sessions, mirroring = true))
    }

    @Test fun bluetoothAloneGoesThroughTheUnit() =
        assertEquals(Target.StockBluetooth, target(listOf(phoneSong) + dead))

    @Test fun otherAppsGetCommands() =
        assertEquals(Target.Commands(1), target(listOf(tlink, spotify) + dead))

    @Test fun pausedAndroidAutoGetsKeys() =
        assertEquals(Target.Keys(1), target(listOf(ghost, tlink) + dead))

    @Test fun nothingChosenGetsSystemMediaKeys() =
        assertEquals(Target.AnyApp, NowPlaying.target(Choice.Nothing, dead))
}
