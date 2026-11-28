package ch.pburkhalter.navitv.ui.pages

import ch.pburkhalter.navitv.settings.SettingItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** A settings category's list (docs/design.md → Einstellungen): rows, the notes for the panel, note rows. */
class CategoryEntriesTest {
    private fun toggle(label: String) = SettingItem.Toggle(label, get = { false }) {}

    private fun shape(items: List<SettingItem>): List<String> = categoryEntries(items).map { e ->
        when (val i = e.item) {
            is SettingItem.Heading -> "# ${i.text}"
            is SettingItem.Note -> "note ${i.text} [${e.section}]"
            is SettingItem.Toggle -> "row ${i.label} [${e.section}] ${e.note}".trimEnd()
            is SettingItem.Action -> "row ${i.label} [${e.section}] ${e.note}".trimEnd()
            else -> "?"
        }
    }

    @Test fun notesGoToThePanelOfTheirSectionsRows() {
        val items = listOf(
            SettingItem.Heading("Steuerung"), SettingItem.Note("Wer darf."), SettingItem.Note("Sofort."),
            toggle("REST"), toggle("MCP"),
            SettingItem.Heading("Klänge"), toggle("Effekte"),
        )
        assertEquals(listOf(
            "# Steuerung", "row REST [Steuerung] Wer darf. Sofort.", "row MCP [Steuerung] Wer darf. Sofort.",
            "# Klänge", "row Effekte [Klänge]",
        ), shape(items))
    }

    @Test fun aSectionOfNotesAloneListsThemAsRows() {
        // „Externe Quellen“ without sources, Zugänge without paired devices, the licences as the last section.
        val items = listOf(
            SettingItem.Heading("Externe Quellen"), SettingItem.Note("Konsolen erscheinen auf Spielen."), SettingItem.Note("Noch keine Quellen."),
            SettingItem.Heading("Zugänge"), SettingItem.Note("Geräte, die Navi bedienen."), toggle("Handy"),
            SettingItem.Heading("Open Source"), SettingItem.Note("Tailscale: BSD-3-Clause"),
        )
        assertEquals(listOf(
            "# Externe Quellen", "note Konsolen erscheinen auf Spielen. [Externe Quellen]", "note Noch keine Quellen. [Externe Quellen]",
            "# Zugänge", "row Handy [Zugänge] Geräte, die Navi bedienen.",
            "# Open Source", "note Tailscale: BSD-3-Clause [Open Source]",
        ), shape(items))
    }

    @Test fun actionsThatDoNotApplyAreLeftOutAndDoNotCountAsRows() {
        val restart = SettingItem.Action("Jetzt neu starten", visible = { false }) {}
        val open = SettingItem.Action("Öffnen") {}
        val items = listOf(SettingItem.Heading("Sprache"), SettingItem.Note("Gilt nach einem Neustart."), restart, SettingItem.Heading("Mehr"), open)
        assertEquals(listOf("# Sprache", "note Gilt nach einem Neustart. [Sprache]", "# Mehr", "row Öffnen [Mehr]"), shape(items))
    }

    @Test fun entriesKeepTheirPlaceInTheItems() {
        val items = listOf(SettingItem.Heading("A"), SettingItem.Note("n"), toggle("t"), SettingItem.Heading("B"), SettingItem.Note("m"))
        val entries = categoryEntries(items)
        assertEquals(listOf(0, 2, 3, 4), entries.map { it.index })
        entries.forEach { assertSame(items[it.index], it.item) }
    }
}
