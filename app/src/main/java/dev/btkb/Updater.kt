package dev.btkb

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.ProgressBar
import android.widget.Toast
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Updates the app from its GitHub releases. Android installs an update only when it is signed
 * with the same key as this app, so a tampered download is refused.
 */
class Updater(private val activity: Activity) {
    private class Release(val version: String, val url: String, val size: Long)

    private val prefs = activity.getSharedPreferences("btkb", Context.MODE_PRIVATE)

    /** Quiet unless there is an update. */
    fun checkDaily() {
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(CHECKED_AT, 0) in 0 until DAY_MS) return
        check { release ->
            prefs.edit().putLong(CHECKED_AT, now).apply()
            if (release != null) offer(release)
        }
    }

    fun checkNow() = check(onError = { toast(R.string.update_check_failed) }) { release ->
        if (release == null) toast(R.string.update_none) else offer(release)
    }

    private fun check(onError: () -> Unit = {}, onResult: (Release?) -> Unit) = thread {
        val result = try {
            Result.success(latest())
        } catch (e: IOException) {
            Result.failure(e)
        } catch (e: JSONException) {
            Result.failure(e)
        }
        onScreen { result.fold(onResult) { onError() } }
    }

    /** The newest release, or null when this version is current. */
    private fun latest(): Release? {
        val json = JSONObject(open(LATEST).inputStream.use { it.readBytes().decodeToString() })
        val tag = json.getString("tag_name")
        if (!Version.isNewer(tag, BuildConfig.VERSION_NAME)) return null
        val assets = json.getJSONArray("assets")
        val apk = (0 until assets.length()).map(assets::getJSONObject).find { it.getString("name") == APK } ?: return null
        return Release(tag.removePrefix("v"), apk.getString("browser_download_url"), apk.getLong("size"))
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = TIMEOUT_MS
        readTimeout = TIMEOUT_MS
        if (responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP $responseCode")
    }

    private fun offer(release: Release) {
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.update_title, release.version))
            .setMessage(R.string.update_message)
            .setPositiveButton(R.string.update_install) { _, _ -> download(release) }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    private fun download(release: Release) {
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.update_downloading)
            .setView(bar)
            .setCancelable(false)
            .show()
        thread {
            val done = try {
                install(release) { percent -> onScreen { bar.progress = percent } }
                true
            } catch (e: IOException) {
                false
            }
            onScreen {
                dialog.dismiss()
                if (!done) toast(R.string.update_failed)
            }
        }
    }

    private fun install(release: Release, onProgress: (Int) -> Unit) {
        val installer = activity.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(activity.packageName)
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite(APK, 0, release.size).use { output ->
                    open(release.url).inputStream.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            total += count
                            onProgress((total * 100 / release.size).toInt())
                        }
                    }
                    session.fsync(output)
                }
                val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val result = PendingIntent.getBroadcast(
                    activity, id, Intent(activity, InstallReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or mutable,
                )
                session.commit(result.intentSender)
            }
        } catch (e: IOException) {
            installer.abandonSession(id)
            throw e
        }
    }

    private fun onScreen(action: () -> Unit) = activity.runOnUiThread { if (!activity.isDestroyed) action() }

    private fun toast(text: Int) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val LATEST = "https://api.github.com/repos/ijulsiu/btkb/releases/latest"
        const val APK = "btkb.apk"
        const val CHECKED_AT = "update_checked_at"
        const val DAY_MS = 24 * 60 * 60 * 1000L
        const val TIMEOUT_MS = 10_000
    }
}

/** Android reports here what happened to an update. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") // The typed version needs API 33.
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
            else -> Toast.makeText(context, R.string.update_failed, Toast.LENGTH_LONG).show()
        }
    }
}
