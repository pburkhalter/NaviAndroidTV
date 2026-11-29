package ch.pburkhalter.navitv.settings

import ch.pburkhalter.navitv.core.t
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Einstellungen → Allgemein → Bereiche: one switch per area, written to `ui.navHide` (docs/navigation.md → Areas). */
class AreasRowsTest {
    private var hidden = listOf<String>()
    private val rows by lazy { SettingsModel.areas({ hidden }) { hidden = it } }
    private fun row(label: String) = rows.filterIsInstance<SettingItem.Toggle>().first { it.label == label }

    @Test fun headingNoteAndOneSwitchPerArea() {
        assertTrue((rows[0] as SettingItem.Heading).text == t("settings.section.areas"))
        assertTrue(rows[1] is SettingItem.Note)
        // No Für dich: it is a tab of Filme and Serien.
        assertEquals(listOf("watch.tab.live", "watch.tab.movies", "watch.tab.series", "watch.tab.requests", "watch.tab.apps",
            "nav.music", "nav.play", "nav.home").map { t(it) }, rows.filterIsInstance<SettingItem.Toggle>().map { it.label })
    }

    @Test fun switchingWritesNavHide() {
        val live = row(t("watch.tab.live"))
        assertTrue(live.get())
        live.set(false)
        assertEquals(listOf("live"), hidden)
        assertFalse(live.get())
        row(t("nav.play")).set(false)
        assertEquals(listOf("live", "play"), hidden)
        live.set(true)
        assertEquals(listOf("play"), hidden)
    }

    /** One that does not exist anyway says why (no live TV plugin, no library in a JVM test); a section says where it is. */
    @Test fun secondLines() {
        assertEquals(t("settings.areas.no_live"), row(t("watch.tab.live")).subtitle())
        assertEquals(t("settings.areas.no_library"), row(t("watch.tab.movies")).subtitle())
        assertEquals(t("settings.areas.in_watch"), row(t("watch.tab.apps")).subtitle())
        assertEquals("", row(t("nav.home")).subtitle())
    }
}
