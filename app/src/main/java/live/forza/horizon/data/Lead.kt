package live.forza.horizon.data

/**
 * The card that matters most at this moment, with one that belongs to it when it is a small one.
 * Empty on an ordinary day.
 */
fun lead(w: Weather, spot: Spot, now: Double, aurora: Aurora?): List<Card> {
    fun next(hours: Int) = w.hours.filter { it.time > now - 1800 && it.time < now + hours * 3600 }
    val wet = listOf(Sky.Rain, Sky.Snow, Sky.Thunder)
    val night = aurora?.nights(now)?.firstOrNull()
    val best = night?.best(now)
    return when {
        next(12).any { it.gust >= Prefs.windLimit } -> listOf(Card.Wind, Card.Feels)
        Sky.of(w.code) in wet || next(3).any { it.mm >= .2f && Sky.of(it.code) in wet } -> listOf(Card.Map)
        // From some hours before dark, on a night that is worth it.
        best != null && best.score >= 60 && now > night.from - 3 * 3600 -> listOf(Card.Aurora)
        (w.aqi ?: 0) >= 60 -> listOf(Card.Air)
        next(3).any { it.km < 1 } -> listOf(Card.Visibility, Card.Humidity)
        else -> emptyList()
    }
}

/** Puts [first] right after the 24 hours. All others keep the user's order. */
fun List<Card>.leading(first: List<Card>): List<Card> {
    val moved = first.filter { it in this }
    if (moved.isEmpty()) return this
    val rest = this - moved.toSet()
    val at = rest.indexOf(Card.Hours) + 1
    return rest.take(at) + moved + rest.drop(at)
}
