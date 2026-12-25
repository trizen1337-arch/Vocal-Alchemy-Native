// The studio for browsers: the app's own Kotlin (see sync.mjs) compiled to
// JavaScript, drawing on a canvas the way the app draws on the phone.
plugins {
    kotlin("multiplatform") version "2.4.20"
    kotlin("plugin.compose") version "2.4.20"
}

// Compose for browsers. The versions from 1.8 on take two small libraries from
// Google's own repository; where that can't be reached, 1.7.3 has them itself
// and is near enough to try things out: -Pcompose=1.7.3.
val compose = providers.gradleProperty("compose").getOrElse("1.8.2")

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

// Skia, as the version of Compose above draws with it.
val skikoRuntime: Configuration by configurations.creating { isTransitive = false }
dependencies { skikoRuntime("org.jetbrains.skiko:skiko-js-wasm-runtime:0.9.4.2") }
tasks.register<Copy>("skiko") {
    from({ zipTree(skikoRuntime.singleFile) }) { include("skiko.mjs", "skiko.wasm") }
    into(layout.buildDirectory.dir("skiko"))
}
