package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.LiveTv
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.TvChannel
import ch.pburkhalter.navitv.core.TvProgram
import ch.pburkhalter.navitv.core.t

/**
 * Made-up live TV for the emulator (config `ui.demo`, with [DemoLibrary]): a few invented channels and a programme
 * guide that repeats every day, so Ansehen's Live-TV section can be reviewed without the operator's app. Playing a
 * channel only says which one would start.
 */
object DemoLiveTv : LiveTv {
    override val id = "demo-tv"
    override val name: String get() = t("demo.tv.name")
    override val description: String get() = t("demo.tv.name")

    override fun status() = PluginStatus(true, t("common.ready"))

    private val CHANNELS = listOf("Navi Eins", "Bergsicht", "Seeblick", "Nordlicht TV", "Kino Plus", "Doku", "Sport 24",
        "Kinderland", "Musik Live", "Wetter").mapIndexed { i, n -> TvChannel("demo${i + 1}", i + 1, n) }

    private val TITLES = listOf("Tagesrückblick", "Berge im Winter", "Die Seeuferstrasse", "Kochen am Abend", "Sternstunden",
        "Unterwegs im Tal", "Spätfilm: Echoes", "Nachrichten", "Quiz am Vorabend", "Musik der Nacht", "Wildes Hochmoor",
        "Das Wetter", "Talk am See", "Abenteuer Nordlicht")

    override fun channels(): List<TvChannel> = CHANNELS

    override fun logo(channel: TvChannel): String? = null

    /** The channel asked for last (in memory: the emulator shows Live-TV's „last watched“ follow it). */
    @Volatile private var last: String? = null

    /** No operator app on the emulator: the message says what would start (the launcher shows a failed start's text). */
    override fun play(channel: TvChannel) {
        last = channel.id
        throw UnsupportedOperationException(t("demo.tv.play", channel.name))
    }

    override fun lastChannel(): String? = last

    /** A made-up app (nothing is installed): the Apps page shows its tile as the live TV app's, with the guide's stage. */
    override val appPackage: String get() = APP

    /** No operator app on the emulator: the message says what would come back (the launcher shows it). */
    override fun resumeLive() {
        val c = CHANNELS.firstOrNull { it.id == last } ?: CHANNELS.first()
        throw UnsupportedOperationException(t("demo.tv.play", c.name))
    }

    /** The demo's live TV app (no package of that name exists). */
    const val APP = "ch.pburkhalter.navitv.demo.livetv"

    /**
     * Broadcasts of 30 … 120 minutes, a different rhythm per channel, in a cycle that runs from a fixed start: every
     * window of the guide shows the same broadcasts at the same times.
     */
    override fun guide(ids: List<String>, from: Long, to: Long): Map<String, List<TvProgram>> = ids.associateWith { id ->
        val c = CHANNELS.indexOfFirst { it.id == id }.coerceAtLeast(0)
        val out = ArrayList<TvProgram>()
        val anchor = -(c % 3) * HALF_HOUR / 3
        var t = anchor + Math.floorDiv(from - anchor, CYCLE) * CYCLE
        var k = c * 5
        while (t < to) {
            val len = HALF_HOUR * (1 + (k * 7 + c) % 4)
            if (t + len > from) out += TvProgram(TITLES[k % TITLES.size], t, t + len)
            t += len
            k++
        }
        out
    }

    private const val HALF_HOUR = 30 * 60_000L
    /** 28 broadcasts (lengths repeat every 4, titles every 14) take 70 half hours; then they start over. */
    private const val CYCLE = 70 * HALF_HOUR
}
