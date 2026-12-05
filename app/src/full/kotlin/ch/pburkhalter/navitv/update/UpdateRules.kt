package ch.pburkhalter.navitv.update

import org.json.JSONObject
import java.security.MessageDigest

/*
 * Navi's self-update (owner 2026-12-05: „Können sich Sideload-Apps automatisch updaten?“ → „ja go“), the sideload build
 * only: its rules as plain functions (no Android, no network), so the JVM tests check them. [Updater] does the rest.
 */

/**
 * A release on GitHub: [versionCode] (0: not known, an older release without `version.json`), [versionName], its [tag]
 * („v1.53“), the [apk]'s file name in the release and its [sha256] (lower-case hex; null: not known yet).
 */
class Release(val versionCode: Long, val versionName: String, val tag: String, val apk: String, val sha256: String?)

/** How an update gets installed, the quiet ways first (docs/install.md → Updates). */
enum class InstallPath {
    /** The box shell (Navi's own adb key): `pm install`, no question at all. */
    SHELL,
    /** Android's PackageInstaller without a question: Navi installed the running version itself (installer of record). */
    SILENT,
    /** PackageInstaller with Android's own „Installieren?“. */
    CONFIRM,
    /** Navi may not install apps yet: Android's „Unbekannte Apps installieren“ for Navi first, then [CONFIRM]. */
    ALLOW_FIRST,
    /** Nothing Navi can do itself: the Downloader address. */
    DOWNLOADER;

    /** Installs with nobody at the TV (the auto rule may use it). */
    val silent: Boolean get() = this == SHELL || this == SILENT
}

/**
 * What the auto-install rule looks at ([UpdateRules.installMoment]): Navi [inFront] showing a page ([onSubpage]: the
 * wizard, the phone page, a setup, pairing, the profile picker), Navi's player open ([playerOpen]), any sound on the box
 * ([audioActive]: a film or music in any app, Navi's Spotify player too), and the time since the last key in Navi
 * ([sinceKeyMs]; it counts from Navi coming to the front or leaving it with OK, so behind another app it is the time
 * since Navi was left).
 */
class Moment(val inFront: Boolean, val onSubpage: Boolean, val playerOpen: Boolean, val audioActive: Boolean, val sinceKeyMs: Long)

object UpdateRules {
    /** One check a day at most (owner's plan); a failed one is tried again after [RETRY_MS]. */
    const val CHECK_EVERY_MS = 24 * 3600_000L
    const val RETRY_MS = 3 * 3600_000L
    /** No key in Navi for this long before an automatic install: the idle rule's ten minutes (util/Idle). */
    const val QUIET_MS = 10 * 60_000L
    /** The asset every release carries since the updater (`.github/workflows/build.yml`). */
    const val VERSION_FILE = "version.json"
    const val SUMS_FILE = "SHA256SUMS"

    /** The release page's files: `<base>/releases/latest/download/<file>`, `<base>/releases/download/<tag>/<file>`. */
    fun latestUrl(base: String, file: String) = "${base.trimEnd('/')}/releases/latest/download/$file"
    fun fileUrl(base: String, tag: String, file: String) = "${base.trimEnd('/')}/releases/download/$tag/$file"

    /**
     * A release's `version.json` (`{"versionCode":1234,"versionName":"1.53","tag":"v1.53","apk":"navi-v1.53.apk",
     * "sha256":"…"}`), or null when it is not one. The tag defaults to `v<versionName>`, the APK to `navi-<tag>.apk`.
     */
    fun parseVersion(text: String): Release? = try {
        val o = JSONObject(text)
        val code = o.optLong("versionCode", 0L)
        val name = o.optString("versionName").trim()
        if (code <= 0L || name.isEmpty()) null
        else {
            val tag = o.optString("tag").trim().ifEmpty { "v$name" }
            val apk = o.optString("apk").trim().ifEmpty { "navi-$tag.apk" }
            Release(code, name, tag, apk, sha(o.optString("sha256")))
        }
    } catch (e: Exception) { null }

    /**
     * GitHub's `releases/latest` answer (an older release without `version.json`): its tag, the APK `navi-<tag>.apk`
     * when the release has it; versionCode unknown (0), the SHA-256 comes from `SHA256SUMS`.
     */
    fun parseGithubRelease(text: String): Release? = try {
        val o = JSONObject(text)
        val tag = o.optString("tag_name").trim()
        val apk = "navi-$tag.apk"
        val assets = o.optJSONArray("assets")
        val has = assets != null && (0 until assets.length()).any { assets.optJSONObject(it)?.optString("name") == apk }
        if (tag.isEmpty() || !has || o.optBoolean("draft") || o.optBoolean("prerelease")) null
        else Release(0L, tag.removePrefix("v"), tag, apk, null)
    } catch (e: Exception) { null }

    /** [file]'s SHA-256 from a `SHA256SUMS` text (`<hex>  <name>`, `*<name>` in binary mode), or null. */
    fun sumOf(sums: String, file: String): String? = sums.lineSequence()
        .map { it.trim().split(Regex("\\s+"), limit = 2) }
        .firstOrNull { it.size == 2 && it[1].removePrefix("*") == file }
        ?.let { sha(it[0]) }

    /** [hex] as 64 lower-case hex digits, or null. */
    fun sha(hex: String?): String? = hex?.trim()?.lowercase()?.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    fun sha256(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    /**
     * Version names compared part by part as numbers („1.10“ > „1.9“, „v1.53“ = „1.53“, a missing part is 0); a part
     * that is no number compares as text. Only for releases without a versionCode.
     */
    fun compareNames(a: String, b: String): Int {
        val x = a.trim().removePrefix("v").split('.', '-', '+')
        val y = b.trim().removePrefix("v").split('.', '-', '+')
        for (i in 0 until maxOf(x.size, y.size)) {
            val p = x.getOrElse(i) { "0" }
            val q = y.getOrElse(i) { "0" }
            val pn = p.toLongOrNull()
            val qn = q.toLongOrNull()
            val c = if (pn != null && qn != null) pn.compareTo(qn) else p.compareTo(q)
            if (c != 0) return c.coerceIn(-1, 1)
        }
        return 0
    }

    /** [r] is newer than the installed [code]/[name]: by versionCode when the release names it, else by the tag. */
    fun isNewer(r: Release, code: Long, name: String): Boolean =
        if (r.versionCode > 0L) r.versionCode > code else compareNames(r.versionName, name) > 0

    /** Time for a check: never checked, a day since the last one, and not within [RETRY_MS] of a failed one. */
    fun checkDue(now: Long, lastCheck: Long, lastFailure: Long): Boolean =
        (lastCheck <= 0L || now - lastCheck >= CHECK_EVERY_MS || now < lastCheck) && (lastFailure <= 0L || now - lastFailure >= RETRY_MS || now < lastFailure)

    /**
     * Whether a downloaded APK may replace the installed Navi, by their certificates (SHA-256 of each, hex): the
     * installed app's signer ([installed]; several only for a multi-signer app) must be the new APK's signer
     * ([current]) or one it rotated from ([history]: APK Signature Scheme v3's lineage, the release key's
     * `signing/lineage.bin` names the old debug key). Several signers must match exactly. Android checks the same at
     * install; this keeps a wrong APK from even being offered.
     */
    fun signerAccepted(installed: Collection<String>, current: Collection<String>, history: Collection<String>): Boolean {
        if (installed.isEmpty() || current.isEmpty()) return false
        if (installed.size > 1 || current.size > 1) return installed.toSet() == current.toSet()
        val mine = installed.first()
        return mine in current || mine in history
    }

    /**
     * The best way to install ([InstallPath]): the box shell when it is allowed on this box, else PackageInstaller —
     * silent on Android 12+ when Navi is the installer of record ([installerIsSelf]) and [mayInstall] (Android's
     * „Unbekannte Apps installieren“ for Navi), with Android's question otherwise —, else that permission first where
     * Android offers its page ([canAskToAllow]), else the Downloader address.
     */
    fun installPath(shellReady: Boolean, sdk: Int, mayInstall: Boolean, installerIsSelf: Boolean, canAskToAllow: Boolean): InstallPath = when {
        shellReady -> InstallPath.SHELL
        mayInstall && sdk >= 31 && installerIsSelf -> InstallPath.SILENT
        mayInstall -> InstallPath.CONFIRM
        canAskToAllow -> InstallPath.ALLOW_FIRST
        else -> InstallPath.DOWNLOADER
    }

    /**
     * The automatic install's moment (docs/install.md → Updates): nothing plays (Navi's player closed, no sound on the
     * box) and nobody used Navi for [QUIET_MS] — in front on one of its pages (never the wizard, a setup or a question),
     * or behind another app or the TV's own screens since then. A cold start never installs (the person just came).
     */
    fun installMoment(m: Moment): Boolean =
        !m.playerOpen && !m.audioActive && m.sinceKeyMs >= QUIET_MS && !(m.inFront && m.onSubpage)

    /**
     * The box shell's commands: the APK streamed into the shell's own folder (its SHA-256 printed for the check), then
     * the install in a session of its own, so it survives Navi's process (`pm install` ends it) and the adb connection;
     * [relaunch] brings Navi back on Start afterwards (only when it was in front), only after a successful install.
     */
    const val SHELL_APK = "/data/local/tmp/navi-update.apk"
    const val SHELL_LOG = "/data/local/tmp/navi-update.log"

    fun shellReceive(length: Long) = "head -c $length > $SHELL_APK && sha256sum $SHELL_APK"

    fun shellInstall(pkg: String, relaunch: Boolean): String {
        val start = if (relaunch) " && am start -n $pkg/.MainActivity > /dev/null 2>&1" else ""
        return "setsid sh -c 'pm install -r -i $pkg $SHELL_APK > $SHELL_LOG 2>&1$start; rm -f $SHELL_APK' < /dev/null > /dev/null 2>&1 &"
    }

    /** The first word of `sha256sum`'s line, or null. */
    fun shellSum(output: String): String? = sha(output.trim().split(Regex("\\s+")).firstOrNull())
}
