package info.vsecurity.carlauncher

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.TextView
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Shows what this head unit really is and has installed. It stands in for ADB. */
class DiagnosticsActivity : Activity() {
    private class Row(val label: String, val detail: String, val open: (() -> Unit)? = null)

    private var rows = emptyList<Row>()
    private val adapter = RowsAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_diagnostics)
        val list = findViewById<ListView>(R.id.diag_list)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ -> rows[position].open?.invoke() }

        findViewById<View>(R.id.diag_back).setOnClickListener { finish() }
        findViewById<View>(R.id.diag_save).setOnClickListener { save() }
        findViewById<View>(R.id.diag_save_apps).setOnClickListener { saveStockApps() }
        findViewById<View>(R.id.diag_home).setOnClickListener { chooseHome() }
        findViewById<View>(R.id.diag_notifications).setOnClickListener { openNotificationAccess() }
        findViewById<View>(R.id.diag_startup).setOnClickListener {
            openFirst(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), Intent(Settings.ACTION_SETTINGS),
            )
        }
        findViewById<View>(R.id.diag_location).setOnClickListener { openLocationSettings() }
    }

    override fun onStart() {
        super.onStart()
        if (rows.isEmpty()) show(listOf(Row(getString(R.string.loading), "")))
        thread {
            val loaded = deviceRows() + appRows()
            runOnUiThread { show(loaded) }
        }
    }

    private fun show(new: List<Row>) {
        rows = new
        adapter.notifyDataSetChanged()
    }

    private fun deviceRows(): List<Row> {
        val metrics = resources.displayMetrics
        val memory = ActivityManager.MemoryInfo()
        val activityManager = getSystemService(ActivityManager::class.java)
        activityManager.getMemoryInfo(memory)
        val location = getSystemService(LocationManager::class.java)
        val listener = ComponentName(this, MediaListenerService::class.java)
        val fineLocation = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val mb = 1024 * 1024
        return listOf(
            Row("Car Launcher", packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()),
            Row("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"),
            Row(
                "Device",
                "${Build.MANUFACTURER} ${Build.MODEL} / ${Build.DEVICE} / board ${Build.BOARD} / " +
                    "hardware ${Build.HARDWARE} / ${Build.SUPPORTED_ABIS.joinToString()}",
            ),
            Row("Build", Build.DISPLAY),
            Row(
                "Screen",
                "${metrics.widthPixels}x${metrics.heightPixels} usable, ${metrics.densityDpi} dpi",
            ),
            Row(
                "Memory",
                "${memory.availMem / mb} MB free of ${memory.totalMem / mb} MB, " +
                    "low-RAM device: ${activityManager.isLowRamDevice}",
            ),
            Row(
                "GPS",
                "receiver: ${LocationManager.GPS_PROVIDER in location.allProviders}, " +
                    "on: ${location.isProviderEnabled(LocationManager.GPS_PROVIDER)}, " +
                    "allowed: $fineLocation",
            ),
            Row(
                "Notification access",
                getSystemService(NotificationManager::class.java)
                    .isNotificationListenerAccessGranted(listener).toString(),
            ),
            Row("Car Launcher is the Home app", isDefaultHome().toString()),
            Row("Tiles", tilesText()),
            Row("Open at start-up", StartupService.isEnabled(this).toString()),
            Row("Apps with media controls", mediaText(listener)),
            Row("Sound", soundText()),
            Row("Radio", (application as LauncherApp).radioReport),
            Row("Volume", (application as LauncherApp).volumeReport),
            Row("Stock app notifications", MediaListenerService.describeStockApps()),
        ) + (application as LauncherApp).events.lines().map { Row("[Event]", it) }
    }

    private fun appRows(): List<Row> {
        val repository = (application as LauncherApp).apps
        val launchable = repository.query(Intent.CATEGORY_LAUNCHER)
        val homes = repository.query(Intent.CATEGORY_HOME)
        val listed = (launchable + homes).map { it.component.packageName }.toSet()
        // Stock car apps are sometimes hidden from launchers, so list the remaining packages too.
        val others = packageManager.getInstalledPackages(0)
            .map { it.packageName }
            .filter { it !in listed }
            .sorted()

        fun row(prefix: String, entry: AppEntry, category: String) =
            Row(prefix + entry.label, entry.component.flattenToString()) {
                launchApp(entry.component, entry.label, category)
            }
        return homes.map { row("[Home app] ", it, Intent.CATEGORY_HOME) } +
            launchable.map { row("", it, Intent.CATEGORY_LAUNCHER) } +
            others.map { Row("[No icon]", it) }
    }

    private fun save() {
        val text = rows.joinToString("\n", postfix = "\n") { "${it.label}\t${it.detail}" }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val name = "car-launcher-$stamp.txt"
        try {
            toast(getString(R.string.saved_to, write(name, text)))
        } catch (e: Exception) { // Firmware without a working media store throws many kinds.
            toast(getString(R.string.save_failed, e.message ?: e.javaClass.simpleName))
        }
    }

    /**
     * Copies the stock Bluetooth app and the system services it may use to Downloads, so their
     * code can be studied on a computer: nothing documents how to control the Bluetooth app.
     */
    private fun saveStockApps() {
        toast(getString(R.string.saving))
        thread {
            val saved = STOCK_APPS.mapNotNull { name ->
                try {
                    val info = packageManager.getApplicationInfo(name, 0)
                    val files = listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()
                    files.forEachIndexed { i, path ->
                        val suffix = if (i == 0) "" else "-split$i"
                        write("$name$suffix.apk", "application/octet-stream") { out ->
                            File(path).inputStream().use { it.copyTo(out) }
                        }
                    }
                    name
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                } catch (e: Exception) {
                    "$name failed (${e.message ?: e.javaClass.simpleName})"
                }
            }
            runOnUiThread { toast(getString(R.string.saved_to, saved.joinToString())) }
        }
    }

    private fun write(name: String, text: String): String =
        write(name, "text/plain") { it.write(text.toByteArray()) }

    /** Returns where the file went, for the message. */
    private fun write(name: String, type: String, body: (java.io.OutputStream) -> Unit): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = getExternalFilesDir(null) ?: throw IOException("no storage")
            return File(dir, name).apply { outputStream().use(body) }.path
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, type)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("no Downloads folder")
        val stream = contentResolver.openOutputStream(uri) ?: throw IOException("cannot write")
        stream.use(body)
        return "${Environment.DIRECTORY_DOWNLOADS}/$name"
    }

    /** Asks with Android's own "make this your Home app?" dialog, or else opens the setting. */
    private fun chooseHome() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !isDefaultHome()) {
            val roles = getSystemService(RoleManager::class.java)
            if (roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
                try {
                    // Must be "ForResult": the dialog closes itself if it can't tell who asked.
                    @Suppress("DEPRECATION")
                    startActivityForResult(
                        roles.createRequestRoleIntent(RoleManager.ROLE_HOME), REQUEST_HOME,
                    )
                    return
                } catch (_: ActivityNotFoundException) {
                    // Firmware without the dialog.
                }
            }
        }
        openHomeSettings()
    }

    private fun openHomeSettings() = openFirst(
        Intent(Settings.ACTION_HOME_SETTINGS),
        Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        // Also reached without a dialog, once "Don't ask again" was ticked.
        if (requestCode == REQUEST_HOME && resultCode != RESULT_OK) openHomeSettings()
    }

    private fun tilesText(): String {
        val tiles = (application as LauncherApp).tiles
        return Slot.entries.joinToString { "${it.name}=${tiles.assigned(it)?.flattenToShortString()}" }
    }

    private fun soundText(): String {
        val audio = getSystemService(AudioManager::class.java)
        val usages = audio.activePlaybackConfigurations.map { it.audioAttributes.usage }
        val music = "${audio.getStreamVolume(AudioManager.STREAM_MUSIC)}/" +
            "${audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}"
        return "music active: ${audio.isMusicActive}, Android music volume: $music, " +
            "players by usage: $usages"
    }

    /** Which apps share song info. Titles are left out: the export gets passed around. */
    private fun mediaText(listener: ComponentName): String = try {
        getSystemService(MediaSessionManager::class.java).getActiveSessions(listener)
            .groupingBy {
                "${it.packageName} (state: ${it.playbackState?.state}, title: ${it.metadata.title() != null})"
            }
            .eachCount()
            .entries.joinToString { (session, count) -> "$count x $session" }
            .ifEmpty { "none" }
    } catch (_: SecurityException) {
        "needs Notification access"
    }

    private companion object {
        const val REQUEST_HOME = 1
        val STOCK_APPS = listOf(
            "com.tw.bt", "com.tw.service", "com.tw.core", "com.tw.coreservice",
            // Whichever of these shows the volume bar knows the MCU's volume message.
            "com.tw.eq", "com.android.systemui", "com.dofun.carsetting",
        )
    }

    private inner class RowsAdapter : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.item_diagnostic, parent, false)
            view.findViewById<TextView>(R.id.diag_label).text = rows[position].label
            view.findViewById<TextView>(R.id.diag_detail).text = rows[position].detail
            return view
        }
    }
}
