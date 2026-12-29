package net.markdrew.biblebowl.server.game

import net.markdrew.biblebowl.api.PracticeKind
import net.markdrew.biblebowl.api.PracticeKind.DETAIL
import net.markdrew.biblebowl.api.PracticeKind.FILL_BLANK
import net.markdrew.biblebowl.api.PracticeKind.HEADING
import net.markdrew.biblebowl.api.PracticeKind.WHAT_HAPPENS
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ChooseQuestionsTest {

    private fun keys(kind: PracticeKind, count: Int) = (1..count).map { "${kind.name}:$it" }
    private fun available(vararg counts: Pair<PracticeKind, Int>) = counts.associate { (kind, count) -> kind to keys(kind, count) }
    private fun kindsOf(chosen: List<String>) = chosen.map { PracticeKind.valueOf(it.substringBefore(':')) }
    private fun counts(chosen: List<String>) = kindsOf(chosen).groupingBy { it }.eachCount()

    private fun choose(
        available: Map<PracticeKind, List<String>>,
        count: Int = 20,
        recent: Set<String> = emptySet(),
        seed: Int = 0,
    ) = chooseKeys(available, count, recent, Random(seed))

    @Test
    fun splitsEvenlyWithExtrasToTheEarlierKinds() {
        val three = available(HEADING to 50, WHAT_HAPPENS to 50, DETAIL to 50)
        assertEquals(mapOf(HEADING to 7, WHAT_HAPPENS to 7, DETAIL to 6), counts(choose(three)))
        val four = three + available(FILL_BLANK to 50)
        assertEquals(mapOf(HEADING to 5, WHAT_HAPPENS to 5, DETAIL to 5, FILL_BLANK to 5), counts(choose(four)))
    }

    @Test
    fun asksInLearningOrderWhateverOrderTheKindsCameIn() {
        val kinds = kindsOf(choose(available(FILL_BLANK to 9, DETAIL to 9, HEADING to 9, WHAT_HAPPENS to 9)))
        assertEquals(kinds.sorted(), kinds)
    }

    @Test
    fun otherKindsFillInWhenOneRunsShort() {
        val chosen = choose(available(HEADING to 2, WHAT_HAPPENS to 50, DETAIL to 50))
        assertEquals(mapOf(HEADING to 2, WHAT_HAPPENS to 9, DETAIL to 9), counts(chosen))
    }

    @Test
    fun isShorterWhenThereAreNotEnough() {
        assertEquals(9, choose(available(HEADING to 4, DETAIL to 5)).size)
        assertEquals(emptyList(), choose(emptyMap()))
    }

    @Test
    fun asksWhatRecentGamesDidNotFirst() {
        val all = keys(HEADING, 10)
        val recent = all.take(3).toSet()
        for (seed in 0..20) {
            val chosen = choose(mapOf(HEADING to all), count = 8, recent = recent, seed = seed)
            assertTrue(chosen.containsAll(all - recent), "seed $seed asked $chosen")
            assertEquals(8, chosen.toSet().size)
        }
    }

    @Test
    fun theSameSeedGivesTheSameGameAndAnotherSeedAnother() {
        val many = available(HEADING to 50, DETAIL to 50)
        assertEquals(choose(many, seed = 1), choose(many, seed = 1))
        assertNotEquals(choose(many, seed = 1), choose(many, seed = 2))
    }
}
