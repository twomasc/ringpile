package md.thomas.openoura.data

/** What a stretch of mornings had in common. */
class ReadinessStats(private val mornings: List<Readiness>) {
    data class PartOver(val key: String, val average: Double, val heldBack: Int)

    /** How many mornings had each word, the best word first. */
    val words: List<Pair<String, Int>>
        get() = Readiness.WORDS.map { w -> w to mornings.count { it.word == w } }

    /** Each part's average, and how often it was the one that cost the most; the costliest first. */
    val parts: List<PartOver>
        get() {
            val worst = mornings.mapNotNull { it.heldBackBy?.key }.groupingBy { it }.eachCount()
            return mornings.flatMap { it.parts }.groupBy { it.key }
                .map { (key, of) -> PartOver(key, of.map { it.score }.average(), worst[key] ?: 0) }
                .sortedWith(compareByDescending<PartOver> { it.heldBack }.thenBy { it.average })
        }
}
