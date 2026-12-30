import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Your signing key stays out of the repository: its details are read from signing/signing.properties,
// a folder git ignores (see docs/signing.properties.example). Without that file, release builds are
// signed with the debug key so the project still builds straight after cloning.
val signing = Properties().apply {
    val file = rootProject.file("signing/signing.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

// Casting uses Google's Cast library. It is not open source, needs Google Play services on the
// phone, and reports its own usage to Google while casting is in use. To build the app without it
// (and without the "Cast to a TV" menu entry):  ./gradlew assembleRelease -Pairwave.cast=false
val withCast = (providers.gradleProperty("airwave.cast").orNull ?: "true").toBoolean()

android {
    namespace = "com.airwave.iptv"
    sourceSets["main"].kotlin.srcDir(if (withCast) "src/cast/java" else "src/nocast/java")
    // The translations are shared with the web app: web/tv/lang/ml.json becomes the asset ml.json.
    sourceSets["main"].assets.srcDir("../web/tv/lang")
    sourceSets["main"].assets.srcDir("../web/tv/shared")
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.airwave.iptv"
        minSdk = 24
        targetSdk = 37
        versionCode = 13
        versionName = "2.1"
    }
    buildFeatures { compose = true }

    signingConfigs {
        if (signing.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                test.maxHeapSize = "2g"
                // Optional: -Piptv.data=/folder/with/index.m3u etc. runs the catalogue tests against a real download.
                listOf("iptv.data", "iptv.logos", "iptv.live", "iptv.guide", "robolectric.dependency.repo.url").forEach { key ->
                    providers.gradleProperty(key).orNull?.let { test.systemProperty(key, it) }
                }
                test.systemProperty("roborazzi.test.record", "true")
                test.systemProperty("robolectric.graphicsMode", "NATIVE")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.2")
    implementation("androidx.media3:media3-exoplayer-dash:1.11.2")
    implementation("androidx.media3:media3-ui:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
    implementation("androidx.tvprovider:tvprovider:1.1.0")
    // Casting to a Chromecast or a TV with Chromecast built in. This is the one part of the app that
    // talks to Google Play services; nothing in it runs until "Cast to a TV" is opened.
    if (withCast) implementation("com.google.android.gms:play-services-cast-framework:22.3.1")
    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.7.0")
    implementation("io.coil-kt.coil3:coil-svg:3.7.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.82.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.82.0")
    testImplementation("androidx.media3:media3-test-utils-robolectric:1.11.2")
}
