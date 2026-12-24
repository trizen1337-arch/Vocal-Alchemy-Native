import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "org.paw.app"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        // -PvaPreview=true builds a copy that installs beside the signed alpha,
        // with its own name and its own songs folder (ProjectStore.folderName).
        val preview = providers.gradleProperty("vaPreview").orNull == "true"
        val instrumentPreview = providers.gradleProperty("vaInstrumentPreview").orNull == "true"
        applicationId = "com.vocalalchemy.nativealpha" + if (instrumentPreview) ".instrumentpreview" else if (preview) ".preview" else ""
        buildConfigField("boolean", "VA_INSTRUMENT_PREVIEW", instrumentPreview.toString())
        manifestPlaceholders["appLabel"] = if (instrumentPreview) "VA Instrument Preview" else if (preview) "VA Preview" else "Vocal Alchemy Alpha"
        minSdk = 31
        targetSdk = 36
        versionCode = 12
        versionName = "0.1.0-alpha.12"

        // arm64-v8a only; widen before a wider release.
        ndk { abiFilters += "arm64-v8a" }
        // Only so CI can run the real engine on an x86 emulator.
        if (providers.gradleProperty("vaEmulator").orNull == "true") ndk { abiFilters += "x86_64" }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild {
            // Oboe's prefab AAR links against the shared STL.
            cmake {
                arguments += "-DANDROID_STL=c++_shared"
                if (instrumentPreview) {
                    val root = providers.gradleProperty("vaInstrumentRoot").orNull
                        ?: error("vaInstrumentRoot is required for the instrument preview")
                    arguments += listOf("-DVA_INSTRUMENT_PREVIEW=ON", "-DVA_INSTRUMENT_ROOT=$root")
                }
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.5"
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
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
        prefab = true
    }

    testOptions {
        unitTests {
            // Robolectric renders the real screens on the JVM (tools/snapshots.sh).
            // Roborazzi always records, so a run regenerates the PNGs.
            isIncludeAndroidResources = true
            all {
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                // Use the canonical Maven Central endpoint for Android runtime jars.
                it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
                it.systemProperty("roborazzi.test.record", "true")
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

    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")

    // JVM screen snapshots (app/src/test/kotlin/org/paw/app/snap/).
    testImplementation(platform("androidx.compose:compose-bom:2026.06.01"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.15.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.43.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.43.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.compose.ui:ui-test-manifest")
}
