package ch.pburkhalter.navitv.content

/**
 * Two requests of the repositories asked side by side, [done] with both answers once the later one came (whichever it
 * is; a cached answer may come at once, inside the call). One after the other they cost two round trips to the library
 * before anything showed (Folgen's seasons, then its episodes; „Darstellung“'s genres, then its years). Main thread,
 * like the repositories' callbacks.
 */
fun <A, B> both(first: ((A?) -> Unit) -> Unit, second: ((B?) -> Unit) -> Unit, done: (A?, B?) -> Unit) {
    var a: A? = null
    var b: B? = null
    var left = 2
    first { a = it; if (--left == 0) done(a, b) }
    second { b = it; if (--left == 0) done(a, b) }
}
