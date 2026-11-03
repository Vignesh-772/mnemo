import java.util.Properties
import javax.inject.Inject
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// `-PsideBySide` makes a debug build with its own package, so it installs next to the Play
// build on a real phone without replacing it or its diary. Firebase is left out because its
// config only knows the store package.
val sideBySide = providers.gradleProperty("sideBySide").isPresent

// Firebase is optional at build time (spec §10): without google-services.json the
// plugins are skipped and the app runs on a no-op FirebaseServices facade.
val hasGoogleServices = !sideBySide && file("google-services.json").exists()
if (hasGoogleServices) {
    apply(plugin = libs.plugins.google.services.get().pluginId)
    apply(plugin = libs.plugins.firebase.crashlytics.get().pluginId)
}

// The owner's upload key. Read here, never echoed; absent means an unsigned release.
val keyProps = Properties().apply {
    val file = rootProject.file("key.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
val releaseSigningReady = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
    .all { !keyProps.getProperty(it).isNullOrBlank() }

android {
    namespace = "in.vickyapp.mnemo"
    // The current stable AndroidX line (Compose 1.12, core 1.19, lifecycle 2.11, navigation 2.10)
    // refuses to compile against anything below API 37. targetSdk stays 36: compileSdk only
    // widens the APIs visible at compile time, it changes no runtime behaviour.
    compileSdk = 37
    // r28 links 16 KB-aligned by default, which Play requires for native code on Android 15+ devices.
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "in.vickyapp.mnemo"
        minSdk = 26
        targetSdk = 36
        versionCode = (findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
        versionName = "1.0.0"
        buildConfigField("boolean", "FIREBASE_ENABLED", hasGoogleServices.toString())

        // ARM only: x86 phones are effectively gone, and the two x86 copies of
        // SQLCipher were 2.2 MB of the bundle.
        ndk { abiFilters += setOf("arm64-v8a", "armeabi-v7a") }

        externalNativeBuild {
            cmake {
                // whisper.cpp is slow unoptimised even in a debug build; Release keeps symbols out.
                arguments += listOf("-DCMAKE_BUILD_TYPE=Release", "-DANDROID_STL=c++_static")
            }
        }
    }

    // On-device transcription below Android 13 (spec §12).
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = rootProject.file(keyProps.getProperty("storeFile"))
                storePassword = keyProps.getProperty("storePassword")
                keyAlias = keyProps.getProperty("keyAlias")
                keyPassword = keyProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Google's sample AdMob app: a development build must never request real ads (AdsConfig.TEST).
            manifestPlaceholders["admobAppId"] = "ca-app-pub-3940256099942544~3347511713"
            if (sideBySide) {
                applicationIdSuffix = ".dev"
                resValue("string", "app_name", "Mnemo Dev")
            }
        }
        release {
            // Mnemo (Android) in AdMob; AdsConfig.RELEASE holds the same id and its ad units.
            manifestPlaceholders["admobAppId"] = "ca-app-pub-9895139429144805~3202001458"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (releaseSigningReady) signingConfigs.getByName("release") else null
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        // Only for the side-by-side build's "Mnemo Dev" label.
        resValues = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        // Versions are pinned to "latest stable" on purpose, and spec §2 fixes targetSdk at 36; these
        // checks only nag about newer ones. ObsoleteSdkInt would have the adaptive icon moved out of
        // mipmap-anydpi-v26, which aapt2 then fails to resolve from the manifest.
        // ChromeOsAbiSupport: the bundle ships ARM only on purpose (see ndk.abiFilters in defaultConfig).
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi", "ObsoleteSdkInt", "ChromeOsAbiSupport")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    sourceSets {
        // Unit tests parse the real themes.json, the same file the app ships.
        getByName("test").resources.srcDir("../../shared-assets")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

/**
 * Copies only the shared assets the app uses into the APK's assets, so shared-assets/ stays the single
 * source of truth without the icon sources or the iOS .caf sounds riding along: the themes and licences,
 * the free and Pro journal fonts (with their OFL texts) and the wallpapers with their thumbnails.
 */
abstract class SyncSharedAssets : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val source: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Inject
    abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun sync() {
        fileSystem.sync {
            from(source) {
                include(
                    "themes.json", "licenses.md",
                    "fonts/*.ttf", "fonts/*-OFL.txt",
                    "fonts-pro/*.ttf", "fonts-pro/*-OFL.txt",
                    "wallpapers/*.webp",
                )
            }
            into(output)
        }
    }
}

/**
 * The notification sounds go to res/raw (spec M5.5), not assets: a notification channel plays a sound by
 * resource URI. Only the .wav files; the .caf twins are for iOS.
 */
abstract class SyncSharedSounds : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val source: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Inject
    abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun sync() {
        fileSystem.sync {
            from(source) { include("*.wav") }
            into(output.dir("raw"))
        }
    }
}

androidComponents {
    onVariants { variant ->
        val sync = tasks.register<SyncSharedAssets>(
            "sync${variant.name.replaceFirstChar(Char::uppercase)}SharedAssets",
        ) {
            source.set(layout.projectDirectory.dir("../../shared-assets"))
            output.set(layout.buildDirectory.dir("generated/sharedAssets/${variant.name}"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(sync, SyncSharedAssets::output)

        val sounds = tasks.register<SyncSharedSounds>(
            "sync${variant.name.replaceFirstChar(Char::uppercase)}SharedSounds",
        ) {
            source.set(layout.projectDirectory.dir("../../shared-assets/sounds"))
            output.set(layout.buildDirectory.dir("generated/sharedSounds/${variant.name}"))
        }
        variant.sources.res?.addGeneratedSourceDirectory(sounds, SyncSharedSounds::output)
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(platform(libs.firebase.bom))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.sqlite)
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.biometric)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.config)

    implementation(libs.play.services.location)
    implementation(libs.play.app.update.ktx)
    implementation(libs.play.review.ktx)
    implementation(libs.billing.ktx)
    implementation(libs.play.services.ads)
    implementation(libs.ump)
    implementation(libs.androidx.work.runtime)
    implementation(libs.play.services.auth)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
