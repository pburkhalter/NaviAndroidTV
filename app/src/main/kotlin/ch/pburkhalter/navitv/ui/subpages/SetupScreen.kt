package ch.pburkhalter.navitv.ui.subpages

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.api.ShareApk
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.core.Plugin
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.nav.Routes
import ch.pburkhalter.navitv.ui.Grid
import ch.pburkhalter.navitv.ui.PillButton
import ch.pburkhalter.navitv.ui.SetupPanel
import ch.pburkhalter.navitv.ui.dp
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.PageLayout

/** A page that renders a [SetupFlow] in a [SetupPanel]: a plugin's setup, or the phone setup page with QR code. */
class SetupScreen(
    act: PageActivity, override val key: String, title: String, subtitle: String, icon: Int,
    private val flow: () -> SetupFlow?,
) : SubpageScreen(act) {
    constructor(act: PageActivity, plugin: Plugin) :
        this(act, Routes.flow(plugin.id), t("setup.plugin_title", plugin.name), plugin.description, R.drawable.ic_link, { plugin.setup() })

    /** The phone page for one service (`phone:<anchor>`): one per request, not kept. */
    override val oneShot = key.startsWith("phone:")

    override val pathTitle: String = title
    private val header = SubHeader(act, title, subtitle, icon) { act.back() }
    private val panel = SetupPanel(act) { act.fairy.wake() }
    private val again = PillButton(act, t("common.again"), R.drawable.ic_refresh, 52, 17f).apply {
        fairyAnchorX = 1f; fairyAnchorY = 0f; fairyScale = 0.5f
        onClick = { start() }
    }

    override val root: View = PageLayout(act).apply {
        addView(header, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = Grid.EDGE.dp; topMargin = SubHeader.TOP.dp })
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(panel, LinearLayout.LayoutParams(-1, -2))
            addView(again, LinearLayout.LayoutParams(-2, -2).apply { topMargin = 16.dp })
        }
        // Below the header (a panel with a QR code is tall; centring it pushed it into the header).
        addView(col, FrameLayout.LayoutParams(-1, -2).apply { topMargin = 150.dp })
    }

    override fun defaultFocus(): View = panel.choiceFocus() ?: again

    override fun onShow() = start()

    /**
     * Left: the flow stops, and the phone page's PIN and the share code it may have shown stop working (they are not
     * valid for 30 minutes behind the person's back; the page makes new ones when it shows again).
     */
    override fun onHide() {
        panel.cancel()
        WebSetup.close()
        ShareApk.close()
    }

    private fun start() {
        val f = flow() ?: return
        panel.run(f) { again.requestFocus() }
    }
}
