package ch.pburkhalter.navitv.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The self-update's rules (owner 2026-12-05): what a release says, what is newer, what may install, and when. */
class UpdateRulesTest {
    private val hash = "a".repeat(64)

    @Test fun versionJsonNamesTheRelease() {
        val r = UpdateRules.parseVersion("""{"versionCode":1234,"versionName":"1.53","tag":"v1.53","apk":"navi-v1.53.apk","sha256":"${hash.uppercase()}"}""")!!
        assertEquals(1234L, r.versionCode)
        assertEquals("1.53", r.versionName)
        assertEquals("v1.53", r.tag)
        assertEquals("navi-v1.53.apk", r.apk)
        assertEquals(hash, r.sha256)
    }

    @Test fun versionJsonFillsTagAndApkFromTheName() {
        val r = UpdateRules.parseVersion("""{"versionCode":7,"versionName":"2.0"}""")!!
        assertEquals("v2.0", r.tag)
        assertEquals("navi-v2.0.apk", r.apk)
        assertNull(r.sha256)
    }

    @Test fun aBrokenVersionJsonIsNoRelease() {
        assertNull(UpdateRules.parseVersion("not json"))
        assertNull(UpdateRules.parseVersion("""{"versionName":"1.0"}"""))
        assertNull(UpdateRules.parseVersion("""{"versionCode":3,"versionName":" "}"""))
        assertNull(UpdateRules.parseVersion("""{"versionCode":3,"versionName":"1.0","sha256":"xyz"}""")!!.sha256)
    }

    @Test fun anOlderReleaseComesFromGithubsApi() {
        val json = """{"tag_name":"v1.52","draft":false,"prerelease":false,"assets":[{"name":"navi.apk"},{"name":"navi-v1.52.apk"},{"name":"SHA256SUMS"}]}"""
        val r = UpdateRules.parseGithubRelease(json)!!
        assertEquals(0L, r.versionCode)
        assertEquals("1.52", r.versionName)
        assertEquals("navi-v1.52.apk", r.apk)
        assertNull(UpdateRules.parseGithubRelease("""{"tag_name":"v1.52","assets":[{"name":"navi.apk"}]}"""))
        assertNull(UpdateRules.parseGithubRelease("""{"tag_name":"v1.52","prerelease":true,"assets":[{"name":"navi-v1.52.apk"}]}"""))
    }

    @Test fun sha256SumsNameEachFile() {
        val b = "b".repeat(64)
        val sums = "$hash  navi-v1.52.apk\n$b *navi.apk\n"
        assertEquals(hash, UpdateRules.sumOf(sums, "navi-v1.52.apk"))
        assertEquals(b, UpdateRules.sumOf(sums, "navi.apk"))
        assertNull(UpdateRules.sumOf(sums, "version.json"))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", UpdateRules.sha256("abc".toByteArray()))
    }

    @Test fun versionNamesCompareAsNumbers() {
        assertTrue(UpdateRules.compareNames("1.10", "1.9") > 0)
        assertEquals(0, UpdateRules.compareNames("v1.53", "1.53"))
        assertEquals(0, UpdateRules.compareNames("1.0", "1"))
        assertTrue(UpdateRules.compareNames("0.52", "1.1234") < 0)
    }

    @Test fun onlyAHigherVersionCodeIsAnUpdate() {
        val r = Release(1200, "1.53", "v1.53", "navi-v1.53.apk", hash)
        assertTrue(UpdateRules.isNewer(r, 1199, "1.52"))
        assertFalse(UpdateRules.isNewer(r, 1200, "1.53"))
        // A local build (versionName 1.<commits>) with a higher code: no downgrade.
        assertFalse(UpdateRules.isNewer(r, 1300, "1.300"))
        // Without a code (an older release): the tag against the name.
        val old = Release(0, "1.53", "v1.53", "navi-v1.53.apk", null)
        assertTrue(UpdateRules.isNewer(old, 1300, "1.52"))
        assertFalse(UpdateRules.isNewer(old, 1300, "1.53"))
    }

    @Test fun aCheckADayAtMostAndNotRightAfterAFailure() {
        val now = 1_790_000_000_000L
        val h = 3600_000L
        assertTrue(UpdateRules.checkDue(now, 0L, 0L))
        assertFalse(UpdateRules.checkDue(now, now - 23 * h, 0L))
        assertTrue(UpdateRules.checkDue(now, now - 24 * h, 0L))
        assertFalse(UpdateRules.checkDue(now, now - 30 * h, now - h))
        assertTrue(UpdateRules.checkDue(now, now - 30 * h, now - 3 * h))
        // A clock set back: asked again rather than never.
        assertTrue(UpdateRules.checkDue(now, now + 48 * h, 0L))
    }

    @Test fun theSignerMustBeNavisOrOneItRotatedFrom() {
        val debug = "d".repeat(64)
        val release = "e".repeat(64)
        val other = "f".repeat(64)
        // Same key.
        assertTrue(UpdateRules.signerAccepted(listOf(release), listOf(release), listOf(debug, release)))
        // Installed with the old debug key, the new APK proves the rotation to the release key.
        assertTrue(UpdateRules.signerAccepted(listOf(debug), listOf(release), listOf(debug, release)))
        // A debug-signed APK over a release-signed Navi: no.
        assertFalse(UpdateRules.signerAccepted(listOf(release), listOf(debug), listOf(debug)))
        assertFalse(UpdateRules.signerAccepted(listOf(release), listOf(other), emptyList()))
        assertFalse(UpdateRules.signerAccepted(emptyList(), listOf(release), emptyList()))
        assertFalse(UpdateRules.signerAccepted(listOf(release), emptyList(), listOf(release)))
        // Several signers: exactly the same set.
        assertTrue(UpdateRules.signerAccepted(listOf(release, other), listOf(other, release), emptyList()))
        assertFalse(UpdateRules.signerAccepted(listOf(release, other), listOf(release), listOf(release, other)))
    }

    @Test fun theQuietestWayFirst() {
        fun path(shell: Boolean = false, sdk: Int = 31, may: Boolean = false, self: Boolean = false, ask: Boolean = true) =
            UpdateRules.installPath(shell, sdk, may, self, ask)
        assertEquals(InstallPath.SHELL, path(shell = true))
        assertEquals(InstallPath.SHELL, path(shell = true, may = true, self = true))
        assertEquals(InstallPath.SILENT, path(may = true, self = true))
        assertEquals(InstallPath.CONFIRM, path(may = true, self = false))
        assertEquals(InstallPath.CONFIRM, path(sdk = 30, may = true, self = true))
        assertEquals(InstallPath.ALLOW_FIRST, path(may = false, self = true))
        assertEquals(InstallPath.DOWNLOADER, path(ask = false))
        assertTrue(InstallPath.SHELL.silent && InstallPath.SILENT.silent)
        assertFalse(InstallPath.CONFIRM.silent || InstallPath.ALLOW_FIRST.silent || InstallPath.DOWNLOADER.silent)
    }

    @Test fun theMomentIsQuietAndNobodyIsThere() {
        val quiet = UpdateRules.QUIET_MS
        fun m(front: Boolean = true, sub: Boolean = false, player: Boolean = false, audio: Boolean = false, since: Long = quiet) =
            UpdateRules.installMoment(Moment(front, sub, player, audio, since))
        // In front on a page, ten minutes without a key.
        assertTrue(m())
        assertFalse(m(since = quiet - 1))
        // Never over the wizard, a setup or a question.
        assertFalse(m(sub = true))
        // Behind another app or the TV's screens for ten minutes: a subpage left behind does not matter.
        assertTrue(m(front = false, sub = true))
        // Something plays: Navi's player, or any sound on the box (a film in another app, music).
        assertFalse(m(player = true))
        assertFalse(m(audio = true))
        assertFalse(m(front = false, audio = true))
    }

    @Test fun theShellsCommands() {
        assertEquals("head -c 123 > /data/local/tmp/navi-update.apk && sha256sum /data/local/tmp/navi-update.apk", UpdateRules.shellReceive(123))
        val install = UpdateRules.shellInstall("ch.pburkhalter.navitv", relaunch = true)
        assertTrue(install.startsWith("setsid sh -c 'pm install -r -i ch.pburkhalter.navitv /data/local/tmp/navi-update.apk"))
        // Back on Start only after a successful install; detached from adb and Navi's process.
        assertTrue(install.contains("2>&1 && am start -n ch.pburkhalter.navitv/.MainActivity"))
        assertTrue(install.endsWith("< /dev/null > /dev/null 2>&1 &"))
        assertFalse(UpdateRules.shellInstall("ch.pburkhalter.navitv", relaunch = false).contains("am start"))
        assertEquals(hash, UpdateRules.shellSum("$hash  /data/local/tmp/navi-update.apk\n"))
        assertNull(UpdateRules.shellSum("head: No space left on device"))
    }

    @Test fun releaseFilesLiveUnderTheirTag() {
        assertEquals("https://github.com/o/r/releases/latest/download/version.json", UpdateRules.latestUrl("https://github.com/o/r/", "version.json"))
        assertEquals("http://10.0.2.2:8799/releases/download/v2/navi-v2.apk", UpdateRules.fileUrl("http://10.0.2.2:8799", "v2", "navi-v2.apk"))
    }
}
