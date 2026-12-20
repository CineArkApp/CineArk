import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.compose.compiler)
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use(::load)
}
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use(::load)
}

val tmdbApiKey = (
    (findProperty("TMDB_API_KEY") as? String)
        ?: localProps.getProperty("tmdb.api.key")
        ?: System.getenv("TMDB_API_KEY")
        ?: ""
).trim().replace("\\", "\\\\").replace("\"", "\\\"")

val releaseStoreFile = (keystoreProps.getProperty("storeFile") ?: System.getenv("RELEASE_STORE_FILE"))?.trim()
val releaseStorePassword = (keystoreProps.getProperty("storePassword") ?: System.getenv("RELEASE_STORE_PASSWORD"))?.trim()
val releaseKeyAlias = (keystoreProps.getProperty("keyAlias") ?: System.getenv("RELEASE_KEY_ALIAS"))?.trim()
val releaseKeyPassword = (keystoreProps.getProperty("keyPassword") ?: System.getenv("RELEASE_KEY_PASSWORD"))?.trim()
val hasReleaseSigning = !releaseStoreFile.isNullOrBlank() &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank() &&
    file(releaseStoreFile).exists()

val enableAbiSplit = (findProperty("splitAbi") as? String)?.toBooleanStrictOrNull()
    ?: gradle.startParameter.taskNames.any {
        it.contains("Release", ignoreCase = true) ||
            it.equals("assemble", ignoreCase = true) ||
            it.endsWith(":assemble", ignoreCase = true)
    }

android {
    namespace = "app.cineark.tv"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "app.cineark.tv"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "TMDB_API_KEY", "\"$tmdbApiKey\"")
        resourceConfigurations += listOf("zh", "zh-rTW", "en", "ja", "ko")
    }

    splits {
        abi {
            isEnable = enableAbiSplit
            reset()
            include("armeabi-v7a", "arm64-v8a")
            isUniversalApk = false
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            if (!enableAbiSplit) {
                ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
            }
        }
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            if (!enableAbiSplit) {
                ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64") }
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        jniLibs {
            useLegacyPackaging = false
            pickFirsts += "**/libc++_shared.so"
        }
        resources {
            pickFirsts += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.3")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.startup)
    implementation(libs.androidx.profileinstaller)
    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // Media3 / ExoPlayer + GPL-3.0 FFmpeg audio decoder + ASS/SSA renderer
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    implementation(libs.jellyfin.media3.ffmpeg)
    implementation(libs.peerless.ass.media)
    implementation(libs.peerless.ass.kt)
    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    // Kotlin
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    // Network & Images
    implementation(libs.squareup.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    // QR Code generation for LAN login / route / backup pages
    implementation(libs.zxing.core)
    // Unit tests
    testImplementation(libs.junit)
}
