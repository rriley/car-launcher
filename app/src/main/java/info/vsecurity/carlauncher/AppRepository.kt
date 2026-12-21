package info.vsecurity.carlauncher

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.text.Collator
import java.util.concurrent.Executors

data class AppEntry(val label: String, val component: ComponentName)

/** The list of launchable apps and their icons. All public methods are for the main thread. */
class AppRepository(private val context: Context) {
    /** Null until the first load finishes. */
    var apps: List<AppEntry>? = null
        private set

    private val pm = context.packageManager
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val listeners = mutableSetOf<() -> Unit>()
    private val iconSize = (96 * context.resources.displayMetrics.density).toInt().coerceIn(96, 192)
    private val icons = object : LruCache<ComponentName, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: ComponentName, value: Bitmap) = value.byteCount
    }

    fun start() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) = reload()
        }
        context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
        context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE)
            addAction(Intent.ACTION_LOCALE_CHANGED)
        })
        reload()
    }

    fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    private fun reload() {
        worker.execute {
            val loaded = query(Intent.CATEGORY_LAUNCHER)
                .filter { it.component.packageName != context.packageName }
            main.post {
                icons.evictAll()
                apps = loaded
                listeners.toList().forEach { it() }
            }
        }
    }

    /** Blocking. Every activity in [category], sorted by name. */
    fun query(category: String): List<AppEntry> {
        val collator = Collator.getInstance()
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0)
            .map {
                val info = it.activityInfo
                AppEntry(it.loadLabel(pm).toString(), ComponentName(info.packageName, info.name))
            }
            .distinctBy { it.component }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    /** Puts the app's icon in [view], loading it in the background when it is not cached. */
    fun loadIcon(component: ComponentName, view: ImageView) {
        view.tag = component
        val cached = icons.get(component)
        view.setImageBitmap(cached)
        if (cached != null) return
        worker.execute {
            val bitmap = try {
                render(component)
            } catch (_: Exception) {
                null // Uninstalled meanwhile, or a broken icon: leave it blank.
            }
            main.post {
                if (bitmap != null) {
                    icons.put(component, bitmap)
                    if (view.tag == component) view.setImageBitmap(bitmap)
                }
            }
        }
    }

    private fun render(component: ComponentName): Bitmap {
        val drawable = pm.getActivityIcon(component)
        val bitmap = Bitmap.createBitmap(iconSize, iconSize, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, iconSize, iconSize)
        drawable.draw(Canvas(bitmap))
        return bitmap
    }
}
