package com.backscreen.wallpaper.update

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.backscreen.wallpaper.MainActivity
import com.backscreen.wallpaper.R
import com.backscreen.wallpaper.core.BackScreen
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.roundToInt

/** The main screen is the only owner of update prompts and the foreground download. */
internal class UpdateController(private val activity: MainActivity) : AutoCloseable {
    private val app = activity.applicationContext
    private val prefs = app.getSharedPreferences("app_updates", 0)
    private val worker = Executors.newSingleThreadExecutor()
    private var dialog: AlertDialog? = null
    private var task: Future<*>? = null
    private var request = 0
    private var resumed = false
    private var closed = false
    private var manualCheck = false
    private var checking = false
    private var available: UpdateRelease? = null
    private var notifiedVersion: String? = null
    private var ready: File? = null
    private var awaitingPermission = false

    fun resume() {
        resumed = true
        if (awaitingPermission) {
            awaitingPermission = false
            if (app.packageManager.canRequestPackageInstalls()) launchInstaller()
            else showReady()
            return
        }
        if (manualCheck && checking) showChecking()
        else offerAvailable()
        val since = System.currentTimeMillis() - prefs.getLong("last_check", 0)
        if (since !in 0 until DAY_MS && task == null && dialog == null) check(manual = false)
    }

    fun pause() {
        resumed = false
    }

    fun check(manual: Boolean = true) {
        if (ready?.isFile == true) {
            if (manual) showReady()
            return
        }
        if (manual && dialog?.isShowing == true && !checking) return
        if (task != null) {
            if (checking && manual) {
                manualCheck = true
                showChecking()
            }
            return
        }
        manualCheck = manual
        checking = true
        prefs.edit().putLong("last_check", System.currentTimeMillis()).apply()
        if (manual) showChecking()
        runTask({ AppUpdate.check(AppUpdate.installed(app).versionName.orEmpty()) }) { result ->
            checking = false
            dismissDialog()
            val requested = manualCheck
            manualCheck = false
            val release = result.getOrNull()
            available = release
            if (!resumed) return@runTask
            when {
                requested && result.isFailure -> showCheckError()
                requested && release == null -> {
                    val version = AppUpdate.installed(app).versionName.orEmpty()
                    present(builder().setTitle(R.string.app_update_title)
                        .setMessage(activity.getString(R.string.app_update_current, version))
                        .setPositiveButton(android.R.string.ok, null).create())
                }
                requested && release != null -> showRelease(release)
                else -> offerAvailable()
            }
        }
    }

    private fun offerAvailable() {
        val release = available ?: return
        if (!resumed || dialog != null || notifiedVersion == release.version) return
        notifiedVersion = release.version
        activity.snackbar(activity.getString(R.string.app_update_available, release.version),
            Snackbar.LENGTH_LONG, R.string.app_update_view) { showRelease(release) }
    }

    private fun showChecking() {
        if (dialog?.isShowing == true) return
        present(builder().setTitle(R.string.app_update_title)
            .setMessage(R.string.app_update_checking)
            .setNegativeButton(android.R.string.cancel) { _, _ -> cancelJob() }
            .setOnCancelListener { cancelJob() }.create())
    }

    private fun showRelease(release: UpdateRelease) {
        if (!resumed) return
        val size = activity.getString(R.string.app_update_size, release.bytes / (1024f * 1024f))
        val summary = listOf(size, release.notes).filter(String::isNotBlank).joinToString("\n\n")
        val alert = builder().setTitle(activity.getString(R.string.app_update_available, release.version))
            .setMessage(summary)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.app_update_download, null)
            .setNeutralButton(R.string.app_update_release_page) { _, _ -> openReleasePage() }.create()
        present(alert)
        alert.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { download(release) }
    }

    private fun download(release: UpdateRelease) {
        if (task != null) return
        val inset = (24 * activity.resources.displayMetrics.density).roundToInt()
        val caption = TextView(activity).apply { setText(R.string.app_update_downloading) }
        val bar = LinearProgressIndicator(activity).apply {
            isIndeterminate = false
            max = 100
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(inset, inset, inset, inset / 2)
            addView(caption)
            addView(bar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = inset / 2 })
        }
        val alert = builder().setTitle(R.string.app_update_downloading)
            .setView(content)
            .setNegativeButton(android.R.string.cancel) { _, _ -> cancelJob() }
            .setOnCancelListener { cancelJob() }.create()
        present(alert)
        runTask({
            AppUpdate.download(app, release) { percent ->
                BackScreen.mainHandler.post {
                    if (dialog === alert && alert.isShowing) {
                        bar.progress = percent
                        caption.text = if (percent == 100) activity.getString(R.string.app_update_verifying)
                            else activity.getString(R.string.app_update_progress, percent)
                    }
                }
            }
        }) { result ->
            dismissDialog()
            ready = result.getOrNull()
            if (!resumed) return@runTask
            if (ready != null) showReady()
            else present(builder().setTitle(R.string.app_update_title)
                .setMessage(R.string.app_update_download_failed)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.app_update_retry, null)
                .setNeutralButton(R.string.app_update_release_page) { _, _ -> openReleasePage() }.create()).also {
                    dialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener { download(release) }
                }
        }
    }

    private fun showReady() {
        val originAllowed = app.packageManager.canRequestPackageInstalls()
        val alert = builder().setTitle(R.string.app_update_ready)
            .setMessage(if (originAllowed) R.string.app_update_install_prompt else R.string.app_update_permission_prompt)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(if (originAllowed) R.string.app_update_install else R.string.app_update_permission, null)
            .create()
        present(alert)
        alert.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            dismissDialog()
            if (originAllowed) launchInstaller()
            else {
                val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${app.packageName}".toUri())
                awaitingPermission = true
                if (!start(intent)) awaitingPermission = false
            }
        }
    }

    private fun launchInstaller() {
        val apk = ready?.takeIf(File::isFile)
        if (apk == null) {
            ready = null
            available?.let(::showRelease)
            return
        }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", apk)
        start(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun showCheckError() {
        val alert = builder().setTitle(R.string.app_update_title)
            .setMessage(R.string.app_update_check_failed)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.app_update_retry, null)
            .setNeutralButton(R.string.app_update_release_page) { _, _ -> openReleasePage() }.create()
        present(alert)
        alert.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            dismissDialog()
            check()
        }
    }

    private fun openReleasePage() = start(Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdate.RELEASES)))

    private fun start(intent: Intent): Boolean = try {
        activity.startActivity(intent)
        true
    } catch (_: RuntimeException) {
        activity.snackbar(R.string.app_update_open_failed)
        false
    }

    private fun builder() = MaterialAlertDialogBuilder(activity)

    private fun present(alert: AlertDialog) {
        dismissDialog()
        dialog = alert
        alert.setOnDismissListener { if (dialog === alert) dialog = null }
        alert.show()
    }

    private fun dismissDialog() {
        val previous = dialog
        dialog = null
        previous?.dismiss()
    }

    private fun <T> runTask(work: () -> T, done: (Result<T>) -> Unit) {
        val id = ++request
        task = worker.submit {
            val result = runCatching(work)
            BackScreen.mainHandler.post {
                if (!closed && id == request) {
                    task = null
                    done(result)
                }
            }
        }
    }

    private fun cancelJob() {
        request++
        task?.cancel(true)
        task = null
        manualCheck = false
        checking = false
    }

    override fun close() {
        closed = true
        cancelJob()
        dismissDialog()
        worker.shutdownNow()
    }

    private companion object { const val DAY_MS = 24 * 60 * 60 * 1000L }
}
