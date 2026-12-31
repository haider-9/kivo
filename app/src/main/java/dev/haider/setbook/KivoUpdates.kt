package dev.haider.setbook

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionParams
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

private const val JOB = 6301
private const val AUTO = "auto"
private const val READY = "ready"
private const val SESSION = "session"

internal fun canReplaceApp(book: Book?, busy: Boolean, failed: Boolean) =
    book != null && book.active == null && book.running.active == null && !busy && !failed

// Shared by Settings, the scheduled job and the installer callback. State changes run on Main.
internal class KivoUpdates(private val app: KivoApp) {
    private val prefs = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val apk = File(app.noBackupFilesDir, "Kivo-update.apk")
    private val scheduler = app.getSystemService(JobScheduler::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var task: Job? = null
    private var automaticTask = false
    private var userRequested = false
    var visible = false
    var enabled by mutableStateOf(prefs.getBoolean(AUTO, false))
        private set
    var ready by mutableStateOf(prefs.getString(READY, null)?.takeIf {
        newerVersion(it, BuildConfig.VERSION_NAME) && apk.isFile
    })
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var working by mutableStateOf(false)
        private set
    var approval by mutableStateOf<Intent?>(null)
        private set
    var launchApproval by mutableStateOf(false)
    var dismissed by mutableStateOf<String?>(null)
    private var committed by mutableStateOf(false)
    val busy get() = working || committed

    init {
        if (ready == null && (prefs.contains(READY) || prefs.contains(SESSION))) {
            apk.delete()
            prefs.edit { remove(READY); remove(SESSION) }
        }
        if (enabled && scheduler.getPendingJob(JOB) == null) auto(true)
    }

    fun auto(on: Boolean) {
        if (on) {
            val job = JobInfo.Builder(JOB, ComponentName(app, UpdateJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setRequiresBatteryNotLow(true)
                .setPeriodic(TimeUnit.HOURS.toMillis(12))
                .setPersisted(true).build()
            if (runCatching { scheduler.schedule(job) }.getOrNull() != JobScheduler.RESULT_SUCCESS) {
                enabled = false
                prefs.edit { putBoolean(AUTO, false) }
                status = "Android could not schedule updates. Try again."
                return
            }
        } else {
            scheduler.cancel(JOB)
            if (automaticTask) task?.cancel()
        }
        enabled = on
        prefs.edit { putBoolean(AUTO, on) }
        status = null
        dismissed = null
    }

    fun report(message: String) { status = message }

    fun check() = start { fetch() }

    fun install() {
        if (busy || ready == null) return
        if (!safeNow()) {
            status = "Finish your workout and save your journal before updating."
            return
        }
        if (approval != null) {
            launchApproval = true
            return
        }
        start { submit(automatic = false) }
    }

    fun scheduled(done: () -> Unit): Job? {
        if (!enabled || busy) return null
        return start(automatic = true, done = done) {
            fetch()
            if (enabled && ready != null && !visible && approval == null &&
                app.packageManager.canRequestPackageInstalls() && Build.VERSION.SDK_INT >= 31) {
                app.coach.loaded.await()
                if (safeNow()) submit(automatic = true)
            }
        }
    }

    private fun safeNow(): Boolean {
        val coach = app.coach
        return canReplaceApp(coach.book, coach.busy || coach.saving, coach.failure != null)
    }

    private fun start(automatic: Boolean = false, done: () -> Unit = {}, body: suspend () -> Unit): Job? {
        if (busy) return null
        working = true
        automaticTask = automatic
        return scope.launch {
            try {
                body()
            } catch (e: CancellationException) {
                status = null
                throw e
            } catch (e: UpdateError) {
                status = e.message
            } catch (_: Exception) {
                status = "Update failed. Check your connection, available space and install permission."
            } finally {
                working = false
                automaticTask = false
                if (isActive) done()
            }
        }.also { task = it }
    }

    private suspend fun fetch() {
        status = "Checking GitHub…"
        val release = withContext(Dispatchers.IO) { readRelease(BuildConfig.VERSION_NAME) }
        if (release == null) {
            if (ready != null) clearDownload()
            status = "You’re up to date."
            return
        }
        if (ready != release.version || !apk.isFile) {
            status = "Downloading Kivo ${release.version}…"
            val temporary = File(apk.parentFile, "Kivo-part.apk")
            try {
                withContext(Dispatchers.IO) {
                    release.download(temporary)
                    verify(temporary, release.version)
                }
                currentCoroutineContext().ensureActive()
                if (!temporary.renameTo(apk)) throw IOException()
                clearSession()
                ready = release.version
                prefs.edit { putString(READY, release.version) }
            } finally {
                temporary.delete()
            }
        }
        status = null
    }

    @Suppress("DEPRECATION")
    private fun verify(file: File, version: String) {
        val pm = app.packageManager
        val installed = pm.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val update = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: throw UpdateError("Android could not verify the signed APK.")
        fun PackageInfo.signers() = signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
        verifyIdentity(update.packageName, app.packageName, update.versionName, version,
            update.longVersionCode, installed.longVersionCode, update.signers(), installed.signers())
    }

    private suspend fun submit(automatic: Boolean) {
        val version = ready ?: return
        // A process restart can discard the installer confirmation Intent. Retire that
        // session before creating another, so pending APK copies cannot accumulate.
        if (prefs.contains(SESSION)) clearSession()
        status = "Preparing Kivo $version…"
        val installer = app.packageManager.packageInstaller
        var id = -1
        var sent = false
        try {
            withContext(Dispatchers.IO) {
                verify(apk, version)
                val params = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(app.packageName)
                    setSize(apk.length())
                    if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(
                        if (automatic) SessionParams.USER_ACTION_NOT_REQUIRED else SessionParams.USER_ACTION_REQUIRED
                    )
                }
                id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    session.openWrite("base.apk", 0, apk.length()).use { output ->
                        apk.inputStream().use { it.copyTo(output) }
                        session.fsync(output)
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            if (!safeNow() || (automatic && (!enabled || visible)) || (!automatic && !visible)) {
                status = "Update ready. Install when you’re finished."
                return
            }
            // Android fills the status and confirmation intent. Only this private receiver can receive it.
            val target = Intent(app, UpdateResult::class.java).setAction("${app.packageName}.UPDATE.$id")
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val result = PendingIntent.getBroadcast(app, id, target, flags)
            prefs.edit { putInt(SESSION, id) }
            userRequested = !automatic
            installer.openSession(id).use { it.commit(result.intentSender) }
            sent = true
            committed = true
            status = "Waiting for Android…"
        } catch (e: UpdateError) {
            clearDownload()
            throw e
        } finally {
            if (!sent && id >= 0) {
                prefs.edit { remove(SESSION) }
                runCatching { installer.abandonSession(id) }
            }
        }
    }

    @Suppress("DEPRECATION")
    fun result(intent: Intent) {
        val id = prefs.getInt(SESSION, -1)
        if (id < 0 || intent.action != "${app.packageName}.UPDATE.$id" ||
            intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != id) return
        committed = false
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                approval = intent.getParcelableExtra(Intent.EXTRA_INTENT)
                launchApproval = approval != null && userRequested && visible
                status = "Android needs your approval to finish the update."
            }
            PackageInstaller.STATUS_SUCCESS -> {
                clearDownload()
                status = "Update installed."
            }
            else -> {
                clearSession()
                dismissed = ready
                status = "Installation didn’t finish. Tap Install to try again."
            }
        }
    }

    private fun clearSession() {
        val old = prefs.getInt(SESSION, -1)
        prefs.edit { remove(SESSION) }
        if (old >= 0) runCatching { app.packageManager.packageInstaller.abandonSession(old) }
        approval = null
        launchApproval = false
        committed = false
    }

    private fun clearDownload() {
        clearSession()
        apk.delete()
        ready = null
        prefs.edit { remove(READY) }
    }
}

class UpdateResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as KivoApp).updates.result(intent)
    }
}

class UpdateJob : JobService() {
    private var job: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        job = (application as KivoApp).updates.scheduled { jobFinished(params, false) }
        return job != null
    }
    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return true
    }
}
