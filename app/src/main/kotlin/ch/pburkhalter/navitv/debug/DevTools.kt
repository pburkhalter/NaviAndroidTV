package ch.pburkhalter.navitv.debug

import android.app.Activity
import android.view.View

/**
 * The tools of Einstellungen → System → Entwicklung for an activity (config `debug`, all off by default): the
 * performance plate ([PerfOverlay]), the redrawn areas ([DirtyRegions]) and HWUI's overdraw view ([HwuiDebug]).
 * Two calls per activity, [attach] in onStart and [detach] in onStop; for the redrawn areas its root view group also
 * forwards `onDescendantInvalidated` to [DirtyRegions.damaged]. While a setting is off its tool registers nothing.
 */
object DevTools {
    /** [pageKey] and [pageRoot] name the shown page and its views for the plate (default: the activity, its window). */
    fun attach(act: Activity, pageKey: () -> String? = { act.javaClass.simpleName }, pageRoot: () -> View? = { act.window.decorView }) {
        HwuiDebug.init(act)
        PerfOverlay.attach(act, pageKey, pageRoot)
        DirtyRegions.attach(act)
    }

    fun detach(act: Activity) {
        PerfOverlay.detach(act)
        DirtyRegions.detach(act)
    }
}
