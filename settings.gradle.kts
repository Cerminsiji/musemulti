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

// Temporary CI diagnostics: surface the failure stack as annotations.
gradle.buildFinished {
    val failure = this.failure
    if (failure != null) {
        var root: Throwable = failure
        while (root.cause != null) root = root.cause!!
        val sw = java.io.StringWriter()
        root.printStackTrace(java.io.PrintWriter(sw))
        sw.toString().lines().take(45).forEachIndexed { i, line ->
            val msg = line.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
            println("::error::STACK[$i] $msg")
        }
    }
}
