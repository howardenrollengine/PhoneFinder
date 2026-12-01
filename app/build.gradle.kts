import java.net.URI
import java.util.UUID
import java.util.zip.ZipInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.phonefinder"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.howardenrollengine.phonefinder"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        // Real phones are arm64; x86_64 is for the Android Studio emulator.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    // The release key lives outside the repo; its path and password come from
    // ~/.gradle/gradle.properties so they never get committed.
    val keystorePath = providers.gradleProperty("PHONEFINDER_KEYSTORE").orNull
    val keystorePassword = providers.gradleProperty("PHONEFINDER_KEYSTORE_PASSWORD").orNull
    signingConfigs {
        if (keystorePath != null && keystorePassword != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                keyAlias = "phonefinder"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.vosk.android) { artifact { type = "aar" } }
    implementation(libs.jna) { artifact { type = "aar" } }
}

// Downloads the small offline English speech model (Apache 2.0, ~40 MB) into
// assets the first time you build. Vosk's StorageService needs a `uuid` file
// next to the model so it knows when to re-unpack it on the device.
val voskModelUrl = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
val voskModelDir = layout.projectDirectory.dir("src/main/assets/model-en-us").asFile

val fetchVoskModel by tasks.registering {
    description = "Downloads the Vosk speech model into assets if it is missing."
    val outDir = voskModelDir
    val url = voskModelUrl
    onlyIf { !File(outDir, "uuid").exists() }
    doLast {
        outDir.deleteRecursively()
        outDir.mkdirs()
        println("Downloading $url ...")
        ZipInputStream(URI(url).toURL().openStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                // Strip the top-level "vosk-model-small-en-us-0.15/" folder.
                val rel = entry.name.substringAfter('/', "")
                if (rel.isEmpty()) continue
                val target = File(outDir, rel)
                if (entry.isDirectory) target.mkdirs()
                else {
                    target.parentFile.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                }
            }
        }
        File(outDir, "uuid").writeText(UUID.randomUUID().toString())
    }
}

tasks.named("preBuild") { dependsOn(fetchVoskModel) }
