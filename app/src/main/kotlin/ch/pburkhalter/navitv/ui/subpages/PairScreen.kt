package ch.pburkhalter.navitv.ui.subpages

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.api.Pairing
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.nav.Routes
import ch.pburkhalter.navitv.ui.Colors
import ch.pburkhalter.navitv.ui.Fonts
import ch.pburkhalter.navitv.ui.Grid
import ch.pburkhalter.navitv.ui.PillButton
import ch.pburkhalter.navitv.ui.dp
import ch.pburkhalter.navitv.ui.label
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.PageLayout

/**
 * "<Device> wants to control Navi" — shown when an API client asks to pair. The code also appears on the client, so the
 * owner can check it is the right one. Allowing hands the client its own token (see [Pairing]).
 */
class PairScreen(act: PageActivity, private val id: String) : SubpageScreen(act) {
    override val key = Routes.pair(id)
    override val oneShot = true
    override val pathTitle: String get() = t("pair.title")

    private val req = Pairing.get(id)
    private val header = SubHeader(act, t("pair.title"), t("pair.subtitle"), R.drawable.ic_link) { act.back() }
    private val text = label(act, "", 20f, Fonts.medium).apply { setSingleLine(false); maxLines = 3; gravity = Gravity.CENTER }
    private val code = label(act, req?.code ?: "", 64f, Fonts.bold).apply { letterSpacing = 0.2f; gravity = Gravity.CENTER }
    private val hint = label(act, t("pair.hint"),
        15f, Fonts.regular, Colors.TEXT_DIM).apply { setSingleLine(false); maxLines = 3; gravity = Gravity.CENTER }
    private val allow = PillButton(act, t("pair.allow"), R.drawable.ic_check, 52, 17f).apply { minWidthDp = 180 }
    private val deny = PillButton(act, t("pair.deny"), R.drawable.ic_remove, 52, 17f).apply { minWidthDp = 180 }

    override val root: View = PageLayout(act).apply {
        addView(header, FrameLayout.LayoutParams(-2, -2).apply { leftMargin = Grid.EDGE.dp; topMargin = SubHeader.TOP.dp })
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(text, LinearLayout.LayoutParams(-1, -2))
            addView(code, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10.dp })
            addView(hint, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8.dp; leftMargin = 120.dp; rightMargin = 120.dp })
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                addView(allow)
                addView(deny, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (-16).dp })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 22.dp })
        }, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL).apply { topMargin = 40.dp })
    }

    init {
        // The fairy rests at the focused button's top right corner (as on the wizard and setup pages), not a button's
        // height above it, where the code and the hint are.
        for (b in listOf(allow, deny)) { b.fairyAnchorX = 1f; b.fairyAnchorY = 0f; b.fairyScale = 0.5f }
        text.text = if (req == null) t("pair.expired") else t("pair.request", req.name, req.remote)
        allow.visibility = if (req == null) View.GONE else View.VISIBLE
        allow.onClick = {
            // The client's token is written durably (fsync) on a worker; the client's poll sees it once stored, and the
            // fairy says so only then (a request that expired meanwhile, or a list that could not be written, is no pairing).
            val app = act.applicationContext
            val name = req?.name
            Bg.cpu.execute {
                val ok = Pairing.approve(app, id)
                Bg.main.post { act.say(if (ok) t("pair.done", name) else t("pair.failed"), 4) }
            }
            act.back()
        }
        deny.onClick = { Pairing.deny(id); act.back() }
    }

    override fun defaultFocus(): View = if (req == null) deny else allow

    override fun onBack(): Boolean { Pairing.deny(id); return false }
}
