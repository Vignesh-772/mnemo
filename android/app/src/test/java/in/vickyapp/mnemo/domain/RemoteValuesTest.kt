package `in`.vickyapp.mnemo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class RemoteValuesTest {
    private fun raw(vararg pairs: Pair<String, String?>): (String) -> String? = pairs.toMap()::get

    @Test
    fun `an empty config leaves every feature in its default, off state`() {
        val values = RemoteValues.parse(raw())
        assertEquals("missing config must equal the built-in defaults", RemoteValues(), values)
        assertEquals("no forced update", 0, values.minVersionAndroid)
        assertEquals("no soft update", 0, values.recommendedVersionAndroid)
        assertEquals("paywall off", false, values.paywallEnabled)
        assertEquals("ads off", false, values.adsEnabled)
        assertEquals("insights off", false, values.insightsEnabled)
    }

    @Test
    fun `values that do not parse fall back to their defaults instead of throwing`() {
        val values = RemoteValues.parse(
            raw(
                RemoteKeys.MIN_VERSION_ANDROID to "banana",
                RemoteKeys.REVIEW_MIN_ENTRIES to "",
                RemoteKeys.PAYWALL_ENABLED to "maybe",
                RemoteKeys.REMINDER_MESSAGES to "{not json",
            ),
        )
        assertEquals("garbage min version must stay 0", 0, values.minVersionAndroid)
        assertEquals("blank number keeps the default of 5", 5, values.reviewMinEntries)
        assertEquals("unknown boolean keeps the default off", false, values.paywallEnabled)
        assertEquals("broken JSON keeps the built-in reminder messages", ReminderMessages.FALLBACK, values.reminderMessages)
    }

    @Test
    fun `negative numbers can never become a minimum version`() {
        assertEquals("a negative value is clamped to the off value 0", 0, RemoteValues.parse(raw(RemoteKeys.MIN_VERSION_ANDROID to "-5")).minVersionAndroid)
    }

    @Test
    fun `reads real values when they are valid`() {
        val values = RemoteValues.parse(
            raw(
                RemoteKeys.MIN_VERSION_ANDROID to "12",
                RemoteKeys.RECOMMENDED_VERSION_ANDROID to "15",
                RemoteKeys.UPDATE_MESSAGE to "  Please update  ",
                RemoteKeys.PAYWALL_ENABLED to "true",
                RemoteKeys.REVIEW_COOLDOWN_DAYS to "90",
                RemoteKeys.REMINDER_MESSAGES to """["One","Two"]""",
            ),
        )
        assertEquals(12, values.minVersionAndroid)
        assertEquals(15, values.recommendedVersionAndroid)
        assertEquals("the message is trimmed", "Please update", values.updateMessage)
        assertTrue("paywall flag", values.paywallEnabled)
        assertEquals(90, values.reviewConfig.cooldownDays)
        assertEquals(listOf("One", "Two"), values.reminderMessages)
    }

    @Test
    fun `an empty reminder message list falls back to the built-in messages`() {
        assertEquals("[] would otherwise leave the reminder with nothing to say", ReminderMessages.FALLBACK, ReminderMessages.parse("[]"))
        assertEquals("blank strings are dropped", ReminderMessages.FALLBACK, ReminderMessages.parse("""["", "  "]"""))
    }

    @Test
    fun `debug overrides win over remote config`() {
        val remote = RemoteValues(minVersionAndroid = 3, recommendedVersionAndroid = 4, paywallEnabled = false)
        val merged = remote.withOverrides(DebugOverrides(minVersion = 999, paywallEnabled = true))
        assertEquals("override beats remote", 999, merged.minVersionAndroid)
        assertEquals("a field left null keeps the remote value", 4, merged.recommendedVersionAndroid)
        assertTrue("override beats remote for the flag", merged.paywallEnabled)
        assertEquals("no overrides means no change", remote, remote.withOverrides(null))
    }

    @Test
    fun `debug overrides survive a round trip through the settings string`() {
        val original = DebugOverrides(minVersion = 999, paywallEnabled = true)
        assertEquals("encode then decode", original, DebugOverrides.decode(original.encode()))
        assertNull("a corrupt string means no overrides", DebugOverrides.decode("{oops"))
    }

    @Test
    fun `the in-app defaults file equals the table in the spec`() {
        val file = File("src/main/res/xml/remote_config_defaults.xml")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val entries = doc.getElementsByTagName("entry")
        val fromXml = (0 until entries.length).associate { i ->
            val entry = entries.item(i)
            val children = entry.childNodes
            fun text(tag: String) = (0 until children.length).map(children::item).first { it.nodeName == tag }.textContent
            text("key") to text("value")
        }

        assertEquals("XML and RemoteValues.DEFAULT_RAW must list the same keys", RemoteValues.DEFAULT_RAW.keys, fromXml.keys)
        for ((key, expected) in RemoteValues.DEFAULT_RAW) {
            if (key == RemoteKeys.REMINDER_MESSAGES) {
                assertEquals("reminder_messages default", ReminderMessages.parse(expected), ReminderMessages.parse(fromXml.getValue(key)))
            } else {
                assertEquals("default of $key", expected, fromXml.getValue(key))
            }
        }
        assertEquals("parsing the defaults reproduces the data class defaults", RemoteValues(), RemoteValues.parse(RemoteValues.DEFAULT_RAW::get))
    }
}
