package ch.pburkhalter.navitv.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Two requests side by side: both answers once, in whichever order they come, cached ones at once. */
class BothTest {
    private val firsts = ArrayList<(String?) -> Unit>()
    private val seconds = ArrayList<(Int?) -> Unit>()
    private val got = ArrayList<Pair<String?, Int?>>()

    private fun ask() = both<String, Int>({ firsts += it }, { seconds += it }) { a, b -> got += a to b }

    @Test fun bothAreAskedBeforeEitherAnswers() {
        ask()
        assertEquals(1, firsts.size)
        assertEquals(1, seconds.size)
        assertTrue(got.isEmpty())
    }

    @Test fun theLaterAnswerHandsOnBoth() {
        ask()
        seconds[0](7)
        assertTrue(got.isEmpty())
        firsts[0]("x")
        assertEquals(listOf<Pair<String?, Int?>>("x" to 7), got)
    }

    @Test fun inTheOtherOrderToo() {
        ask()
        firsts[0]("x")
        seconds[0](7)
        assertEquals(listOf<Pair<String?, Int?>>("x" to 7), got)
    }

    @Test fun answersThatComeAtOnceAreHandedOnAtOnce() {
        both<String, Int>({ it("cached") }, { it(3) }) { a, b -> got += a to b }
        assertEquals(listOf<Pair<String?, Int?>>("cached" to 3), got)
    }

    @Test fun aFailureIsANullAnswer() {
        ask()
        firsts[0](null)
        seconds[0](null)
        assertEquals(listOf<Pair<String?, Int?>>(null to null), got)
    }

    @Test fun twoAsksDoNotMix() {
        ask()
        ask()
        firsts[1]("b")
        seconds[1](2)
        firsts[0]("a")
        seconds[0](1)
        assertEquals(listOf<Pair<String?, Int?>>("b" to 2, "a" to 1), got)
    }
}
