package ch.pburkhalter.navitv.theme

import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.ui.focus.FocusKit
import ch.pburkhalter.navitv.ui.pages.ClearKit

/**
 * The designs Navi offers (docs/designs.md), the one place that names their kits. Config `ui.design` picks one
 * ([CLEAR] by default, also for an unknown id), `ui.designMode` its brightness where it has [modes]; Einstellungen →
 * Aussehen switches both, which applies after a restart (like the language: tokens, baked backgrounds and glows are
 * built once per process). Each design's tokens and art live in `assets/designs/<id>/` ([Theme.get]).
 */
object Designs {
    const val CLEAR = "clear"
    const val FOCUS = "focus"
    const val DARK = "dark"
    const val LIGHT = "light"

    /**
     * A design: its id, texts (literal keys, the i18n key check greps them), its brightness modes (the first the
     * default; empty = one look), whether the fairy is on in a fresh setup of it, and the kit that builds its pages.
     */
    class Design(
        val id: String,
        val name: () -> String,
        val description: () -> String,
        val modes: List<String>,
        val fairyByDefault: Boolean,
        val kit: (Theme) -> DesignKit,
    )

    val all: List<Design> = listOf(
        // Owner 2026-12-11: the default preset is Klar with the fairy off (Einstellungen → Fee switches her on).
        Design(CLEAR, { t("design.clear") }, { t("design.clear_sub") }, emptyList(), false, ::ClearKit),
        // Owner 2026-12-01: „absolut minimal, content steht im Fokus“; dark and light, the fairy off unless switched on.
        Design(FOCUS, { t("design.focus") }, { t("design.focus_sub") }, listOf(DARK, LIGHT), false, ::FocusKit),
    )

    /** The design [id], or [CLEAR] for an unknown one. */
    fun byId(id: String?): Design = all.firstOrNull { it.id == id } ?: all[0]

    /** [mode] when design [d] has it, else its default ("" for a design with one look). */
    fun mode(d: Design, mode: String?): String = mode?.takeIf { it in d.modes } ?: d.modes.firstOrNull().orEmpty()

    fun modeName(mode: String): String = if (mode == LIGHT) t("design.mode.light") else t("design.mode.dark")
}
