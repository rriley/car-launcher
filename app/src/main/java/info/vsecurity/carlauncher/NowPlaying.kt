package info.vsecurity.carlauncher

/** Decides what the media card is about. Pure Kotlin so it can be unit tested. */
object NowPlaying {
    data class Session(val packageName: String, val playing: Boolean, val hasTitle: Boolean)

    sealed interface Choice {
        /** Index into the sessions. */
        data class App(val index: Int) : Choice
        data object Radio : Choice

        /** Phone mirroring, which never says what is playing. */
        data class Mirroring(val index: Int, val playing: Boolean) : Choice
        data object Nothing : Choice
    }

    /**
     * Stock apps leave dead sessions behind: the Bluetooth app keeps some without song info, one
     * of them even marked as playing. So while a phone is mirrored, only a session with a title
     * can win over it. [mirroringPlaying] is whether the mirroring app's sound is on.
     */
    fun choose(sessions: List<Session>, radioOn: Boolean, mirroringPlaying: Boolean): Choice {
        fun find(test: (Session) -> Boolean) = sessions.indexOfFirst(test).takeIf { it >= 0 }

        find { it.playing && it.hasTitle }?.let { return Choice.App(it) }
        if (radioOn) return Choice.Radio
        mirroring(sessions)?.let { return Choice.Mirroring(it, mirroringPlaying) }
        find { it.playing }?.let { return Choice.App(it) }
        find { it.hasTitle }?.let { return Choice.App(it) }
        return Choice.Nothing
    }

    /** The phone mirroring app's session. Tlink5 only has one while a phone is connected. */
    fun mirroring(sessions: List<Session>): Int? =
        sessions.indexOfFirst { it.packageName == MIRRORING_PACKAGE }.takeIf { it >= 0 }

    const val MIRRORING_PACKAGE = "com.zjinnova.zlink"
}
