package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.NotifyPanel

/**
 * Fokus's bell list (drafts b3–b6): the dark sheet straight under the header line, its right edge on the content edge,
 * over the page dimmed far (the header stays bright above it); rows fill white with dark text when focused.
 */
@SuppressLint("ViewConstructor")
class FocusNotifyPanel(ctx: Context, th: Theme) : NotifyPanel(ctx, th) {
    override val sheetTop: Float get() = th.px(112f)
    override val veil: Int get() = th.dim
    override val sheetWidth: Float get() = th.px(700f)
    override val sheetRadius: Float get() = th.px(20f)
}
