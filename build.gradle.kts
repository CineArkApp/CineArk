plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.compose.compiler) apply false
}

// Cross-module regression suites exercise internal contracts without exposing them to production.
subprojects {
    val testedLibraries = when (name) {
        "app-tv", "app-mobile" -> listOf("core", "feature")
        "feature" -> listOf("core")
        else -> emptyList()
    }.map { rootProject.project(it).layout.buildDirectory.get().asFile }
    if (testedLibraries.isNotEmpty()) {
        tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
            if (name.endsWith("UnitTestKotlin") || name.endsWith("AndroidTestKotlin")) {
                friendPaths.from(libraries.filter { file -> testedLibraries.any { file.startsWith(it) } })
            }
        }
    }
}
