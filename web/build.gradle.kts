// Palina sul web: una PWA. Il motore e' lo stesso delle app (compilato per il
// browser); qui c'e' solo l'interfaccia, scritta sul DOM come le schermate
// native sono scritte in Compose e SwiftUI.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

kotlin {
    js {
        browser {
            commonWebpackConfig {
                outputFileName = "palina.js"
            }
        }
        binaries.executable()
    }

    sourceSets {
        jsMain.dependencies {
            implementation(project(":motore"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
        }
    }
}
