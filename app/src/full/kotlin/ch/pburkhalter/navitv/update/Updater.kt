package ch.pburkhalter.navitv.update

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import ch.pburkhalter.navitv.BuildConfig
import ch.pburkhalter.navitv.MainActivity
import ch.pburkhalter.navitv.content.NotifyText
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.core.net.Http
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.player.PlayerActivity
import ch.pburkhalter.navitv.settings.SettingsLive
import ch.pburkhalter.navitv.system.BoxShell
import ch.pburkhalter.navitv.util.Idle
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Navi updates itself from its GitHub releases (owner 2026-12-05; the sideload build only — the Play build has a stub,
 * Play forbids it; docs/install.md → Updates). Once a day (and at a start when the last check is older) a worker asks
 * the newest release's `version.json`; a newer versionCode is an update. With `update.auto` it is downloaded into the
 * cache, checked (SHA-256, package, version, signer: [UpdateRules.signerAccepted]) and installed by itself the quiet way
 * ([InstallPath.silent]) at a quiet moment ([UpdateRules.installMoment]); otherwise the bell and Einstellungen → System
 * offer „Jetzt aktualisieren“. Main thread unless said otherwise; the network and the files on workers.
 */
object Updater {
    /** This build updates itself (the Play build's stub says false). */
    const val supported = true

    private const val TAG = "NaviUpdate"
    private const val FIRST_CHECK_MS = 60_000L
    private const val LOOP_MS = 3600_000L
    private const val MOMENT_MS = 60_000L
    /** A shell install that left Navi running this long failed (`pm install` ends Navi's process when it works). */
    private const val SHELL_WAIT_MS = 3 * 60_000L
    private const val MAX_APK = 200L shl 20
    private const val GITHUB = "https://github.com/" + BuildConfig.UPDATE_REPO
    internal const val EXTRA_MANUAL = "manual"
    internal const val EXTRA_SESSION = "session"

    private enum class Busy { CHECKING, DOWNLOADING, INSTALLING }

    private lateinit var app: Context
    private var busy: Busy? = null
    /** A newer release (null: none known). */
    private var release: Release? = null
    /** Its APK, downloaded and checked. */
    private var apk: File? = null
    /** Why the last step failed (the person's words), null when it did not. */
    private var error: String? = null
    private var lastFailure = 0L
    /** Waiting for „Unbekannte Apps installieren“: the install goes on when Navi is in front again ([onFront]). */
    private var awaitingPermission = false
    /** Android asked although the session should have been silent: no automatic install until the next process. */
    private var silentRefused = false
    private var allowPageMissing = false
    /** A release whose APK the checks refused (wrong key, hash, version): never downloaded again by itself. */
    private var refused: String? = null
    /** The way an install would take, learnt on a worker ([learnWay]: binder calls and the shell's port). */
    private var way = InstallPath.CONFIRM
    private val listeners = ArrayList<Pair<Any, () -> Unit>>(2)
    private val cfg get() = Config.get(app)

    /** The process starts ([ch.pburkhalter.navitv.NaviApp]): what a previous install left, then the daily check. */
    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        val u = cfg.update
        val installing = u.optLong("installing", 0L)
        val relaunch = u.optBoolean("relaunch", false)
        u.remove("relaunch")
        if (installing > 0L) {
            if (BuildConfig.VERSION_CODE >= installing) {
                Log.i(TAG, "updated to ${BuildConfig.VERSION_NAME} ($installing)")
                u.remove("installing"); u.remove("installingAt"); u.remove("found"); u.remove("foundAt"); u.remove("failed")
                Bg.cpu.execute { File(app.cacheDir, DIR).listFiles()?.forEach { it.delete() } }
                // PackageInstaller's update ended Navi in front: back on Start (Android's update broadcast started this
                // process; the shell's install starts Navi itself).
                if (relaunch) Bg.main.postDelayed({ bringBack() }, 500)
            } else if (System.currentTimeMillis() - u.optLong("installingAt", 0L) > 10 * 60_000L) {
                Log.w(TAG, "the install of $installing did not happen")
                u.put("failed", u.optString("found")); u.remove("installing"); u.remove("installingAt")
            }
        }
        cfg.save()
        Bg.main.postDelayed(loop, FIRST_CHECK_MS)
    }

    /** Navi to the front after its update, where Android lets it start from the background (the overlay permission). */
    private fun bringBack() {
        if (MainActivity.live?.isVisible == true || !Settings.canDrawOverlays(app)) return
        try {
            app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { Log.w(TAG, "back to the front: ${e.message}") }
    }

    private val loop: Runnable = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val r = release
            if (UpdateRules.checkDue(now, cfg.update.optLong("lastCheck", 0L), lastFailure)) check(manual = false)
            // A download that failed (offline, cut off) is tried again; one the checks refused is not.
            else if (r != null && apk == null && busy == null && cfg.updateAuto && r.tag != refused &&
                now - lastFailure >= UpdateRules.RETRY_MS) download(r) {}
            Bg.main.postDelayed(this, LOOP_MS)
        }
    }

    // ---- what the UI shows ------------------------------------------------------------------------------------------

    fun listen(owner: Any, cb: () -> Unit) { unlisten(owner); listeners += owner to cb }

    fun unlisten(owner: Any) { listeners.removeAll { it.first === owner } }

    private fun changed() {
        for (l in listeners.toList()) l.second()
        SettingsLive.changed("system")
    }

    /** A newer release's version name („1.53“), null when Navi is up to date (or does not know yet). */
    val available: String? get() = release?.versionName

    /** When Navi first saw [available] (the bell's dot until its list was opened since). */
    val foundAt: Long get() = if (::app.isInitialized) cfg.update.optLong("foundAt", 0L) else 0L

    /** Einstellungen → System's „Update“: „Navi 1.53 verfügbar“, „Aktuell“, „Wird geladen …“. */
    fun status(): String = progress() ?: release?.let { t("update.available", it.versionName) }
        ?: if (error != null) t("update.failed") else if (lastCheck() > 0L) t("update.current") else t("update.unknown")

    /** What happens now („Wird geladen …“), null when nothing does. */
    fun progress(): String? = when (busy) {
        Busy.CHECKING -> t("update.checking")
        Busy.DOWNLOADING -> t("update.downloading")
        Busy.INSTALLING -> t("update.installing")
        null -> null
    }

    /** The second line: what failed, or how the update will come (silently, Android's question, Downloader). */
    fun detail(): String {
        error?.let { return t("update.error", it) }
        if (release == null) return checked()
        return when (way) {
            InstallPath.SHELL, InstallPath.SILENT -> if (cfg.updateAuto) t("update.auto_sub") else t("update.now_sub")
            InstallPath.CONFIRM -> t("update.confirm_sub")
            InstallPath.ALLOW_FIRST -> t("update.allow_sub")
            InstallPath.DOWNLOADER -> t("update.downloader", downloaderUrl())
        }
    }

    /** „Zuletzt gesucht vor 2 Std.“, or that it never was. */
    fun checked(): String = lastCheck().takeIf { it > 0L }?.let { t("update.checked", NotifyText.ago(it)) } ?: t("update.never")

    private fun lastCheck() = if (::app.isInitialized) cfg.update.optLong("lastCheck", 0L) else 0L

    /** `update.auto` was switched: an APK already here may wait for its moment now. */
    fun autoChanged() {
        val r = release
        if (cfg.updateAuto && r != null && apk == null && busy == null) download(r) {} else scheduleMoment()
        changed()
    }

    // ---- check ------------------------------------------------------------------------------------------------------

    /** „Nach Updates suchen“. */
    fun checkNow(ctx: Context) {
        init(ctx)
        check(manual = true)
    }

    private fun check(manual: Boolean) {
        if (busy != null) return
        busy = Busy.CHECKING
        error = null
        changed()
        val base = base()
        Bg.io.execute {
            val r = try { Result.success(latest(base)) } catch (e: Exception) { Result.failure(e) }
            Bg.main.post { checked(r, manual) }
        }
    }

    private fun checked(result: Result<Release?>, manual: Boolean) {
        busy = null
        val now = System.currentTimeMillis()
        val e = result.exceptionOrNull()
        if (e != null) {
            // Offline, GitHub's rate limit, a release without assets: quietly again later; said only when asked.
            Log.w(TAG, "check failed: ${e.message}")
            lastFailure = now
            if (manual) error = Errors.text(e)
            changed()
            return
        }
        val u = cfg.update
        u.put("lastCheck", now)
        val r = result.getOrNull()?.takeIf { UpdateRules.isNewer(it, BuildConfig.VERSION_CODE.toLong(), BuildConfig.VERSION_NAME) }
        Log.i(TAG, "check: ${r?.let { "${it.versionName} (${it.versionCode}) available" } ?: "up to date"}")
        if (r == null) {
            release = null
            apk = null
            u.remove("found"); u.remove("foundAt")
            Bg.cpu.execute { File(app.cacheDir, DIR).listFiles()?.forEach { it.delete() } }
        } else {
            if (release?.tag != r.tag) apk = null
            release = r
            if (u.optString("found") != r.tag) u.put("found", r.tag).put("foundAt", now)
        }
        cfg.save()
        changed()
        if (r != null) learnWay()
        if (r != null && cfg.updateAuto) download(r) {}
    }

    /** Blocking (a worker): the newest release, null when there is none. */
    private fun latest(base: String): Release? {
        val v = Http.get(UpdateRules.latestUrl(base, UpdateRules.VERSION_FILE), timeoutMs = 10_000, maxBytes = 64 * 1024)
        if (v.ok) return UpdateRules.parseVersion(v.text()) ?: throw IOException("${UpdateRules.VERSION_FILE}: unreadable")
        if (v.code != 404 || base != GITHUB) Http.requireOk(v, UpdateRules.VERSION_FILE)
        // A release from before the updater: GitHub's API names its tag, SHA256SUMS the APK's hash.
        val a = Http.get("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest",
            mapOf("Accept" to "application/vnd.github+json"), timeoutMs = 10_000, maxBytes = 1 shl 20)
        if (a.code == 404) return null
        Http.requireOk(a, "GitHub")
        val r = UpdateRules.parseGithubRelease(a.text()) ?: return null
        val sums = Http.get(UpdateRules.fileUrl(base, r.tag, UpdateRules.SUMS_FILE), timeoutMs = 10_000, maxBytes = 64 * 1024)
        return Release(r.versionCode, r.versionName, r.tag, r.apk, if (sums.ok) UpdateRules.sumOf(sums.text(), r.apk) else null)
    }

    /** GitHub's release page; a debug build may be pointed at a local test server (`update.source`), never a release. */
    private fun base(): String =
        (if (BuildConfig.DEBUG) cfg.update.optString("source").trim().trimEnd('/').takeIf { it.startsWith("http") } else null) ?: GITHUB

    private fun downloaderUrl() = UpdateRules.latestUrl(GITHUB, "navi.apk")

    // ---- download ---------------------------------------------------------------------------------------------------

    /** [r]'s APK into the cache, checked; then [then] (main thread). */
    private fun download(r: Release, then: () -> Unit) {
        if (apk != null) return then()
        if (busy != null) return
        busy = Busy.DOWNLOADING
        error = null
        changed()
        val url = UpdateRules.fileUrl(base(), r.tag, r.apk)
        Bg.flows.execute {
            val f = try { Result.success(fetch(url, r)) } catch (e: Exception) { Log.w(TAG, "download: ${e.message}"); Result.failure(e) }
            Bg.main.post {
                busy = null
                f.onSuccess { file ->
                    if (release?.tag == r.tag) apk = file
                    changed()
                    scheduleMoment()
                    then()
                }.onFailure { e ->
                    lastFailure = System.currentTimeMillis()
                    if (e is Refused) refused = r.tag
                    error = (e as? Refused)?.message ?: Errors.text(e)
                    changed()
                }
            }
        }
    }

    /** The APK refused by a check, in the person's words. */
    private class Refused(message: String) : IOException(message)

    /** Blocking (a worker): [r]'s APK, downloaded unless the cache has it, and every check passed. */
    private fun fetch(url: String, r: Release): File {
        val sha = r.sha256 ?: throw Refused(t("update.refused.no_hash"))
        val dir = File(app.cacheDir, DIR).apply { mkdirs() }
        val f = File(dir, r.apk)
        dir.listFiles()?.forEach { if (it != f) it.delete() }
        if (!(f.isFile && hashOf(f) == sha)) {
            val part = File(dir, r.apk + ".part")
            val got = stream(url, part)
            if (got != sha) { part.delete(); throw Refused(t("update.refused.hash")) }
            if (!part.renameTo(f)) throw IOException("cannot keep the download")
        }
        verify(f, r)
        return f
    }

    /** Blocking: [url] into [to] (redirects followed: GitHub's assets live elsewhere), its SHA-256 returned. */
    private fun stream(url: String, to: File): String {
        val c = URL(url).openConnection() as HttpURLConnection
        // The whole download within 20 minutes (a box on a slow line: ≈ 20 MB), each read within 30 s.
        val overdue = watchdog.schedule({ c.disconnect() }, 20, TimeUnit.MINUTES)
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.instanceFollowRedirects = true
            c.useCaches = false
            if (c.responseCode !in 200..299) throw Http.StatusError(c.responseCode, "download")
            if (c.contentLengthLong > MAX_APK) throw IOException("download: too large")
            val md = MessageDigest.getInstance("SHA-256")
            var total = 0L
            c.inputStream.use { input ->
                to.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                        total += n
                        if (total > MAX_APK) throw IOException("download: too large")
                    }
                    out.fd.sync()
                }
            }
            return UpdateRules.hex(md.digest())
        } catch (e: IOException) {
            to.delete()
            if (overdue.isDone && e !is SocketTimeoutException) throw SocketTimeoutException("download: not complete in 20 minutes")
            throw e
        } finally {
            overdue.cancel(false)
            c.disconnect()
        }
    }

    private val watchdog = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "navi-update-deadline").apply { isDaemon = true } }

    private fun hashOf(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val buf = ByteArray(64 * 1024); while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return UpdateRules.hex(md.digest())
    }

    /** Blocking: the APK is Navi, newer, the release's version, and signed by Navi's key (or one it rotated to). */
    private fun verify(f: File, r: Release) {
        val pm = app.packageManager
        val info = pm.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNING_CERTIFICATES) ?: throw Refused(t("update.refused.apk"))
        if (info.packageName != app.packageName) throw Refused(t("update.refused.apk"))
        val code = info.longVersionCode
        if (code <= BuildConfig.VERSION_CODE || (r.versionCode > 0L && code != r.versionCode)) throw Refused(t("update.refused.version"))
        val mine = pm.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
        val theirs = info.signingInfo ?: throw Refused(t("update.refused.signer"))
        val history = if (theirs.hasMultipleSigners()) emptyList() else certs(theirs.signingCertificateHistory)
        if (mine == null || !UpdateRules.signerAccepted(certs(mine.apkContentsSigners), certs(theirs.apkContentsSigners), history))
            throw Refused(t("update.refused.signer"))
    }

    private fun certs(s: Array<Signature>?): List<String> = s.orEmpty().map { UpdateRules.sha256(it.toByteArray()) }

    // ---- install ----------------------------------------------------------------------------------------------------

    /** Blocking (a worker): the way an install would take now. */
    private fun path(): InstallPath {
        val pm = app.packageManager
        val installer = try {
            if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(app.packageName).installingPackageName
            else @Suppress("DEPRECATION") pm.getInstallerPackageName(app.packageName)
        } catch (e: Exception) { null }
        return UpdateRules.installPath(BoxShell.ready, Build.VERSION.SDK_INT, pm.canRequestPackageInstalls(),
            installer == app.packageName && !silentRefused, !allowPageMissing)
    }

    /** „Jetzt aktualisieren“ (the bell, Einstellungen → System): download if needed, then install the best way. */
    fun installNow(act: PageActivity) {
        init(act)
        val r = release ?: return check(manual = true)
        if (busy != null) return
        if (apk == null) return download(r) { if (apk != null) learnWay { install(manual = true, relaunch = act.isVisible, act = act) } }
        learnWay { install(manual = true, relaunch = act.isVisible, act = act) }
    }

    /** [way] asked again on a worker, then [then] (main thread). */
    private fun learnWay(then: (() -> Unit)? = null) {
        Bg.cpu.execute {
            val w = try { path() } catch (e: Exception) { InstallPath.DOWNLOADER }
            Bg.main.post {
                val news = w != way
                way = w
                if (news) changed()
                then?.invoke()
            }
        }
    }

    /** Navi is in front again: an install that waited for „Unbekannte Apps installieren“ goes on (or ends). */
    fun onFront(act: PageActivity) {
        if (!::app.isInitialized || !awaitingPermission) return
        awaitingPermission = false
        learnWay { if (way != InstallPath.ALLOW_FIRST && way != InstallPath.DOWNLOADER) install(manual = true, relaunch = true, act = act) else changed() }
    }

    private fun wantsAuto(): Boolean {
        val r = release ?: return false
        return apk != null && busy == null && cfg.updateAuto && r.tag != cfg.update.optString("failed") && !silentRefused
    }

    private fun scheduleMoment() {
        Bg.main.removeCallbacks(momentTick)
        if (wantsAuto()) Bg.main.postDelayed(momentTick, MOMENT_MS)
    }

    /**
     * Each minute while an update waits for its moment: what Navi shows here, the sound on the box and the way on a
     * worker (binder calls), then the rule ([UpdateRules.installMoment]).
     */
    private val momentTick = Runnable {
        if (!wantsAuto()) return@Runnable
        val act = MainActivity.live
        val inFront = act?.isVisible == true
        val key = act?.current?.key
        val onSubpage = key == null || key == "profile" || Nav.get(key) == null
        val player = PlayerActivity.live != null
        val since = SystemClock.uptimeMillis() - Idle.lastKeyAt
        Bg.cpu.execute {
            val audio = try { app.getSystemService(AudioManager::class.java).isMusicActive } catch (e: Exception) { true }
            val w = try { path() } catch (e: Exception) { InstallPath.DOWNLOADER }
            Bg.main.post {
                way = w
                val m = Moment(inFront, onSubpage, player, audio, since)
                if (wantsAuto() && w.silent && UpdateRules.installMoment(m)) {
                    Log.i(TAG, "a quiet moment (${if (inFront) "in front" else "behind"}): installing ${release?.versionName} ($w)")
                    install(manual = false, relaunch = inFront, act = null)
                } else scheduleMoment()
            }
        }
    }

    /** Installs [apk] the [way] learnt just before; [relaunch]: Navi back on Start afterwards. */
    private fun install(manual: Boolean, relaunch: Boolean, act: PageActivity?) {
        val f = apk ?: return
        val r = release ?: return
        if (busy != null) return
        val way = way
        Log.i(TAG, "install ${r.versionName} (${if (manual) "asked" else "auto"}): $way")
        when (way) {
            InstallPath.ALLOW_FIRST -> {
                if (act == null) return
                try {
                    act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName)))
                    awaitingPermission = true
                } catch (e: ActivityNotFoundException) {
                    allowPageMissing = true
                    act.say(t("update.downloader", downloaderUrl()), 12)
                }
                changed()
                return
            }
            InstallPath.DOWNLOADER -> { act?.say(t("update.downloader", downloaderUrl()), 12); return }
            else -> {}
        }
        val sha = r.sha256 ?: return
        busy = Busy.INSTALLING
        error = null
        cfg.update.put("installing", r.versionCode.takeIf { it > 0L } ?: (BuildConfig.VERSION_CODE + 1L))
            .put("installingAt", System.currentTimeMillis()).put("relaunch", relaunch && way != InstallPath.SHELL)
        // A change by hand counts only once saved ([Config.flush] writes only what [Config.save] asked for).
        cfg.save()
        changed()
        Bg.flows.execute {
            // On disk before Navi's process ends: the next start knows what it was (and whether to come back to front).
            cfg.flush()
            try {
                if (way == InstallPath.SHELL) try {
                    shell(f, sha, relaunch)
                    Bg.main.postDelayed({ shellDidNot() }, SHELL_WAIT_MS)
                    return@execute
                } catch (e: IOException) {
                    Log.w(TAG, "shell install: ${e.message}; PackageInstaller next")
                    if (!app.packageManager.canRequestPackageInstalls()) throw e
                    cfg.update.put("relaunch", relaunch)
                    cfg.save()
                    cfg.flush()
                }
                session(f, manual)
            } catch (e: Exception) {
                Bg.main.post { failed(Errors.text(e), mark = true) }
            }
        }
    }

    /** Blocking: the APK to the shell, its copy checked, then `pm install` in a session of its own. */
    private fun shell(f: File, sha: String, relaunch: Boolean) {
        val len = f.length()
        val out = f.inputStream().use { BoxShell.exec(UpdateRules.shellReceive(len), it, len) }
        if (UpdateRules.shellSum(out) != sha) throw IOException("the shell's copy differs: ${out.take(120).trim()}")
        BoxShell.run(UpdateRules.shellInstall(app.packageName, relaunch))
    }

    /** Navi still runs [SHELL_WAIT_MS] after the shell's install: it failed; `pm`'s words from its log. */
    private fun shellDidNot() {
        if (busy != Busy.INSTALLING) return
        Bg.io.execute {
            val log = try { BoxShell.run("cat ${UpdateRules.SHELL_LOG}").trim().lines().lastOrNull().orEmpty() } catch (e: IOException) { "" }
            Bg.main.post { failed(log.ifEmpty { t("update.failed") }, mark = true) }
        }
    }

    /** Blocking: a PackageInstaller session; its outcome comes to [UpdateReceiver]. */
    private fun session(f: File, manual: Boolean) {
        val pi = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(f.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        try {
            pi.openSession(id).use { s ->
                s.openWrite("navi.apk", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out, 64 * 1024) }; s.fsync(out) }
                val back = Intent(app, UpdateReceiver::class.java).putExtra(EXTRA_MANUAL, manual).putExtra(EXTRA_SESSION, id)
                val pending = PendingIntent.getBroadcast(app, id, back, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                s.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            try { pi.abandonSession(id) } catch (_: Exception) {}
            throw e
        }
    }

    /**
     * Android wants to ask ([UpdateReceiver]): asked for („Jetzt aktualisieren“) its question shows; an automatic install
     * never puts it on the screen — the session goes and the update waits in the bell.
     */
    internal fun confirm(ctx: Context, question: Intent?, manual: Boolean, session: Int) {
        init(ctx)
        if (manual && question != null) {
            try {
                (MainActivity.live ?: app).startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: Exception) { Log.w(TAG, "confirm: ${e.message}") }
        }
        try { app.packageManager.packageInstaller.abandonSession(session) } catch (_: Exception) {}
        silentRefused = true
        way = InstallPath.CONFIRM
        failed(null, mark = false)
    }

    /** The install did not happen ([why] null: nothing to tell); [mark]: not again by itself for this release. */
    internal fun failed(why: String?, mark: Boolean) {
        busy = null
        error = why
        val u = cfg.update
        u.remove("installing"); u.remove("installingAt"); u.remove("relaunch")
        if (mark) release?.let { u.put("failed", it.tag) }
        cfg.save()
        Log.w(TAG, "install failed: ${why ?: "waits for the person"}")
        changed()
    }

    /** The cancelled question: nothing failed, the update stays offered. */
    internal fun cancelled() = failed(null, mark = false)

    private const val DIR = "update"
}
