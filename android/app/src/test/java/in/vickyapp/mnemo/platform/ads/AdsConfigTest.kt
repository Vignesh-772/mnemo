package `in`.vickyapp.mnemo.platform.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AdsConfigTest {
    /** Unit tests run with the module directory (`android/app`) as the working directory. */
    private val manifest = File("src/main/AndroidManifest.xml").readText()
    private val gradle = File("build.gradle.kts").readText()

    private fun placeholderFor(buildType: String): String? =
        Regex("""(?s)\b$buildType\s*\{.*?manifestPlaceholders\["admobAppId"]\s*=\s*"([^"]+)"""").find(gradle)?.groupValues?.get(1)

    @Test
    fun `the manifest takes the application id from the build type`() {
        val declared = Regex("""com\.google\.android\.gms\.ads\.APPLICATION_ID"\s+android:value="([^"]+)"""")
            .find(manifest)?.groupValues?.get(1)
        assertEquals("manifest meta-data com.google.android.gms.ads.APPLICATION_ID", "\${admobAppId}", declared)
    }

    @Test
    fun `each build type's manifest application id is the one in its ads config`() {
        // The SDK reads the manifest and the app reads AdsConfig; if they drift apart, ads fail at start-up.
        assertEquals("debug admobAppId placeholder", AdsConfig.TEST.applicationId, placeholderFor("debug"))
        assertEquals("release admobAppId placeholder", AdsConfig.RELEASE.applicationId, placeholderFor("release"))
    }

    @Test
    fun `ids have the shape AdMob gives them`() {
        for ((name, ids) in listOf("release" to AdsConfig.RELEASE, "test" to AdsConfig.TEST)) {
            assertTrue("$name application id is publisher~app", Regex("""ca-app-pub-\d{16}~\d{10}""").matches(ids.applicationId))
            assertTrue("$name native unit is publisher/unit", Regex("""ca-app-pub-\d{16}/\d{10}""").matches(ids.nativeUnitId))
            assertTrue("$name rewarded unit is publisher/unit", Regex("""ca-app-pub-\d{16}/\d{10}""").matches(ids.rewardedUnitId))
        }
    }

    @Test
    fun `each set of ids belongs to one AdMob account`() {
        for ((name, ids) in listOf("release" to AdsConfig.RELEASE, "test" to AdsConfig.TEST)) {
            val publisher = ids.applicationId.substringBefore('~')
            assertEquals("$name native unit publisher", publisher, ids.nativeUnitId.substringBefore('/'))
            assertEquals("$name rewarded unit publisher", publisher, ids.rewardedUnitId.substringBefore('/'))
        }
    }

    @Test
    fun `release builds use the owner's AdMob account, not Google's samples`() {
        assertNotEquals("release publisher must not be Google's sample account", "ca-app-pub-3940256099942544", AdsConfig.RELEASE.applicationId.substringBefore('~'))
        assertEquals("debug builds must use Google's sample account", "ca-app-pub-3940256099942544", AdsConfig.TEST.applicationId.substringBefore('~'))
    }

    @Test
    fun `the SDK's own start-up provider is removed so nothing initialises before consent`() {
        // Spec M5.6: no Mobile Ads SDK work before the UMP consent flow has finished.
        assertTrue(
            "MobileAdsInitProvider must be removed in the manifest",
            Regex("""MobileAdsInitProvider"[^>]*tools:node="remove"""").containsMatchIn(manifest.replace("\n", " ")),
        )
    }
}
