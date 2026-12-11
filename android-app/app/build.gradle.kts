import com.android.build.api.variant.ResValue
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing is configured only if keystore.properties exists (it is
// git-ignored and holds the secrets). Debug builds and clones without the
// keystore still build — they just fall back to the debug signature.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}

// Debug destinations are machine-specific and must never enter source control.
val diagnosticsFile = rootProject.file("diagnostics.local.properties")
val diagnosticsProps = Properties().apply {
    if (diagnosticsFile.exists()) diagnosticsFile.inputStream().use { load(it) }
}
// Every debug build carries its own test number, in its version AND in both
// visible names. Two test builds that are both called "(test)" cannot be told
// apart on the phone - and an install that silently UPDATED the previous test
// build (no welcome screen) looked exactly like a fresh one. Test builds count
// towards the NEXT release: bump TEST_BUILD for every build handed to a phone,
// and TEST_BASE when a release is cut. Release builds do not use this, so
// F-Droid's reproducible build is unaffected.
//
// Two apps are built from this one code (product flavors below), each with its
// own test number: flavor -> (TEST_BASE, TEST_BUILD, label prefix).
val TESTS = mapOf(
    "interslove" to Triple("3.13", 148, "Interslove test"),
    "isc" to Triple("0.1", 36, "ISC test"),
)

// The system keyboard list shows ime_name, and the row of the subtype that
// carries overridesImplicitlyEnabledSubtype has NO subtype name of its own, so
// that row IS ime_name. In a release build that reads "Medzuslovjansky" and the
// sixth language is named like the other five; only a test build hid it behind
// "MS test 3.5.N" (all six names should stay visible). Test builds
// therefore label the SERVICE with the language plus the number, and keep the
// short prefix for app_name, which is what the installer and Settings show.
val IME_NAMES = mapOf("interslove" to "Interslove", "isc" to "Mellomskandinavisk")

fun javaString(value: String): String = "\"" + value
    .replace("\\", "\\\\").replace("\"", "\\\"")
    .replace("\r", "\\r").replace("\n", "\\n") + "\""

android {
    namespace = "com.radoslove.interslavic"
    compileSdk = 36

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        minSdk = 24
        targetSdk = 36
        buildConfigField("String", "CRASH_REPORT_URL", "\"\"")
        buildConfigField("String", "GESTURE_REPORT_URLS", "\"\"")
        buildConfigField("boolean", "BENCH", "false")
    }

    // Two apps, one code. Per flavor only src/<flavor>/ differs: App.kt (main
    // language, language order), Ui.kt (settings texts), res/xml/method.xml and
    // the app/keyboard name. Both offer every language; each collects data for
    // its own project. `interslove` keeps the id published on F-Droid.
    flavorDimensions += "app"
    productFlavors {
        create("interslove") {
            dimension = "app"
            applicationId = "com.radoslove.interslavic"
            versionCode = 44
            versionName = "3.12.1"
        }
        create("isc") {
            dimension = "app"
            applicationId = "com.radoslove.interscandinavian"
            versionCode = 1
            versionName = "0.1"
        }
    }

    // F-Droid reproducible builds reject the AGP "Dependency metadata"
    // signing block. Strip it so the published APK matches F-Droid's build.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        if (keystorePropsFile.exists()) {
            create("release") {
                storeFile = file(keystoreProps["storeFile"] as String)
                storePassword = keystoreProps["storePassword"] as String
                keyAlias = keystoreProps["keyAlias"] as String
                keyPassword = keystoreProps["keyPassword"] as String
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystorePropsFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            // Android refuses to replace an installed app when the signature
            // differs, so a debug build could not land on a phone that already
            // had the released (release-key) version - it just says
            // "App not installed" with no reason given. A separate application
            // id lets both live side by side: the published keyboard keeps
            // working while a test build is being tried next to it.
            applicationIdSuffix = ".debug"
            // The test labels (app_name AND ime_name) are set per flavor in
            // androidComponents below.
            buildConfigField("String", "CRASH_REPORT_URL",
                javaString(diagnosticsProps.getProperty("crashReportUrl", "")))
            buildConfigField("String", "GESTURE_REPORT_URLS",
                javaString(diagnosticsProps.getProperty("gestureReportUrls", "")))
        }
        // Release code with a debug key and its own id, to MEASURE the release
        // (a debuggable build runs slower and every glide time so far came
        // from one). Same as release in everything that runs: not debuggable,
        // no INTERNET (that lives only in src/debug), no diagnostics sinks.
        // The one difference: glide timings go to logcat (tag isv-bench).
        // Installs next to both the published keyboard and the test build.
        // Never published.
        create("bench") {
            initWith(getByName("release"))
            applicationIdSuffix = ".bench"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            buildConfigField("boolean", "BENCH", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

// Test builds: the version shown in Settings -> Apps is the test number, and
// BOTH labels carry it - app_name is what the installer shows, ime_name labels
// the SERVICE and is what the system keyboard list shows. Short on purpose:
// the keyboard list truncates, and the version is the part that matters.
androidComponents {
    onVariants { variant ->
        val bench = variant.buildType == "bench"
        if (variant.buildType != "debug" && !bench) return@onVariants
        val (base, build, prefix0) = TESTS.getValue(variant.flavorName ?: "interslove")
        val prefix = if (bench) prefix0.replace("test", "bench") else prefix0
        val version = "$base.$build"
        variant.outputs.forEach { it.versionName.set(if (bench) "$version-bench" else "$version-test") }
        val flavor = variant.flavorName ?: "interslove"
        // The launcher cuts "Interslove test 3.13.145" before the number, so the
        // Interslove test build is "Interslove 3.13.145" (owner 261211); the
        // release is plain "Interslove", the number tells them apart.
        val appLabel = if (flavor == "interslove" && !bench) "Interslove $version" else "$prefix $version"
        variant.resValues.put(variant.makeResValueKey("string", "app_name"), ResValue(appLabel, null))
        variant.resValues.put(
            variant.makeResValueKey("string", "ime_name"),
            ResValue("${IME_NAMES.getValue(flavor)} $version" + (if (bench) " bench" else ""), null),
        )
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    testImplementation("junit:junit:4.13.2")
}
