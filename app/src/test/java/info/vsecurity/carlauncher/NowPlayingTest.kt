package info.vsecurity.carlauncher

import info.vsecurity.carlauncher.NowPlaying.Choice
import info.vsecurity.carlauncher.NowPlaying.Session
import org.junit.Assert.assertEquals
import org.junit.Test

class NowPlayingTest {
    /** As on the head unit: the Bluetooth app leaves many dead sessions behind. */
    private val dead = List(20) { Session("com.tw.bt", playing = false, hasTitle = false) }
    private val tlink = Session("com.zjinnova.zlink", playing = false, hasTitle = false)
    private val spotify = Session("com.spotify.music", playing = true, hasTitle = true)

    private fun choose(sessions: List<Session>, radioOn: Boolean = false, music: Boolean = false) =
        NowPlaying.choose(sessions, radioOn, music)

    @Test fun deadSessionsAreIgnored() = assertEquals(Choice.Nothing, choose(dead))

    @Test fun radioShowsOverDeadSessions() = assertEquals(Choice.Radio, choose(dead, radioOn = true))

    @Test fun playingSongWinsOverEverything() =
        assertEquals(Choice.App(21), choose(dead + tlink + spotify, radioOn = true, music = true))

    @Test fun mirroringNeedsSound() {
        assertEquals(Choice.Mirroring(20), choose(dead + tlink, music = true))
        assertEquals(Choice.Nothing, choose(dead + tlink))
    }

    @Test fun mirroringSoundWinsOverPausedSong() =
        assertEquals(Choice.Mirroring(1), choose(listOf(spotify.copy(playing = false), tlink), music = true))

    @Test fun pausedSongIsKept() =
        assertEquals(Choice.App(20), choose(dead + spotify.copy(playing = false)))
}
