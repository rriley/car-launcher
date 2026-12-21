package info.vsecurity.carlauncher

import android.content.ComponentName
import android.content.Context

enum class Slot(val title: Int, val keywords: List<String>) {
    CARPLAY(
        R.string.tile_carplay,
        listOf("zlink", "tlink", "carplay", "autokit", "androidauto", "carlink"),
    ),
    RADIO(R.string.tile_radio, listOf("radio")),
    PHONE(R.string.tile_phone, listOf("btphone", "bluetooth")),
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
     * Fills tiles that were never assigned. The guess is saved, so installing another app with a
     * similar name later never changes what a tile opens.
     */
    fun assignDefaults(apps: List<AppEntry>) {
        val candidates = apps.map {
            TileMatcher.Candidate(it.label, it.component.packageName, it.component.className)
        }
        for (slot in Slot.entries) {
            if (assigned(slot) != null) continue
            TileMatcher.best(slot.keywords, candidates)?.let { assign(slot, apps[it].component) }
        }
    }
}
