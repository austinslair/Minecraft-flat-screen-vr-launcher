import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

val pluginName = "VoxyQuestBridge"
val pluginPackageName = "dev.voxyquest.bridge"
val addonDir = rootProject.projectDir.resolve("../../launcher/addons/$pluginName")

fun nonBlank(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }

val microsoftClientId = nonBlank(providers.gradleProperty("voxyquestMicrosoftClientId").orNull)
    ?: nonBlank(providers.environmentVariable("VOXYQUEST_MICROSOFT_CLIENT_ID").orNull)
    ?: "d17a73a2-707c-40f5-8c90-d3eda0956f10"

android {
    namespace = pluginPackageName
    compileSdk = 36

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        minSdk = 29
        manifestPlaceholders["godotPluginName"] = pluginName
        manifestPlaceholders["godotPluginPackageName"] = pluginPackageName
        buildConfigField("String", "GODOT_PLUGIN_NAME", "\"$pluginName\"")
        buildConfigField("String", "MICROSOFT_CLIENT_ID", "\"$microsoftClientId\"")
        setProperty("archivesBaseName", pluginName)
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
}

dependencies {
    implementation("org.godotengine:godot:4.7.2.stable")
    compileOnly(project(":pojlib"))
    compileOnly("androidx.annotation:annotation:1.7.1")
}

val syncToGodot by tasks.registering(Copy::class) {
    dependsOn("assembleDebug", "assembleRelease", ":pojlib:assembleDebug", ":pojlib:assembleRelease",
        ":mobileglues:assembleRelease")
    into(addonDir)
    from("export_scripts_template")
    from("build/outputs/aar/$pluginName-debug.aar") { into("bin/debug") }
    from("build/outputs/aar/$pluginName-release.aar") { into("bin/release") }
    from(project(":pojlib").layout.buildDirectory.file("outputs/aar/PojlibRuntime-debug.aar")) { into("bin/debug") }
    from(project(":pojlib").layout.buildDirectory.file("outputs/aar/PojlibRuntime-release.aar")) { into("bin/release") }
    // The renderer is always the optimized build, so debug APKs (which CI publishes) get the
    // same performance as release ones, and it is compiled once instead of twice.
    from(project(":mobileglues").layout.buildDirectory.file("outputs/aar/MobileGlues-release.aar")) {
        into("bin/debug")
        rename { "MobileGlues-debug.aar" }
    }
    from(project(":mobileglues").layout.buildDirectory.file("outputs/aar/MobileGlues-release.aar")) { into("bin/release") }
}
