import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

// Il motore di Palina condiviso tra Android, iPhone, Apple Watch e web: dati,
// fonti, orario e quello che le schermate devono mostrare. Le schermate restano
// native (Compose su Android, SwiftUI su iPhone e Apple Watch, DOM sul web).
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
}

kotlin {
    android {
        namespace = "it.palinaroma.motore"
        compileSdk = 37
        minSdk = 26
    }

    // un solo XCFramework "Motore" per iPhone e Apple Watch (dispositivo e simulatore)
    val motore = XCFramework("Motore")
    listOf(
        iosArm64(), iosSimulatorArm64(),
        watchosArm64(), watchosDeviceArm64(), watchosSimulatorArm64(),
    ).forEach { bersaglio ->
        bersaglio.binaries.framework {
            baseName = "Motore"
            isStatic = true
            linkerOpts("-lsqlite3")
            motore.add(this)
        }
    }

    // il web (la PWA in web/): il motore compilato per il browser
    js {
        browser()
    }

    sourceSets {
        jsMain.dependencies {
            // i fusi orari per kotlinx-datetime nel browser (Europe/Rome), la versione che usa la libreria
            implementation(npm("@js-joda/timezone", "2.3.0"))
        }
        commonMain.dependencies {
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
            implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.8.0")
        }
        iosMain.dependencies {
            // SQLite di iOS per l'orario incluso nell'app
            implementation("androidx.sqlite:sqlite-framework:2.7.1")
        }
    }
}
