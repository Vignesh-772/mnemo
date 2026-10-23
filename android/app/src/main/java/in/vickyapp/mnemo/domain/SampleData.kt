package `in`.vickyapp.mnemo.domain

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random
import kotlin.random.asJavaRandom

/** Debug menu → "Seed 30 sample entries spread over the last 400 days" (spec §4.8). */
object SampleData {
    private val titles = listOf(
        "A slow morning", "Rain on the window", "Dinner with family", "Long walk by the sea",
        "Finally finished it", "Missing home", "A small win", "Coffee and a book",
        "Train ride", "Quiet evening", "Unexpected call", "New recipe",
    )
    private val bodies = listOf(
        "Woke up early and watched the light change. Nothing planned, and that felt right.",
        "Work was loud today, so I took the long way home just to hear myself think.",
        "Cooked something new and it actually worked. Saving the recipe before I forget.",
        "Talked for an hour with an old friend. It is strange how easily we picked up again.",
        "Tired but happy. The kind of day that does not need a headline.",
        "Walked until the streetlights came on. Counted seven dogs and one very proud cat.",
    )
    private val tagPool = listOf("family", "work", "food", "travel", "gratitude", "weekend", "music")
    private val places = listOf(
        Place(13.0827, 80.2707, 800f, "Marina Beach", "Chennai", "India"),
        Place(12.9716, 77.5946, 800f, "Cubbon Park", "Bengaluru", "India"),
        Place(19.0760, 72.8777, 800f, "Bandra", "Mumbai", "India"),
        Place(28.6139, 77.2090, 800f, "Lodhi Garden", "New Delhi", "India"),
    )

    fun generate(
        now: Instant,
        zone: ZoneId,
        count: Int = 30,
        spanDays: Int = 400,
        random: Random = Random.Default,
    ): List<Entry> {
        val today = now.atZone(zone).toLocalDate()
        // One memory exactly a year back, so "On this day" has something to show right after seeding.
        val offsets = buildList {
            add(today.toEpochDay() - today.minusYears(1).toEpochDay())
            repeat(count - 1) { add(random.nextLong(1, spanDays.toLong() + 1)) }
        }.take(count)

        return offsets.map { daysAgo ->
            val date = today.minusDays(daysAgo)
            val time = LocalTime.of(random.nextInt(7, 23), random.nextInt(0, 60))
            val createdAt = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
            Entry(
                id = Uuid7.generate(createdAt, random.asJavaRandom()),
                createdAt = createdAt,
                updatedAt = createdAt,
                entryDate = date,
                title = titles.random(random),
                body = bodies.shuffled(random).take(random.nextInt(1, 3)).joinToString("\n\n"),
                mood = if (random.nextInt(10) == 0) null else random.nextInt(1, 6),
                tags = tagPool.shuffled(random).take(random.nextInt(0, 4)),
                location = if (random.nextInt(10) < 4) places.random(random) else null,
                audio = emptyList(),
                source = EntrySource.Typed,
                starred = random.nextInt(10) == 0,
            )
        }
    }
}
