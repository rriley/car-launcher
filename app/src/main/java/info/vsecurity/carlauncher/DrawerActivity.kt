package info.vsecurity.carlauncher

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.TextView

/** Every installed app. With [EXTRA_SLOT] it picks the app for a home screen tile instead. */
class DrawerActivity : CarActivity() {
    private val app get() = application as LauncherApp
    private val appsListener: () -> Unit = { showApps() }
    private val adapter = AppsAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_drawer)
        val slot = intent.getStringExtra(EXTRA_SLOT)?.let(Slot::valueOf)

        val diagnostics = findViewById<View>(R.id.drawer_diagnostics)
        val updates = findViewById<View>(R.id.drawer_updates)
        if (slot != null) {
            findViewById<TextView>(R.id.drawer_title).text =
                getString(R.string.choose_for, getString(slot.title))
            diagnostics.visibility = View.GONE
            updates.visibility = View.GONE
        }
        diagnostics.setOnClickListener {
            startActivity(Intent(this, DiagnosticsActivity::class.java))
        }
        updates.setOnClickListener {
            startActivity(Intent(this, UpdateActivity::class.java))
        }
        findViewById<View>(R.id.drawer_back).setOnClickListener { finish() }

        val grid = findViewById<GridView>(R.id.drawer_grid)
        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, position, _ ->
            val entry = adapter.items[position]
            if (slot != null) {
                app.tiles.assign(slot, entry.component)
            } else {
                launchApp(entry.component, entry.label)
            }
            finish()
        }
    }

    override fun onStart() {
        super.onStart()
        app.apps.addListener(appsListener)
        showApps()
    }

    override fun onStop() {
        app.apps.removeListener(appsListener)
        super.onStop()
    }

    private fun showApps() {
        adapter.items = app.apps.apps.orEmpty()
        adapter.notifyDataSetChanged()
    }

    private inner class AppsAdapter : BaseAdapter() {
        var items = emptyList<AppEntry>()

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.item_app, parent, false)
            val entry = items[position]
            view.findViewById<TextView>(R.id.app_label).text = entry.label
            app.apps.loadIcon(entry.component, view.findViewById(R.id.app_icon))
            return view
        }
    }

    companion object {
        const val EXTRA_SLOT = "slot"
    }
}
