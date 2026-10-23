package `in`.vickyapp.mnemo

import `in`.vickyapp.mnemo.domain.ThemeCatalog

/** The very themes.json the app ships: the build puts shared-assets/ on the unit-test classpath. */
object TestCatalog {
    val shipped: ThemeCatalog by lazy {
        val text = checkNotNull(TestCatalog::class.java.classLoader?.getResourceAsStream("themes.json")) {
            "themes.json not on the test classpath"
        }.bufferedReader().use { it.readText() }
        ThemeCatalog.parse(text)
    }
}
