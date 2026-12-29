import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// A release build signs with the key named in a keystore.properties, here or in
// .aurral-tv in the home folder (storeFile, storePassword, keyAlias, keyPassword),
// and with the debug key when there is none, so a sideloaded APK always installs.
// An update installs over an earlier build only when both have the same key.
val keystoreProperties = Properties().apply {
    listOf(rootProject.file("keystore.properties"), File(System.getProperty("user.home"), ".aurral-tv/keystore.properties"))
        .firstOrNull { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    // Lets tests run code that writes to the log.
    testOptions {
        unitTests.isReturnDefaultValues = true
        // The screen tests run the whole app, with its resources, on this computer.
        unitTests.isIncludeAndroidResources = true
        // Says what a failed test expected, where only the log can be read.
        unitTests.all { it.testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    }

    namespace = "com.aurral.tv"
    // Compose 1.13 and Coil 3.7 need the Android 37.1 APIs to compile against.
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "fr.aminminminn.aurraltv"
        minSdk = 24
        targetSdk = 36
        versionCode = 7
        versionName = "1.2.1"

        // Where the app looks for updates. A measuring build can be pointed at a pretend GitHub, to try updating itself.
        val pretend = providers.gradleProperty("updateFrom").orNull?.takeIf { providers.gradleProperty("walk").isPresent }
        buildConfigField("String", "UPDATE_FEED", "\"${pretend?.let { "$it/latest.json" } ?: "https://api.github.com/repos/Aminminminn/aurral-tv/releases/latest"}\"")
        buildConfigField("String", "UPDATE_DOWNLOADS", "\"${pretend ?: "https://github.com/Aminminminn/aurral-tv/releases/download"}/\"")
        providers.gradleProperty("asVersion").orNull?.takeIf { providers.gradleProperty("walk").isPresent }?.let { versionName = it; versionCode = 100 + it.substringAfterLast('.').toInt() }
    }

    signingConfigs {
        if (keystoreProperties.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The release with src/walk in it, which works the app by itself for measurements. It installs beside the real one.
    if (providers.gradleProperty("walk").isPresent) {
        buildTypes.getByName("release").applicationIdSuffix = ".walk"
        sourceSets.getByName("release") {
            kotlin.directories.add("src/walk/kotlin")
            manifest.srcFile("src/walk/AndroidManifest.xml")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// THIRD_PARTY_NOTICES.md in the project root is copied into the app's assets,
// so Settings → About → Licences shows exactly what the repository does.
abstract class CopyNotices : DefaultTask() {
    @get:InputFile
    abstract val source: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.mkdirs()
        source.get().asFile.copyTo(out.resolve("third_party_notices.md"), overwrite = true)
    }
}

androidComponents {
    onVariants { variant ->
        val copy = tasks.register<CopyNotices>("copy${variant.name.replaceFirstChar { it.uppercase() }}Notices") {
            source.set(rootProject.layout.projectDirectory.file("THIRD_PARTY_NOTICES.md"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(copy, CopyNotices::outputDir)
    }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.tv.material)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource.okhttp)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    // Media3 brings an older Guava, which has a known vulnerability (GHSA-xxph-c9ww-hj94).
    constraints { implementation(libs.guava) }

    testImplementation(libs.junit)
    testImplementation(libs.media3.test.utils)
    testImplementation(libs.robolectric)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
