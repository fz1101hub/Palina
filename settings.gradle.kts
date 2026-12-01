pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // Kotlin/JS (il web) aggiunge da solo i depositi di Node.js e Yarn nei
    // progetti: qui si dichiarano gli stessi e si usano solo quelli di qui
    repositoriesMode = RepositoriesMode.PREFER_SETTINGS
    repositories {
        google()
        mavenCentral()
        ivy("https://nodejs.org/dist") {
            name = "Node Distributions at $url"
            patternLayout { artifact("v[revision]/[artifact](-v[revision]-[classifier]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("org.nodejs", "node") }
        }
        ivy("https://github.com/yarnpkg/yarn/releases/download") {
            name = "Yarn Distributions at $url"
            patternLayout { artifact("v[revision]/[artifact](-v[revision]).[ext]") }
            metadataSources { artifact() }
            content { includeModule("com.yarnpkg", "yarn") }
        }
    }
}

rootProject.name = "PalinaRoma"
include(":app")
// l'app Wear OS (il formato del tabellone per l'orologio e' nel motore)
include(":orologio")
// il motore condiviso con l'app per iPhone e Apple Watch (Kotlin Multiplatform)
include(":motore")
// Palina sul web (PWA): il motore nel browser e l'interfaccia web
include(":web")
