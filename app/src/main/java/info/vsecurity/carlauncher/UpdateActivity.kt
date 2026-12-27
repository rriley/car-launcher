package info.vsecurity.carlauncher

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.Formatter
import android.view.View
import android.widget.TextView
import java.io.File
import kotlin.concurrent.thread

/**
 * Looks for a new version on GitHub, and downloads and installs it. The app only goes online while
 * this screen is open.
 */
class UpdateActivity : CarActivity() {
    private val app get() = application as LauncherApp
    private val installed by lazy { packageManager.getPackageInfo(packageName, 0).versionName.orEmpty() }
    private val apk by lazy { File(cacheDir, "update.apk") }

    private lateinit var status: TextView
    private lateinit var notes: TextView
    private lateinit var button: TextView

    @Volatile
    private var closed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_update)
        status = findViewById(R.id.update_status)
        notes = findViewById(R.id.update_notes)
        button = findViewById(R.id.update_button)
        findViewById<View>(R.id.update_back).setOnClickListener { finish() }
        check()
    }

    override fun onDestroy() {
        closed = true // Stops a download.
        super.onDestroy()
    }

    private fun check() {
        show(getString(R.string.update_checking))
        inBackground(retry = ::check) {
            val release = Updates.latest()
            val newer = Updates.isNewer(release.version, installed)
            if (!newer) apk.delete() // Left from the last update.
            onScreen { if (newer) offer(release) else show(getString(R.string.update_none, installed)) }
        }
    }

    private fun offer(release: Release) {
        val size = Formatter.formatShortFileSize(this, release.size)
        show(
            getString(R.string.update_found, release.version, installed),
            getString(R.string.update_install, size),
        ) { install(release) }
        notes.text = release.notes
    }

    private fun install(release: Release) {
        if (!packageManager.canRequestPackageInstalls()) {
            toast(getString(R.string.update_allow))
            openFirst(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")),
                Intent(Settings.ACTION_SECURITY_SETTINGS),
                Intent(Settings.ACTION_SETTINGS),
            )
            return
        }
        show(getString(R.string.update_downloading, 0))
        inBackground(retry = { offer(release) }) {
            var shown = 0
            val finished = Updates.download(release, apk) { done ->
                val percent = (done * 100 / release.size).toInt()
                if (percent != shown) {
                    shown = percent
                    onScreen { show(getString(R.string.update_downloading, percent)) }
                }
                !closed
            }
            if (finished && !closed) {
                onScreen { show(getString(R.string.update_installing)) }
                app.updateReport = "$installed to ${release.version}: given to Android's installer"
                handToInstaller()
            }
        }
    }

    /** Android then asks the user, and checks that the APK has the same signing key. */
    private fun handToInstaller() {
        val installer = packageManager.packageInstaller
        // One left from an earlier try would only take up space.
        installer.mySessions.forEach { installer.abandonSession(it.sessionId) }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(packageName)
        params.setSize(apk.length())
        installer.openSession(installer.createSession(params)).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { output ->
                apk.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            // Android adds the result to this intent, so it must be mutable.
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val result = PendingIntent.getActivity(
                this, 0, Intent(this, UpdateActivity::class.java).setAction(ACTION_RESULT),
                PendingIntent.FLAG_UPDATE_CURRENT or mutable,
            )
            session.commit(result.intentSender)
        }
    }

    /** What the installer says. After a successful update the app has been restarted instead. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action != ACTION_RESULT) return
        val code = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (code == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val question = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (question != null) openFirst(question)
            return
        }
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        app.updateReport += ", result $code ($message)"
        if (code == PackageInstaller.STATUS_FAILURE_ABORTED) {
            check() // The user said no. The download is kept.
        } else {
            show(
                getString(R.string.update_not_installed, message ?: code.toString()),
                getString(R.string.update_retry), ::check,
            )
        }
    }

    /** Shows [text], and the button if it has something to do. */
    private fun show(text: String, action: String? = null, onClick: () -> Unit = {}) {
        status.text = text
        notes.text = ""
        button.text = action
        button.visibility = if (action == null) View.GONE else View.VISIBLE
        button.setOnClickListener { onClick() }
    }

    private fun inBackground(retry: () -> Unit, work: () -> Unit) {
        thread {
            try {
                work()
            } catch (e: Exception) { // Bad JSON and the installer throw more than IOException.
                app.updateReport = "from $installed: failed with $e"
                val text = when {
                    e is HttpException && (e.code == 403 || e.code == 429) -> getString(R.string.update_limited)
                    e is java.net.UnknownHostException || e is java.net.SocketException ||
                        e is java.net.SocketTimeoutException || e is javax.net.ssl.SSLException ->
                        getString(R.string.update_offline)
                    else -> getString(R.string.update_failed, e.message ?: e.javaClass.simpleName)
                }
                onScreen { show(text, getString(R.string.update_retry), retry) }
            }
        }
    }

    private fun onScreen(action: () -> Unit) = runOnUiThread { if (!closed) action() }

    private companion object {
        const val ACTION_RESULT = "info.vsecurity.carlauncher.INSTALL_RESULT"
    }
}
