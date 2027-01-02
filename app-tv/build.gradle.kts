import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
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

val dandanAppId = (
    (findProperty("DANDAN_APP_ID") as? String)
        ?: localProps.getProperty("dandan.app.id")
        ?: System.getenv("DANDAN_APP_ID")
        ?: ""
).trim().replace("\\", "\\\\").replace("\"", "\\\"")

val dandanAppSecret = (
    (findProperty("DANDAN_APP_SECRET") as? String)
        ?: localProps.getProperty("dandan.app.secret")
        ?: System.getenv("DANDAN_APP_SECRET")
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

if (providers.gradleProperty("requireReleaseSigning").orNull == "true" ||
    listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword).any { !it.isNullOrBlank() }) {
    require(hasReleaseSigning) { "Release 签名配置不完整或密钥库不存在，请检查 keystore.properties 或 RELEASE_* 环境变量。" }
}

val enableAbiSplit = (findProperty("splitAbi") as? String)?.toBooleanStrictOrNull()
    ?: gradle.startParameter.taskNames.any {
        it.contains("Release", ignoreCase = true) ||
            it.equals("assemble", ignoreCase = true) ||
            it.endsWith(":assemble", ignoreCase = true)
    }

android {
    namespace = "app.cineark.tv"
    compileSdk = 36
    buildToolsVersion = "35.0.0"

    defaultConfig {
        versionCode = 13
        versionName = "0.1.12"
        applicationId = "app.cineark.tv"
        buildConfigField("String", "EMBY_DEVICE_ID", "\"cineark-tv\"")
        buildConfigField("String", "EMBY_DEVICE_NAME", "\"Android TV\"")
        minSdk = 24
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "TMDB_API_KEY", "\"$tmdbApiKey\"")
        buildConfigField("String", "DANDAN_APP_ID", "\"$dandanAppId\"")
        buildConfigField("String", "DANDAN_APP_SECRET", "\"$dandanAppSecret\"")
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
            // 无正式证书时仅生成明确带 -unsigned 后缀的包，禁止用 Debug 证书发布。
            signingConfig = signingConfigs.findByName("release")
            if (!enableAbiSplit) {
                ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64") }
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
    androidResources {
        localeFilters += listOf("zh", "zh-rTW", "en", "ja", "ko")
    }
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
        abortOnError = true
        checkReleaseBuilds = true
    }
    sourceSets {
        getByName("test").java.srcDir("../testing/src/test/java")
        getByName("androidTest").java.srcDir("../testing/src/androidTest/java")
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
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
    implementation(project(":core"))
    implementation(project(":feature"))
    // Kotlin
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    // Network & Images
    implementation(libs.squareup.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.zxing.core)
    // Unit tests
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.squareup.mockwebserver)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// TV 的 Compose 布局只使用归一化后的尺寸。随单测运行，防止业务页重新混入系统 dp。
val checkTvLayoutUnits by tasks.registering {
    group = "verification"
    val sources = fileTree("src/main/java/app/cineark/tv") {
        include("app/**/*.kt", "feature/**/*.kt", "core/ui/**/*.kt", "core/crash/**/*.kt")
    }
    inputs.files(sources).withPathSensitivity(PathSensitivity.RELATIVE)
    doLast {
        val rawMetrics = Regex("""\b(screenWidthDp|screenHeightDp|smallestScreenWidthDp|displayMetrics|densityDpi)\b""")
        val violations = sources.files.flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                val code = line.substringBefore("//").trimStart()
                if (!code.startsWith("*") && rawMetrics.containsMatchIn(code)) {
                    "${file.name}:${index + 1} $code"
                } else null
            }
        }
        check(violations.isEmpty()) {
            "TV 布局请使用 LocalArkUiProfile、LocalDensity 或容器约束。\n" + violations.joinToString("\n")
        }
    }
}

tasks.withType<Test>().configureEach { dependsOn(checkTvLayoutUnits) }
