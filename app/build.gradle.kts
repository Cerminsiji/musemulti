import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use(::load)
    }
}

// Persistent release signing: environment variables (CI / GitHub Secrets)
// take precedence over a local keystore.properties file. Never hardcode
// the keystore or its passwords in the repository.
val envStoreFile = System.getenv("WARKOP_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val envStorePassword = System.getenv("WARKOP_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
val envKeyAlias = System.getenv("WARKOP_KEY_ALIAS")?.takeIf { it.isNotBlank() }
val envKeyPassword = System.getenv("WARKOP_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
val hasEnvSigning = envStoreFile != null && envStorePassword != null &&
    envKeyAlias != null && envKeyPassword != null
val hasReleaseSigning = hasEnvSigning || keystorePropertiesFile.exists()

android {
    namespace = "com.museai.container"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.cerminsiji.warkopmuse"
        minSdk = 26
        targetSdk = 34
        versionCode = 42
        versionName = "1.9.12"

    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = if (hasEnvSigning) {
                    rootProject.file(envStoreFile!!)
                } else {
                    rootProject.file(keystoreProperties.getProperty("storeFile"))
                }
                storePassword = envStorePassword
                    ?: keystoreProperties.getProperty("storePassword")
                keyAlias = envKeyAlias
                    ?: keystoreProperties.getProperty("keyAlias")
                keyPassword = envKeyPassword
                    ?: keystoreProperties.getProperty("keyPassword")
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")

    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
