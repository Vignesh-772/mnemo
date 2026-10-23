package `in`.vickyapp.mnemo.backup

import `in`.vickyapp.mnemo.domain.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class BackupMapperTest {
    private fun incoming(
        id: String,
        updatedAt: Long? = 2_000,
        body: String = "from the backup",
        clips: List<BackupClip> = emptyList(),
        date: String = "2026-10-24",
        mood: Int? = 3,
    ) = BackupEntry(id = id, createdAt = 500, updatedAt = updatedAt, entryDate = date, body = body, mood = mood, audio = clips)

    private fun merge(existing: List<`in`.vickyapp.mnemo.domain.Entry>, vararg entries: BackupEntry) =
        BackupMapper.merge(BackupDocument(entries.toList()), existing, ZoneOffset.UTC)

    @Test
    fun `an entry the diary does not have is added`() {
        val plan = merge(emptyList(), incoming("new"))
        assertEquals(MergeSummary(added = 1), plan.summary)
        assertEquals("from the backup", plan.toSave.single().body)
    }

    @Test
    fun `the newer updatedAt wins, in either direction`() {
        val local = testEntry("e", updatedAt = 1_000, body = "old local")
        assertEquals("backup is newer: replaces", "from the backup", merge(listOf(local), incoming("e", updatedAt = 2_000)).toSave.single().body)

        val newerLocal = testEntry("e", updatedAt = 3_000, body = "newer local")
        val plan = merge(listOf(newerLocal), incoming("e", updatedAt = 2_000))
        assertEquals("local is newer: left alone", MergeSummary(kept = 1), plan.summary)
        assertTrue(plan.toSave.isEmpty())

        assertEquals("the same time is not newer", MergeSummary(kept = 1), merge(listOf(testEntry("e", updatedAt = 2_000)), incoming("e", updatedAt = 2_000)).summary)
    }

    @Test
    fun `the summary counts what was added, updated and kept`() {
        val plan = merge(
            listOf(testEntry("old", updatedAt = 100), testEntry("same", updatedAt = 9_000)),
            incoming("old", 200), incoming("same", 200), incoming("new", 200),
        )
        assertEquals(MergeSummary(added = 1, updated = 1, kept = 1), plan.summary)
        assertEquals(2, plan.summary.changed)
    }

    @Test
    fun `a missing updatedAt means createdAt`() {
        val plan = merge(emptyList(), incoming("e", updatedAt = null))
        assertEquals(500, plan.toSave.single().updatedAt)
    }

    @Test
    fun `an unusable id is skipped`() {
        assertTrue(merge(emptyList(), incoming(""), incoming("x".repeat(65))).toSave.isEmpty())
    }

    @Test
    fun `a clip the newer copy dropped loses its file, and a clip it keeps keeps its file name`() {
        val local = testEntry("e", updatedAt = 100, clips = listOf("keep", "drop"))
        val plan = merge(
            listOf(local),
            incoming("e", clips = listOf(BackupClip("keep", "elsewhere.m4a", 1000, 1), BackupClip("fresh", "fresh.m4a", 2000, 2))),
        )
        assertEquals(listOf("drop.m4a"), plan.filesToDelete)
        val clips = plan.toSave.single().audio
        assertEquals(listOf("keep", "fresh"), clips.map { it.id })
        assertEquals("the audio is where it already was", "keep.m4a", clips.first().fileName)
        assertEquals("a new clip's audio is fetched later", "fresh.m4a", clips.last().fileName)
    }

    @Test
    fun `a clip id is never claimed by two entries`() {
        val local = testEntry("owner", updatedAt = 100, clips = listOf("shared"))
        val plan = merge(listOf(local), incoming("thief", clips = listOf(BackupClip("shared", "shared.m4a", 1, 1))))
        assertTrue("the clip stays with its owner", plan.toSave.single().audio.isEmpty())
    }

    @Test
    fun `unsafe clip ids and file names are not trusted`() {
        val plan = merge(
            emptyList(),
            incoming(
                "e",
                clips = listOf(
                    BackupClip("../escape", "x.m4a", 1, 1),
                    BackupClip("ok", "../../etc/passwd", 1, 1),
                    BackupClip("dots", ".hidden", 1, 1),
                ),
            ),
        )
        val clips = plan.toSave.single().audio
        assertEquals("a clip id that is not a plain id is dropped", listOf("ok", "dots"), clips.map { it.id })
        assertEquals("a path in a file name is replaced by the clip's own name", "ok.m4a", clips[0].fileName)
        assertEquals("a hidden file name is replaced too", "dots.m4a", clips[1].fileName)
    }

    @Test
    fun `odd values from a backup are put right rather than trusted`() {
        val entry = merge(emptyList(), incoming("e", date = "not-a-date", mood = 9)).toSave.single()
        assertEquals("the day comes from createdAt", LocalDate.of(1970, 1, 1), entry.entryDate)
        assertNull("a mood outside 1 to 5 is no mood", entry.mood)
        assertEquals("an unknown source is typed", "typed", merge(emptyList(), incoming("e2").copy(source = "carrier-pigeon")).toSave.single().source.wire)
    }

    @Test
    fun `entries round trip through the backup model`() {
        val entry = testEntry("e", clips = listOf("c1")).copy(location = Place(13.0, 80.0, 12.5f, "Beach", "Chennai", "India"), starred = true, mood = null)
        val back = merge(emptyList(), BackupMapper.backupEntry(entry)).toSave.single()
        assertEquals(entry, back)
    }

    @Test
    fun `the document carries the six settings under the spec's names`() {
        val json = String(BackupMapper.document(emptyList(), `in`.vickyapp.mnemo.data.settings.AppSettings()).encode())
        listOf("theme_id", "font_id", "appearance", "reminder_enabled", "reminder_time", "on_this_day_enabled").forEach {
            assertTrue("settings.$it", "\"$it\"" in json)
        }
        assertTrue("reminder time is HH:mm", "\"reminder_time\":\"21:00\"" in json)
    }
}
