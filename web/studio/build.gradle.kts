// The studio for browsers: the app's own Kotlin (see sync.mjs) compiled to
// JavaScript, drawing on a canvas the way the app draws on the phone.
plugins {
    kotlin("multiplatform") version "2.4.20"
    kotlin("plugin.compose") version "2.4.20"
}

val compose = "1.8.2"

kotlin {
    js {
        outputModuleName = "studio"
        browser()
        binaries.executable()
        useEsModules()
    }
    sourceSets {
        jsMain {
            kotlin.srcDirs("src", "build/app")
            languageSettings.optIn("kotlin.js.ExperimentalJsExport")
            dependencies {
                implementation("org.jetbrains.compose.ui:ui:$compose")
                implementation("org.jetbrains.compose.foundation:foundation:$compose")
                implementation("org.jetbrains.compose.material3:material3:$compose")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            }
        }
    }
}
