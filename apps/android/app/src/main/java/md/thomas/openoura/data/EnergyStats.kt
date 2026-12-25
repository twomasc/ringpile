package md.thomas.openoura.data

/** What the wearer's days have in common, measured from waking up, so a trip or a late morning does not blur it. */
class EnergyStats(private val days: Map<String, EnergyDay>) {
    /** The usual level at each quarter after waking, from the last 30 days before [day]; empty until there are seven. */
    fun usualBefore(day: String): List<Double> {
        val before = days.filterKeys { it < day }.filterValues { it.whole }.toSortedMap().values.toList().takeLast(30)
        if (before.size < LEAST) return emptyList()
        return generateSequence(0) { it + 1 }
            .map { i -> before.mapNotNull { it.levels.getOrNull(i) } }
            // Where most days have ended, the few long ones left are not the usual day.
            .takeWhile { it.size >= LEAST && it.size * 2 >= before.size }
            .map(::median)
            .toList()
    }

    companion object {
        private const val LEAST = 7

        /** What a day costs and gives on average, over the days followed to the end. */
        fun average(of: List<EnergyDay>): EnergyDay? {
            val whole = of.filter { it.whole }.ifEmpty { return null }
            fun mean(part: (EnergyDay) -> Double) = whole.map(part).average()
            return EnergyDay(
                start = mean { it.start }, now = mean { it.now }, awake = mean { it.awake },
                movement = mean { it.movement }, pulse = mean { it.pulse }, rest = mean { it.rest }, whole = true,
            )
        }

        private fun median(v: List<Double>): Double {
            val sorted = v.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2 else sorted[mid]
        }
    }
}
