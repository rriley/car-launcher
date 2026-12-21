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

    /** The phone mirroring app's session. Tlink5 only has one while a phone is connected. */
    fun mirroring(sessions: List<Session>): Int? =
        sessions.indexOfFirst { it.packageName == MIRRORING_PACKAGE }.takeIf { it >= 0 }

    const val STOCK_BLUETOOTH_PACKAGE = "com.tw.bt"
    const val MIRRORING_PACKAGE = "com.zjinnova.zlink"
}
