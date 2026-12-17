pluginManagement {
    repositories {
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
    }
}

rootProject.name = "MuseMulti"
include(":app")

// Temporary CI diagnostics: surface the failure reason as an annotation.
gradle.buildFinished {
    val failure = this.failure
    if (failure != null) {
        var current: Throwable? = failure
        var depth = 0
        while (current != null && depth < 6) {
            val msg = (current.message ?: current.toString())
                .replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
            println("::error::BUILD_FAILURE[$depth] $msg")
            current = current.cause
            depth++
        }
    }
}
