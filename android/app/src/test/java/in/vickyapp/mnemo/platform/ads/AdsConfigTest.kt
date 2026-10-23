package `in`.vickyapp.mnemo.platform.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AdsConfigTest {
    /** Unit tests run with the module directory (`android/app`) as the working directory. */
    private val manifest = File("src/main/AndroidManifest.xml").readText()

    @Test
    fun `the application id in the manifest is the one in the ads config`() {
        // The SDK reads the manifest and the app reads AdsConfig; if they drift apart, ads fail at start-up.
        val declared = Regex("""com\.google\.android\.gms\.ads\.APPLICATION_ID"\s+android:value="([^"]+)"""")
            .find(manifest)?.groupValues?.get(1)
        assertEquals("manifest meta-data com.google.android.gms.ads.APPLICATION_ID", AdsConfig.APPLICATION_ID, declared)
    }

    @Test
    fun `ids have the shape AdMob gives them`() {
        assertTrue("application id is publisher~app", Regex("""ca-app-pub-\d{16}~\d{10}""").matches(AdsConfig.APPLICATION_ID))
        assertTrue("native unit is publisher/unit", Regex("""ca-app-pub-\d{16}/\d{10}""").matches(AdsConfig.NATIVE_UNIT_ID))
        assertTrue("rewarded unit is publisher/unit", Regex("""ca-app-pub-\d{16}/\d{10}""").matches(AdsConfig.REWARDED_UNIT_ID))
    }

    @Test
    fun `the three ids belong to one AdMob account`() {
        val publisher = AdsConfig.APPLICATION_ID.substringBefore('~')
        assertEquals("native unit publisher", publisher, AdsConfig.NATIVE_UNIT_ID.substringBefore('/'))
        assertEquals("rewarded unit publisher", publisher, AdsConfig.REWARDED_UNIT_ID.substringBefore('/'))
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
