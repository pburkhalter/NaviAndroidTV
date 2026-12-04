package ch.pburkhalter.navitv.plugin.swisscomtv

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.LiveTv
import ch.pburkhalter.navitv.core.NowNext
import ch.pburkhalter.navitv.core.PhoneStep
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.Tool
import ch.pburkhalter.navitv.core.ToolError
import ch.pburkhalter.navitv.core.ToolParam
import ch.pburkhalter.navitv.core.TvChannel
import ch.pburkhalter.navitv.core.TvProgram
import ch.pburkhalter.navitv.core.net.objects
import ch.pburkhalter.navitv.core.net.str
import ch.pburkhalter.navitv.core.t
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/**
 * Live TV of the Swisscom TV box (blue TV, sold as Wingo TV), played by the box's own Swisscom UI app
 * (`com.swisscom.aot.ui`):
 *
 * - **Channels:** config `plugins.swisscomtv.channels` = `[{id, number, name}]`; without it the owner's Wingo lineup
 *   ([PRESET]). Ids are Swisscom catalogue ids (the same ids the public TV guide uses, see [Epg]).
 * - **Switching:** the app's own "companion path" intent (action `com.swisscom.tv.action.COMPANION_PATH`, extra
 *   `companionPath`), e.g. `/tv/start/channel/<id>`; path templates are overridable in `paths`. The TV is put on the
 *   box first ([PluginHost.showBox]). A cold Swisscom UI drops the intent ("Not yet ready to handle intents"; its
 *   start-up only runs while its activity is in front, measured 2026-11-21): with the box shell Navi watches the app's
 *   two log lines for a drop, waits for `setReady(true)` and sends the path again; without the shell it resends once
 *   after [RESEND_MS] when the app may have been cold.
 * - **Logos:** Swisscom's public logo files (the same artwork the box keeps), template `logo` with `iconType`/`iconSize`.
 *   The box's own copies sit behind the TV library's file provider (permission `READ_CONTENT`, protection level
 *   normal, declared in the manifest and granted): readable in principle, but their file names come from a ZIP the
 *   library downloads with the Swisscom session, so no path is known (tested 2026-11-21). A known one can be set as
 *   a content:// template in `logo`.
 * - **Programme guide:** [Epg] (public TV guide of Swisscom): now/next and windows of a few hours, only while Watch
 *   is visible (or a client asks `/api/v1/tv/guide`), cached.
 *
 * Never binds com.swisscom.* services (one hands out the Swisscom session token) and never reads Swisscom's private
 * databases or settings providers.
 */
class SwisscomTvPlugin : LiveTv {
    override val id = ID
    override val name get() = t("swisscomtv.name")
    override val description get() = t("swisscomtv.description")
    override val appPackage: String get() = s.optString("app", APP_PKG)

    private lateinit var host: PluginHost
    private val s get() = host.settings(id)
    private val epg by lazy { Epg(host.context) { s } }

    @Volatile private var lastSent = 0L
    @Volatile private var generation = 0
    @Volatile private var installed: Boolean? = null
    @Volatile private var installedAt = 0L

    override fun init(host: PluginHost) {
        this.host = host
        // Asked on a worker at once: the UI's first status() (Start's destinations) finds the answer.
        Bg.io.execute { checkInstalled() }
    }

    // ---- status ---------------------------------------------------------------------------------------------------

    private val component get() = ComponentName(appPackage, s.optString("activity", APP_ACTIVITY))

    /**
     * The Swisscom UI is installed: the last answer of the package manager (a binder call), asked again on a worker when
     * it is a minute old, so status() on the main thread never waits for it; only a call before the first answer asks
     * itself.
     */
    private fun appInstalled(): Boolean {
        val known = installed ?: return checkInstalled()
        if (SystemClock.uptimeMillis() - installedAt >= 60_000 && !checking) {
            checking = true
            Bg.io.execute { try { checkInstalled() } finally { checking = false } }
        }
        return known
    }

    @Volatile private var checking = false

    private fun checkInstalled(): Boolean {
        val ok = try { host.context.packageManager.getActivityInfo(component, 0); true } catch (e: Exception) { false }
        installed = ok
        installedAt = SystemClock.uptimeMillis()
        return ok
    }

    override fun status() = if (appInstalled()) PluginStatus(true, t("swisscomtv.status.ready", channels().size))
        else PluginStatus(false, t("swisscomtv.status.no_app"), t("plugin.short.app_missing"))

    // ---- channels -------------------------------------------------------------------------------------------------

    override fun channels(): List<TvChannel> = channels(s)

    private fun channels(st: JSONObject): List<TvChannel> {
        val arr = st.optJSONArray("channels") ?: return PRESET
        return arr.objects().mapNotNull { o ->
            val cid = o.str("id") ?: return@mapNotNull null
            TvChannel(cid, o.optInt("number", 0), o.str("name") ?: cid)
        }.sortedBy { if (it.number > 0) it.number else Int.MAX_VALUE }
    }

    /**
     * Changes the channel list in one step (read, change, write under the config lock: two phone inputs at once
     * must not lose one). Returns what [change] returned; null leaves the list as it is.
     */
    private fun <T : Any> editChannels(change: (List<TvChannel>) -> Pair<List<TvChannel>, T>?): T? {
        var out: T? = null
        host.editSettings(id) { st ->
            val (list, result) = change(channels(st)) ?: return@editSettings
            st.put("channels", JSONArray().apply {
                for (c in list.sortedBy { if (it.number > 0) it.number else Int.MAX_VALUE })
                    put(JSONObject().put("id", c.id).put("number", c.number).put("name", c.name))
            })
            out = result
        }
        return out
    }

    /** Swisscom's public logo (template `logo`, also content:// URIs; "none" = names only). */
    override fun logo(channel: TvChannel): String? {
        val tpl = s.optString("logo").ifEmpty { Epg.LOGO }
        if (tpl == "none") return null
        return tpl.replace("{id}", Uri.encode(channel.id))
            .replace("{type}", s.optString("iconType", "image_7"))
            .replace("{size}", s.optString("iconSize", "W176"))
    }

    /** A channel by name, number or "id:<n>"; null when nothing matches. */
    fun find(query: String): TvChannel? {
        val q = query.trim()
        val all = channels()
        if (q.startsWith("id:", ignoreCase = true)) {
            val cid = q.substring(3).trim()
            return all.firstOrNull { it.id == cid } ?: TvChannel(cid, 0, cid)
        }
        q.toIntOrNull()?.let { n -> return all.firstOrNull { it.number == n } }
        val k = norm(q)
        if (k.isEmpty()) return null
        return all.firstOrNull { norm(it.name) == k }
            ?: all.firstOrNull { norm(it.name).startsWith(k) }
            ?: all.firstOrNull { norm(it.name).contains(k) }
            ?: epg.lineup().firstOrNull { norm(it.name) == k }
    }

    // ---- playback -------------------------------------------------------------------------------------------------

    private fun path(kind: String, value: Any? = null): String {
        val tpl = s.optJSONObject("paths")?.optString(kind)?.ifEmpty { null } ?: PATHS.getValue(kind)
        return tpl.replace("{id}", value?.toString().orEmpty()).replace("{n}", value?.toString().orEmpty())
    }

    override fun play(channel: TvChannel) {
        send(path("channel", channel.id))
        remember(channel.id, System.currentTimeMillis())
    }

    /** Blocking. Starts the channel at lineup position [number] (also positions outside [channels]; its MCP tool). */
    private fun playNumber(number: Int) {
        send(path("number", number))
        channels().firstOrNull { it.number == number }?.let { remember(it.id, System.currentTimeMillis()) }
    }

    // ---- the channel watched last ---------------------------------------------------------------------------------

    /**
     * The channel watched last: the one Navi started (settings `lastChannel`, `lastChannelAt`), or a newer one the
     * Swisscom UI tuned itself (the remote's own zapping), read from its log through the box shell ([tunedOnBox]).
     */
    override fun lastChannel(): String? {
        val tuned = if (host.shellReady) tunedOnBox() else null
        if (tuned != null && tuned.second > s.optLong("lastChannelAt")) {
            remember(tuned.first, tuned.second)
            return tuned.first
        }
        return s.optString("lastChannel").ifEmpty { null }
    }

    private fun remember(cid: String, at: Long) {
        if (s.optString("lastChannel") == cid && s.optLong("lastChannelAt") >= at) return
        host.editSettings(id) { it.put("lastChannel", cid).put("lastChannelAt", at) }
    }

    /**
     * The newest live channel the Swisscom UI tuned and when (epoch ms), from its log: after every live tune it logs
     * `tl.ConferenceModeHelper … loadUniversalSport(broadcast=…, channelId=<id>` (measured 2026-12-04; the info
     * banner's `current line-up channelId` comes while zapping through, before the tune, so it is not used). Null when
     * the line is not in the log (it rotates) or the shell fails. One shell call of one tag, ≈ 0.5 s; a worker only.
     */
    private fun tunedOnBox(): Pair<String, Long>? {
        val out = try { host.shell(TUNED_SCRIPT, authWaitMs = 500) } catch (e: Exception) {
            Log.d(TAG, "last channel: ${e.message}")
            return null
        }
        return parseTuned(out)
    }

    override fun resumeLive() = send(path("live"))

    /** Any companion path, e.g. "/tvguide" (tool `navi_tv_live`). */
    fun open(kind: String) = send(path(kind))

    private fun intent(path: String) = Intent(ACTION).setComponent(component)
        .setData(Uri.parse("content://${host.context.packageName}/swisscom"))
        .putExtra(EXTRA_PATH, path)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun start(path: String) = host.context.startActivity(intent(path))

    /**
     * Blocking (the TV switch to the box). Sends [path]; a cold Swisscom UI is handled in the background: a newer
     * send cancels the follow-up of an older one.
     */
    private fun send(path: String) {
        // A worker: asked now, not the answer of up to a minute ago.
        if (!checkInstalled()) throw IOException(t("swisscomtv.error.no_app"))
        host.showBox()
        val since = System.currentTimeMillis()
        val gen = ++generation
        val shell = host.shellReady
        val maybeCold = lastSent == 0L || SystemClock.elapsedRealtime() - lastSent > COLD_AFTER_MS
        lastSent = SystemClock.elapsedRealtime()
        start(path)
        Log.i(TAG, "sent $path (shell $shell)")
        when {
            shell -> Bg.flows.execute { followUp(path, since, gen, maybeCold) }
            maybeCold -> Bg.main.postDelayed({ if (gen == generation) { Log.i(TAG, "resend $path"); start(path) } }, RESEND_MS)
        }
    }

    /**
     * Watches the Swisscom UI's log since [since] (box shell): was the path handled or dropped because the app was
     * still starting? After a drop: wait for its `setReady(true)`, then send once more.
     */
    private fun followUp(path: String, since: Long, gen: Int, maybeCold: Boolean) {
        val out = try { host.shell(watchScript(since), authWaitMs = 1500) } catch (e: Exception) {
            Log.d(TAG, "watch failed: ${e.message}")
            return
        }
        val result = Regex("intent=(\\w+)").find(out)?.groupValues?.get(1) ?: "none"
        Log.i(TAG, "path $path: $result${if (out.contains(" ready")) ", app ready" else ""}")
        if (gen != generation) return
        when (result) {
            "dropped" -> if (out.contains(" ready")) {
                Thread.sleep(READY_SETTLE_MS)
                if (gen == generation) { Log.i(TAG, "resend $path after the cold start"); start(path) }
            }
            // No log line at all (another app version): as without the shell, one resend when it may have been cold.
            "none" -> if (maybeCold) {
                Thread.sleep(RESEND_MS / 2)
                if (gen == generation) { Log.i(TAG, "resend $path"); start(path) }
            }
        }
    }

    /**
     * One shell call that prints a dot every poll (keeps the local adb read alive) and ends with "intent=handled",
     * "intent=dropped" (+ " ready" or " timeout") or "intent=none". Reads only two tags of the Swisscom UI's log.
     */
    private fun watchScript(since: Long): String {
        val t = String.format(Locale.ROOT, "%d.%03d", since / 1000, since % 1000)
        return """
            T=$t; r=none; i=0
            while [ ${'$'}i -lt 16 ]; do
              o=${'$'}(logcat -d -T ${'$'}T -s ui.MainActivity:I 2>/dev/null)
              case "${'$'}o" in *"Not yet ready"*) r=dropped; break;; *handleCompanionPathIntent*) r=handled;; esac
              if [ ${'$'}r = handled ]; then sleep 0.3
                case "${'$'}(logcat -d -T ${'$'}T -s ui.MainActivity:I 2>/dev/null)" in *"Not yet ready"*) r=dropped;; esac; break; fi
              sleep 0.25; i=${'$'}((i+1)); echo -n .
            done
            echo " intent=${'$'}r"
            if [ ${'$'}r = dropped ]; then i=0
              while [ ${'$'}i -lt 60 ]; do
                case "${'$'}(logcat -d -T ${'$'}T -s ui.ApplicationModel:I 2>/dev/null)" in *"setReady(true)"*) echo " ready"; exit 0;; esac
                sleep 0.5; i=${'$'}((i+1)); echo -n .
              done
              echo " timeout"
            fi
        """.trimIndent()
    }

    // ---- programme guide ------------------------------------------------------------------------------------------

    override fun nowNext(ids: List<String>): Map<String, NowNext> =
        if (s.optBoolean("epg", true)) epg.nowNext(ids) else emptyMap()

    override fun guide(ids: List<String>, from: Long, to: Long): Map<String, List<TvProgram>> =
        if (s.optBoolean("epg", true)) epg.window(ids, from, to) else emptyMap()

    // ---- phone setup ----------------------------------------------------------------------------------------------

    override fun phoneSteps(): List<PhoneStep> {
        val list = channels()
        val steps = ArrayList<PhoneStep>()
        steps += PhoneStep.Done(t("swisscomtv.phone.count", list.size, if (s.has("channels")) t("swisscomtv.phone.own") else t("swisscomtv.phone.preset")))
        steps += PhoneStep.Text(list.joinToString(" · ") { "${it.number} ${it.name}" })
        steps += PhoneStep.Input("add", t("swisscomtv.phone.add"), hint = t("swisscomtv.phone.add_hint"))
        steps += PhoneStep.Input("remove", t("swisscomtv.phone.remove"), hint = t("swisscomtv.phone.remove_hint"))
        if (s.has("channels")) steps += PhoneStep.Action("reset", t("swisscomtv.phone.reset"))
        steps += PhoneStep.Action("epg", if (s.optBoolean("epg", true)) t("swisscomtv.phone.epg_off") else t("swisscomtv.phone.epg_on"))
        steps += PhoneStep.Text(t("swisscomtv.phone.epg_note"))
        return steps
    }

    override fun phoneInput(key: String, value: String): String? {
        when (key) {
            "add" -> {
                // "<number> <id> <name>", "<number> id:<id> <name>", or "<number> <name>" (id looked up in the public lineup).
                val m = Regex("^(\\d{1,4})\\s+(?:id:)?(\\d{1,6})\\s+(.+)$").find(value.trim())
                val c = if (m != null) TvChannel(m.groupValues[2], m.groupValues[1].toInt(), m.groupValues[3].trim())
                else {
                    val m2 = Regex("^(\\d{1,4})\\s+(.+)$").find(value.trim()) ?: return t("swisscomtv.error.add_format")
                    val hit = epg.lineup().firstOrNull { norm(it.name) == norm(m2.groupValues[2]) }
                        ?: return t("swisscomtv.error.not_in_lineup", m2.groupValues[2])
                    TvChannel(hit.id, m2.groupValues[1].toInt(), hit.name)
                }
                editChannels { all -> all.filter { it.number != c.number && it.id != c.id } + c to Unit }
            }
            "remove" -> {
                val q = value.trim()
                editChannels { all ->
                    val hit = all.firstOrNull { it.number.toString() == q } ?: all.firstOrNull { norm(it.name) == norm(q) }
                    hit?.let { all - it to Unit }
                } ?: return t("swisscomtv.error.no_channel", q)
            }
            "reset" -> host.editSettings(id) { it.remove("channels") }
            "epg" -> host.editSettings(id) { it.put("epg", !it.optBoolean("epg", true)) }
        }
        return null
    }

    // ---- tools (MCP / REST) ---------------------------------------------------------------------------------------

    override fun tools() = listOf(
        Tool("navi_tv_channel", "Switches live TV on the TV box (Swisscom/Wingo) to a channel: its name (e.g. 'SRF 1'), its number " +
            "in the lineup (e.g. '2') or 'id:<Swisscom id>'. Also puts the TV on the box.",
            listOf(ToolParam("channel", "Channel name, number or id:<n>"))) { a ->
            val q = a.optString("channel").trim()
            if (q.isEmpty()) throw ToolError("channel missing")
            val c = find(q)
            when {
                c != null -> { play(c); "Playing ${c.name}${if (c.number > 0) " (${c.number})" else ""}." }
                q.toIntOrNull() != null -> { playNumber(q.toInt()); "Playing channel number $q." }
                else -> throw ToolError("No channel '$q'. Channels: ${channels().joinToString { "${it.number} ${it.name}" }}")
            }
        },
        Tool("navi_tv_channels", "The live TV channels shown in Navi (number, name, Swisscom id) with what is on now and next " +
            "when the programme guide is available; the channel watched last has last=true.", emptyList()) { _ ->
            val list = channels()
            val last = lastChannel()
            val guide = try { nowNext(list.map { it.id }) } catch (e: Exception) { emptyMap() }
            val now = System.currentTimeMillis()
            JSONArray().apply {
                for (c in list) {
                    val o = JSONObject().put("number", c.number).put("name", c.name).put("id", c.id)
                    if (c.id == last) o.put("last", true)
                    guide[c.id]?.let { g ->
                        g.at(now)?.let { o.put("now", JSONObject().put("title", it.title).put("start", iso(it.start)).put("end", iso(it.end))) }
                        g.next?.takeIf { it !== g.at(now) }?.let { o.put("next", JSONObject().put("title", it.title).put("start", iso(it.start))) }
                    }
                    put(o)
                }
            }
        },
        Tool("navi_tv_live", "Live TV on the TV box: 'live' resumes the last channel (default); also 'guide' (TV guide), 'next' or " +
            "'previous' channel, 'recordings', 'home' (Swisscom start page).",
            listOf(ToolParam("action", "What to open", required = false, options = listOf("live", "guide", "next", "previous", "recordings", "home")))) { a ->
            val kind = a.optString("action").ifEmpty { "live" }
            if (kind !in PATHS) throw ToolError("action: ${PATHS.keys.filter { it != "channel" && it != "number" }.joinToString()}")
            open(kind)
            "Live TV: $kind."
        },
    )

    private fun iso(ms: Long) = java.time.Instant.ofEpochMilli(ms).toString()

    companion object {
        const val ID = "swisscomtv"
        private const val TAG = "NaviSwisscomTv"
        /** The Swisscom UI's last live tune ([tunedOnBox]): one tag of its log with epoch times, its newest line. */
        private const val TUNED_SCRIPT =
            "logcat -d -v epoch -s tl.ConferenceModeHelper:I 2>/dev/null | grep 'loadUniversalSport(' | tail -n 1"
        private val TUNED = Regex("(\\d+)\\.(\\d{3})\\s.*loadUniversalSport\\(.*channelId=(\\w+)")

        /** The channel id and its time (epoch ms) of the newest tune line in [log] (`logcat -v epoch`), or null. */
        internal fun parseTuned(log: String): Pair<String, Long>? {
            val m = TUNED.findAll(log).lastOrNull() ?: return null
            return m.groupValues[3] to (m.groupValues[1].toLong() * 1000 + m.groupValues[2].toLong())
        }
        const val APP_PKG = "com.swisscom.aot.ui"
        const val APP_ACTIVITY = "com.swisscom.aot.ui.app.activities.MainActivity"
        private const val ACTION = "com.swisscom.tv.action.COMPANION_PATH"
        private const val EXTRA_PATH = "companionPath"
        /** Without the box shell: resend after this long when the app may have been cold. */
        private const val RESEND_MS = 8000L
        /** The box kills the Swisscom UI in the background after a while (low RAM): after this, assume cold. */
        private const val COLD_AFTER_MS = 10 * 60_000L
        /** After `setReady(true)` the app still sets up its managers (≈ 1 s measured). */
        private const val READY_SETTLE_MS = 1500L

        /** Companion paths of the Swisscom UI (overridable in config `paths`). */
        val PATHS = mapOf(
            "channel" to "/tv/start/channel/{id}",
            "number" to "/channel/position/{n}",
            "live" to "/tv/live",
            "guide" to "/tvguide",
            "next" to "/channel/zapp/next",
            "previous" to "/channel/zapp/previous",
            "recordings" to "/recordings",
            "home" to "/home",
        )

        /** The owner's Wingo lineup (number, Swisscom id, name), read on the box on 2026-11-21. */
        val PRESET: List<TvChannel> = listOf(
            1 to "399" to "SRF 1", 2 to "401" to "SRF zwei", 3 to "400" to "SRF info", 4 to "25" to "Das Erste", 5 to "656" to "ZDF",
            6 to "303" to "ORF 1", 7 to "360" to "RTL", 8 to "322" to "ProSieben", 9 to "375" to "SAT.1", 12 to "1221" to "blue Zoom D",
            13 to "4" to "3+", 14 to "325" to "Puls 8", 15 to "634" to "3+ Adrenalin", 16 to "7" to "3+ Movies", 17 to "1223" to "SWISS1",
            18 to "8" to "3+ Series", 19 to "665" to "3+ Emotion", 20 to "374" to "3+ Focus", 21 to "1469" to "3+ Crime", 23 to "405" to "Star TV",
        ).map { (a, name) -> TvChannel(a.second, a.first, name) }

        /** "SRF zwei" → "srf2": lower case, no spaces or punctuation (except +), German number words as digits. */
        fun norm(s: String): String {
            var k = s.lowercase(Locale.ROOT)
            for ((w, d) in listOf("eins" to "1", "zwei" to "2", "drei" to "3", "vier" to "4", "sieben" to "7")) k = k.replace(w, d)
            return k.filter { it.isLetterOrDigit() || it == '+' }
        }
    }
}
