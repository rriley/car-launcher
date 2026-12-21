package info.vsecurity.carlauncher

/** Decides what the media card is about. Pure Kotlin so it can be unit tested. */
object NowPlaying {
    data class Session(val packageName: String, val playing: Boolean, val hasTitle: Boolean)

    sealed interface Choice {
        /** Index into the sessions. */
        data class App(val index: Int) : Choice
        data object Radio : Choice

        /** Phone mirroring that is playing without telling Android what. */
        data class Mirroring(val index: Int) : Choice
        data object Nothing : Choice
    }

    /**
     * Stock apps leave dead sessions with empty song info behind, so a session only counts when
     * it is playing or has a title.
     */
    fun choose(sessions: List<Session>, radioOn: Boolean, musicActive: Boolean): Choice {
        fun find(test: (Session) -> Boolean) = sessions.indexOfFirst(test).takeIf { it >= 0 }

        find { it.playing && it.hasTitle }?.let { return Choice.App(it) }
        if (radioOn) return Choice.Radio
        find { it.playing }?.let { return Choice.App(it) }
        if (musicActive) mirroring(sessions)?.let { return Choice.Mirroring(it) }
        find { it.hasTitle }?.let { return Choice.App(it) }
        return Choice.Nothing
    }

    /** The phone mirroring app's session. Tlink5 only has one while a phone is connected. */
    fun mirroring(sessions: List<Session>): Int? =
        sessions.indexOfFirst { it.packageName == MIRRORING_PACKAGE }.takeIf { it >= 0 }

    const val MIRRORING_PACKAGE = "com.zjinnova.zlink"
}
