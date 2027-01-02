import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val play = providers.gradleProperty("vaPlay").orNull == "true"
// Google's age check, only when asked for by name and only in the copy for Google
// Play. Its library is closed, so no copy with it in goes to anyone before the
// license is settled (docs/age-access/HANDOFF.md).
val storeAge = play && providers.gradleProperty("vaAge").orNull == "true"
val testRelease = providers.gradleProperty("vaTestRelease").orNull == "true"

android {
    namespace = "org.paw.app"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        // -PvaPreview=true builds a copy that installs beside the signed one,
        // with its own name and its own songs folder (ProjectStore.folderName).
        val preview = providers.gradleProperty("vaPreview").orNull == "true"
        val offline = providers.gradleProperty("vaOfflinePreview").orNull == "true"
        // -PvaFounder=true: the owner's acceptance copy (docs/beta8-release/FOUNDER-BUILD-HANDOFF.md). It stands
        // beside both of the others, with its own songs, and only ever talks to its own test server.
        val founder = providers.gradleProperty("vaFounder").orNull == "true"
        // The same for the copy we hand out and the one from Google Play, and both
        // signed with the same key, so that one goes over the other. Up to alpha 26
        // it was com.vocalalchemy.nativealpha: to Android that is another app, and
        // songs come over from it by hand (ProjectStore.inOldApp).
        applicationId = "com.deivox" + when {
            founder -> ".founder"
            offline -> ".studio.preview"
            preview -> ".preview"
            else -> ""
        }
        buildConfigField("boolean", "OFFLINE_PREVIEW", offline.toString())
        buildConfigField("boolean", "STAGING_PREVIEW", (preview || founder).toString())
        buildConfigField("boolean", "FOUNDER_TEST", founder.toString())
        buildConfigField("boolean", "PLAY", play.toString())
        manifestPlaceholders["appLabel"] = if (founder) "Deivox Test" else if (offline) "Deivox Studio Preview" else "Deivox"
        minSdk = 31
        targetSdk = 36
        versionCode = 34
        versionName = "0.1.0-beta.8"

        // The license asks for the source of this very version, so the app links to the commit it was built from.
        val repo = "https://github.com/trizen1337-arch/Vocal-Alchemy-Native"
        val commit = providers.environmentVariable("GITHUB_SHA").orNull
        buildConfigField("String", "SOURCE", "\"$repo${commit?.let { "/tree/$it" } ?: ""}\"")

        // arm64-v8a only; widen before a wider release.
        ndk { abiFilters += "arm64-v8a" }
        // Only so CI can run the real engine on an x86 emulator.
        if (providers.gradleProperty("vaEmulator").orNull == "true") ndk { abiFilters += "x86_64" }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild {
            // Oboe's prefab AAR links against the shared STL.
            cmake { arguments += "-DANDROID_STL=c++_shared" }
        }
    }

    // The starter sounds: 16-bit audio, which hardly packs and is read by size.
    androidResources { noCompress += "sf2" }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.5"
        }
    }

    // Every preview build signs with the same debug key, kept in the repo, so
    // a new preview installs over the last one and the phone keeps its data
    // (songs, sign-in). It is a debug key only; release signing is below.
    signingConfigs.getByName("debug") {
        val shared = file("deivox-debug.keystore")
        if (shared.exists()) {
            storeFile = shared
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    // Release signing reads keystore.properties in the project root (storeFile,
    // storePassword, keyAlias, keyPassword). The file is untracked. Without it
    // the release build falls back to the debug key, which is fine for local
    // testing and wrong for anything published.
    val keystoreProps = rootProject.file("keystore.properties")
    if (keystoreProps.exists()) {
        val props = Properties().apply { keystoreProps.inputStream().use { load(it) } }
        signingConfigs.create("release") {
            storeFile = file(props.getProperty("storeFile"))
            storePassword = props.getProperty("storePassword")
            keyAlias = props.getProperty("keyAlias")
            keyPassword = props.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            // Without what nothing calls: most of Compose, Material and Google's library.
            isMinifyEnabled = true
            isShrinkResources = !testRelease
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "shrink.pro")
            if (testRelease) proguardFiles("shrink-tested.pro")
            testProguardFiles("shrink-tests.pro")
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
        }
    }

    // The phone tests on the build other people get instead of the debug one.
    if (testRelease) testBuildType = "release"

    // How the shop is paid for. The copy we hand out opens the page of Stripe
    // that the website uses; -PvaPlay=true makes the one for Google Play, which
    // sells only through Google. Neither has the other's code in it.
    sourceSets.getByName("main").kotlin.srcDir(if (play) "src/play/kotlin" else "src/early/kotlin")
    sourceSets.getByName("main").kotlin.srcDir(if (storeAge) "src/age/kotlin" else "src/noage/kotlin")

    buildFeatures {
        compose = true
        prefab = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            // Robolectric renders the real screens on the JVM (tools/snapshots.sh).
            // Roborazzi always records, so a run regenerates the PNGs.
            isIncludeAndroidResources = true
            all {
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                // Here, and only here, an asset is read whole into memory each time it is opened (Robolectric's
                // FileMap), and the starter font is 57 MB; the app itself copies it a few KB at a time
                // (SoundStore.assetFile). Close to a thousand tests share this one process.
                // -PvaTestHeap=1g runs a part of them in the room all of them had before.
                it.maxHeapSize = providers.gradleProperty("vaTestHeap").orNull ?: "2g"
                // What the heap held after each collection: tools/heap_report.py.
                it.jvmArgs("-Xlog:gc:file=${layout.buildDirectory.get().asFile}/unit-gc.log:uptime")
                // Use the canonical Maven Central endpoint for Android runtime jars.
                it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
                it.systemProperty("roborazzi.test.record", "true")
                // Opt-in developer preview only; default test output remains unchanged.
                providers.gradleProperty("vaUiPreviewSize").orNull?.let { size -> it.systemProperty("va.ui.preview.size", size) }
                providers.gradleProperty("vaUiPreviewOut").orNull?.let { out -> it.systemProperty("va.ui.preview.out", out) }
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("com.google.oboe:oboe:1.10.0")
    // Only in the copy for Google Play: what is sold there goes through Google.
    if (play) implementation("com.android.billingclient:billing:9.2.1")
    if (storeAge) implementation("com.google.android.play:age-signals:0.0.6")

    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")

    // JVM screen snapshots (app/src/test/kotlin/org/paw/app/snap/).
    testImplementation(platform("androidx.compose:compose-bom:2026.06.01"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.15.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.43.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.43.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.compose.ui:ui-test-manifest")
}
