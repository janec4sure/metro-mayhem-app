plugins {
    kotlin("multiplatform") version "2.2.21"
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.compose") version "1.9.2"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
}
val generateBuildInfo by tasks.registering {
    val output = layout.buildDirectory.dir("generated/buildInfo/commonMain")
    val appVersion = "2.3.2"
    val appBuild = 40
    outputs.dir(output)
    inputs.property("version",appVersion)
    inputs.property("build",appBuild)
    doLast {
        val file = output.get().file("app/metromayhem/BuildInfo.kt").asFile
        file.parentFile.mkdirs()
        file.writeText("package app.metromayhem\nobject BuildInfo { const val version = \"$appVersion\"; const val build = $appBuild }\n")
    }
}
kotlin {
    androidTarget()
    iosArm64 { binaries.framework { baseName = "MetroMayhem"; isStatic = true } }
    iosSimulatorArm64 { binaries.framework { baseName = "MetroMayhem"; isStatic = true } }
    iosX64 { binaries.framework { baseName = "MetroMayhem"; isStatic = true } }
    sourceSets {
        val commonMain by getting { kotlin.srcDir(generateBuildInfo) }
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
            implementation("io.ktor:ktor-client-core:3.3.2")
        }
        androidMain.dependencies {
            implementation("androidx.activity:activity-compose:1.12.0")
            implementation("io.ktor:ktor-client-okhttp:3.3.2")
        }
        iosMain.dependencies { implementation("io.ktor:ktor-client-darwin:3.3.2") }
    }
}
android {
    namespace = "app.metromayhem"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.metromayhem.race"
        minSdk = 26
        targetSdk = 35
        versionCode = 40
        versionName = "2.3.2"
    }
    sourceSets["main"].manifest.srcFile("src/androidMain/AndroidManifest.xml")
    sourceSets["main"].res.srcDir("src/androidMain/res")
    buildTypes {
        getByName("release") {
            // Preview distribution uses the same signing key as debug previews.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
