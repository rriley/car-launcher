package info.vsecurity.carlauncher

import android.content.ComponentName
import android.content.Context

enum class Slot(val title: Int, val icon: Int, val keywords: List<String>) {
    CARPLAY(
        R.string.tile_carplay,
        R.drawable.ic_android_auto,
        listOf("zlink", "tlink", "carplay", "autokit", "androidauto", "carlink"),
    ),
    RADIO(R.string.tile_radio, R.drawable.ic_radio, listOf("radio")),
    PHONE(R.string.tile_phone, R.drawable.ic_bluetooth, listOf("btphone", "bluetooth")),
}

/** Which app each home screen tile opens. */
class Tiles(context: Context) {
    private val prefs = context.getSharedPreferences("tiles", Context.MODE_PRIVATE)

    fun assigned(slot: Slot): ComponentName? =
        prefs.getString(slot.name, null)?.let(ComponentName::unflattenFromString)

    fun assign(slot: Slot, component: ComponentName) {
        prefs.edit().putString(slot.name, component.flattenToString()).apply()
    }

    /**
     * True when [app] is the kind of app [slot] is meant for. The tile then shows our own name and
     * icon, which are clearer than the stock ones. An unrelated app keeps its own.
     */
    fun fits(slot: Slot, app: AppEntry) =
        TileMatcher.best(slot.keywords, listOf(app.candidate())) != null

    /**
     * Fills tiles that were never assigned. The guess is saved, so installing another app with a
     * similar name later never changes what a tile opens.
     */
    fun assignDefaults(apps: List<AppEntry>) {
        val candidates = apps.map { it.candidate() }
        for (slot in Slot.entries) {
            if (assigned(slot) != null) continue
            TileMatcher.best(slot.keywords, candidates)?.let { assign(slot, apps[it].component) }
        }
    }

    private fun AppEntry.candidate() =
        TileMatcher.Candidate(label, component.packageName, component.className)
}
