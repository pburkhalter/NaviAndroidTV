package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.NotifyPanel

/**
 * Klar's bell list (draft b9): a light sheet under the bell over Klar's calm scrim; the focused row with the rim, the
 * filter and „Alle löschen“ with the light seam.
 */
@SuppressLint("ViewConstructor")
class ClearNotifyPanel(ctx: Context, th: Theme) : NotifyPanel(ctx, th) {
    override val sheetTop: Float get() = th.px(110f)
    override val veil: Int get() = th.scrim
    override val sheetWidth: Float get() = th.px(720f)
    override val sheetRadius: Float get() = th.px(28f)
}
