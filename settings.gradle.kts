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

rootProject.name = "WarkopMuse"
include(":app")

// Surface the real build failure as a workflow annotation; the release
// job has no log-annotation step, so compiler/test errors were invisible.
gradle.buildFinished {
    failure?.let { error ->
        var cause: Throwable? = error
        var depth = 0
        while (cause != null && depth < 8) {
            val message = cause.message?.replace("\n", " | ")?.take(900)
            if (!message.isNullOrBlank()) {
                println("::error::BUILDFAIL ${cause.javaClass.simpleName}: $message")
            }
            cause.suppressed.forEach { suppressed ->
                val sm = suppressed.message?.replace("\n", " | ")?.take(900)
                if (!sm.isNullOrBlank()) {
                    println("::error::BUILDFAIL-SUPPRESSED ${suppressed.javaClass.simpleName}: $sm")
                }
            }
            cause = cause.cause
            depth++
        }
    }
}
