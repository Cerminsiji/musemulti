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

// Capture Kotlin compiler error lines and re-emit them as annotations.
val compilerAnnotationGuard = ThreadLocal.withInitial { false }
gradle.beforeProject {
    logging.addStandardOutputListener { event ->
        if (!compilerAnnotationGuard.get()) {
            val text = event.toString()
            if (text.contains("e: ") || text.contains("error:")) {
                compilerAnnotationGuard.set(true)
                try {
                    text.lineSequence()
                        .filter { it.contains("e: ") || it.contains("error:") }
                        .take(10)
                        .forEach { println("::error::COMPILER ${it.take(900)}") }
                } finally {
                    compilerAnnotationGuard.set(false)
                }
            }
        }
    }
}

// Read Kotlin daemon logs on failure; compiler error lines live there.
gradle.buildFinished {
    if (failure != null) {
        val daemonDir = java.io.File(System.getProperty("user.home"), ".kotlin/daemon")
        daemonDir.listFiles()
            ?.filter { it.name.startsWith("kotlin-daemon") && it.name.endsWith(".log") }
            ?.sortedByDescending { it.lastModified() }
            ?.take(2)
            ?.forEach { log ->
                log.readLines()
                    .filter { it.contains("e: ") || it.contains("error:") }
                    .takeLast(15)
                    .forEach { println("::error::DAEMONLOG ${it.take(900)}") }
            }
    }
}

// Also capture standard error events (Kotlin compiler reports there).
gradle.beforeProject {
    val listener = org.gradle.api.logging.StandardOutputListener { text ->
        if (text.contains("e: ") || text.contains("error:")) {
            text.lineSequence()
                .filter { it.contains("e: ") || it.contains("error:") }
                .take(10)
                .forEach { println("::error::STDERR ${it.take(900)}") }
        }
    }
    logging.addStandardErrorListener(listener)
    logging.addStandardOutputListener(listener)
}

// List Kotlin error/log files on failure to find compiler messages.
gradle.buildFinished {
    if (failure != null) {
        val roots = listOf(
            java.io.File(System.getProperty("user.home"), ".kotlin"),
            java.io.File(System.getProperty("user.home"), ".gradle/kotlin"),
            java.io.File(rootDir, "app/build/kotlin"),
            java.io.File(rootDir, "build/kotlin")
        )
        roots.forEach { root ->
            if (root.exists()) {
                root.walkTopDown()
                    .filter { it.isFile && (it.name.endsWith(".log") || it.name.contains("error")) }
                    .take(20)
                    .forEach { file ->
                        println("::error::KFILE ${file.absolutePath}")
                        runCatching {
                            file.readLines()
                                .filter { it.contains("e: ") || it.contains("error:") }
                                .takeLast(10)
                                .forEach { println("::error::KLINE ${it.take(900)}") }
                        }
                    }
            } else {
                println("::error::KFILE-MISSING ${root.absolutePath}")
            }
        }
    }
}
