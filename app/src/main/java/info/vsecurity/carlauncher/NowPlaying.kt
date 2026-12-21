package info.vsecurity.carlauncher

/** Decides what the media card is about. Pure Kotlin so it can be unit tested. */
object NowPlaying {
    /**
     * One media session, in the order Android lists them. [changed] is when it was last seen to
     * change (elapsed-realtime ms), or 0 if it has not been since the launcher started.
     */
    data class Session(
        val packageName: String,
        val playing: Boolean,
        val hasTitle: Boolean,
        val changed: Long = 0,
    )

    sealed interface Choice {
        /** Index into the sessions. */
        data class App(val index: Int) : Choice
        data object Radio : Choice

        /** Phone mirroring, which never says what is playing. */
        data class Mirroring(val index: Int, val playing: Boolean) : Choice
        data object Nothing : Choice
    }

    /**
     * The stock Bluetooth app leaves dead sessions behind, some frozen as "playing" with a song.
     * Of each app's sessions only the live one counts (see [live]).
     *
     * The radio comes first: the head unit plays one source at a time, and while it plays the
     * radio the phone may still be streaming to the Bluetooth app, which then says "playing".
     * [mirroringPlaying] is whether the mirroring app's sound is on.
     */
    fun choose(sessions: List<Session>, radioOn: Boolean, mirroringPlaying: Boolean): Choice {
        val live = live(sessions)
        fun find(test: (Session) -> Boolean) =
            sessions.indices.firstOrNull { it in live && test(sessions[it]) }

        if (radioOn) return Choice.Radio
        find { it.playing && it.hasTitle }?.let { return Choice.App(it) }
        mirroring(sessions)?.let { return Choice.Mirroring(it, mirroringPlaying) }
        find { it.playing }?.let { return Choice.App(it) }
        find { it.hasTitle }?.let { return Choice.App(it) }
        return Choice.Nothing
    }

    /** Where the play, skip and back buttons go. */
    sealed interface Target {
        /** Android's standard commands to one session. */
        data class Commands(val index: Int) : Target

        /** Media keys to one session, as a steering wheel button would send them. */
        data class Keys(val index: Int) : Target

        /** Media keys to whichever app Android picks, usually the last one that played. */
        data object AnyApp : Target

        /** The stock Bluetooth app, through the unit's own channel ([BluetoothLink]). */
        data object StockBluetooth : Target
    }

    fun target(choice: Choice, sessions: List<Session>): Target {
        val mirroring = mirroring(sessions)
        return when (choice) {
            is Choice.Mirroring -> Target.Keys(choice.index)
            // The stock Bluetooth app ignores Android's commands. While Android Auto is connected
            // it shows the phone's song, but only Tlink5 can control the phone.
            is Choice.App -> when {
                sessions[choice.index].packageName != STOCK_BLUETOOTH_PACKAGE ->
                    Target.Commands(choice.index)
                mirroring != null -> Target.Keys(mirroring)
                // It ignores media keys too (22.12): its key handler is off on this firmware.
                else -> Target.StockBluetooth
            }
            Choice.Radio, Choice.Nothing -> mirroring?.let { Target.Keys(it) } ?: Target.AnyApp
        }
    }

    /**
     * Index of each app's live session: the one that changed last. Until one has been seen to
     * change, the first that Android lists, which puts playing ones on top.
     */
    fun live(sessions: List<Session>): Set<Int> =
        sessions.indices.groupBy { sessions[it].packageName }
            .values.map { group ->
                group.reduce { best, next -> if (sessions[next].changed > sessions[best].changed) next else best }
            }
            .toSet()

    /** The phone mirroring app's session. Tlink5 only has one while a phone is connected. */
    fun mirroring(sessions: List<Session>): Int? =
        sessions.indexOfFirst { it.packageName == MIRRORING_PACKAGE }.takeIf { it >= 0 }

    const val STOCK_BLUETOOTH_PACKAGE = "com.tw.bt"
    const val MIRRORING_PACKAGE = "com.zjinnova.zlink"
}
