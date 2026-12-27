package info.vsecurity.carlauncher

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import org.json.JSONObject

/** A release on GitHub, with its APK. [sha256] is null if GitHub gave no checksum. */
class Release(
    val version: String,
    val notes: String,
    val url: String,
    val size: Long,
    val sha256: String?,
)

/** GitHub answered, but not with what was asked for. */
class HttpException(val code: Int) : IOException("HTTP $code")

/** Finds and downloads new versions from GitHub. Everything here blocks, so call it on a thread. */
object Updates {
    private const val LATEST = "https://api.github.com/repos/rriley/car-launcher/releases/latest"
    private const val APK = "car-launcher.apk"

    fun latest(): Release {
        val json = JSONObject(open(LATEST) { it.readBytes().decodeToString() })
        val assets = json.getJSONArray("assets")
        val apk = (0 until assets.length()).map(assets::getJSONObject)
            .firstOrNull { it.getString("name") == APK }
            ?: throw IOException("no $APK in the release")
        return Release(
            version = json.getString("tag_name").removePrefix("v"),
            notes = plainNotes(json.optString("body")),
            url = apk.getString("browser_download_url"),
            size = apk.getLong("size"),
            sha256 = apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"),
        )
    }

    /**
     * Downloads the APK to [file], unless it is there already. [progress] gets the bytes so far and
     * returns false to stop. Returns false if it was stopped.
     */
    fun download(release: Release, file: File, progress: (Long) -> Boolean): Boolean {
        if (isComplete(release, file)) return true
        val finished = open(release.url) { input ->
            file.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var done = 0L
                var count = 0
                while (count >= 0 && progress(done)) {
                    output.write(buffer, 0, count)
                    done += count
                    count = input.read(buffer)
                }
                count < 0
            }
        }
        if (finished && !isComplete(release, file)) {
            file.delete()
            throw IOException("the download is damaged")
        }
        return finished
    }

    fun isComplete(release: Release, file: File): Boolean {
        if (file.length() != release.size) return false
        if (release.sha256 == null) return true
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == release.sha256.lowercase()
    }

    /** Whether [version] is later than [installed]. Both look like "0.6.2". */
    fun isNewer(version: String, installed: String): Boolean {
        val new = numbers(version)
        val old = numbers(installed)
        for (i in 0 until maxOf(new.size, old.size)) {
            val difference = new.getOrElse(i) { 0 }.compareTo(old.getOrElse(i) { 0 })
            if (difference != 0) return difference > 0
        }
        return false
    }

    private fun numbers(version: String) = version.split(".").map { part ->
        part.takeWhile { it in '0'..'9' }.toIntOrNull() ?: 0
    }

    /** Release notes without the Markdown marks that would only look odd as plain text. */
    fun plainNotes(markdown: String): String = markdown.replace("\r", "")
        .replace(Regex("""\[([^\]]*)]\([^)]*\)"""), "$1")
        .replace("**", "")
        .replace("`", "")
        .replace(Regex("(?m)^#+ +"), "")
        .replace(Regex("(?m)^[-*] "), "• ")
        .trim()

    private fun <T> open(url: String, read: (InputStream) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            // GitHub wants a name. Android's own would tell it the unit's model.
            connection.setRequestProperty("User-Agent", "car-launcher")
            if (connection.responseCode != 200) throw HttpException(connection.responseCode)
            return connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }
}
