package ch.pburkhalter.navitv.content

import android.content.Context
import ch.pburkhalter.navitv.core.PlayedTitle
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.SourceControl
import ch.pburkhalter.navitv.core.SourceInfo
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Images

/**
 * Made-up consoles for the emulator (config `ui.demo` while no source or game plugin is ready): the design's three
 * (05, 29: PlayStation 5 ready on HDMI 1, Nintendo Switch online on HDMI 2, Xbox off on HDMI 3) with what was played
 * last, in the design's colours, each title with one of the design's pictures (like the demo library's). Their inputs
 * are [DemoSources], so starting one runs the real flow. A fourth, a console Navi ships no picture for (Steam Deck on
 * HDMI 4), shows only with config `debug.demoConsoles` = 4 (adb/API: 1–4, default 3; Fokus's Spielen with one, two or
 * four consoles and its picture's fallback).
 */
object DemoGames {
    private val DAY = 24 * 3600_000L
    /** [art]: a picture the design names ([Images.ART]), in place of the game's cover. */
    private fun played(name: String, daysAgo: Int, art: String) =
        PlayedTitle(name.lowercase(), name, Images.ART + art, System.currentTimeMillis() - daysAgo * DAY, null)

    /** Every demo console; the pages get [shown]. */
    val all: List<Console> by lazy {
        listOf(
            Console("ps5", "PlayStation 5", "PS5", "HDMI 1", 0xFF152C56.toInt(), ConsoleState.READY,
                recent = listOf(played("Astro Bot", 1, "aurora"), played("Horizon", 3, "landscape")), sourceRef = "${DemoSources.id}:HDMI1"),
            Console("switch", "Nintendo Switch", "Switch", "HDMI 2", 0xFF49243E.toInt(), ConsoleState.ONLINE,
                playing = played("Sternenpfad", 0, "lake"), recent = listOf(played("Waldläufer", 2, Images.ART_TILE + 3)), caption = "",
                sourceRef = "${DemoSources.id}:HDMI2"),
            Console("xbox", "Xbox", "Xbox", "HDMI 3", 0xFF174137.toInt(), ConsoleState.OFF, caption = "", sourceRef = "${DemoSources.id}:HDMI3"),
            Console("deck", "Steam Deck", "Deck", "HDMI 4", 0xFF3A2F55.toInt(), ConsoleState.OFF,
                recent = listOf(played("Nordlicht", 12, "kitchen")), caption = "", sourceRef = "${DemoSources.id}:HDMI4"),
        )
    }

    /** The consoles the demo shows: the design's three, or as many as config `debug.demoConsoles` says (1–4). */
    fun shown(ctx: Context): List<Console> =
        all.take(Config.get(ctx).obj("debug").optInt("demoConsoles", DEFAULT_SHOWN).coerceIn(1, all.size))

    private const val DEFAULT_SHOWN = 3
}

/**
 * The demo consoles' TV inputs ("demo:HDMI1" …; [ch.pburkhalter.navitv.plugins.PluginRegistry.source] hands it out with
 * `ui.demo`): it answers like a TV, so the pages need no demo branch. Switching takes a moment, and the console that is
 * off sends no picture ("Kein Signal").
 */
object DemoSources : SourceControl {
    override val id = "demo"
    override val name = "Demo"
    override val description: String get() = t("demo.sources.name")

    override fun status() = PluginStatus(true, t("common.ready"))

    override fun sources(): List<SourceInfo> = DemoGames.all.map { SourceInfo(it.sourceRef.substringAfter(':'), it.name) }

    /** Blocking, like a TV that switches its input. */
    override fun activate(sourceId: String) = Thread.sleep(SWITCH_MS)

    override fun signal(sourceId: String): Boolean = DemoGames.all.firstOrNull { it.sourceRef == "$id:$sourceId" }?.state != ConsoleState.OFF

    private const val SWITCH_MS = 1500L
}
