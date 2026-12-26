// Barvis by himself, for the pages around the studio: the app's own files
// (app/…/barvis), without anything of the studio, so he is there without it.
plugins { kotlin("multiplatform") }

kotlin {
    js {
        outputModuleName = "barvis"
        browser()
        binaries.executable()
        useEsModules()
    }
    sourceSets { jsMain { kotlin.srcDirs("src", "../../../app/src/main/kotlin/org/paw/app/barvis") } }
}
