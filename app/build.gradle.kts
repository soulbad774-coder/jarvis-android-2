import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.jarvis.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.jarvis.android"
        minSdk = 24
        targetSdk = 36
        versionCode = 5
        versionName = "0.3.0"
        // Phones only (ONNX Runtime ships native code per CPU type).
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    splits {
        abi {
            isEnable = false
        }
    }

    // The release key never enters the repo: scripts/android_release.py passes its path and
    // password (from the macOS Keychain) as environment variables. Without them the release
    // build is unsigned. Android installs an update only if it is signed with this same key.
    val releaseKeystore = System.getenv("JARVIS_KEYSTORE")
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("JARVIS_KEYSTORE_PASSWORD")
                keyAlias = "jarvis"
                keyPassword = System.getenv("JARVIS_KEYSTORE_PASSWORD")
            }
        }
    }

    // Two distributions of the same app (same applicationId, so settings and keys carry over):
    //  github: the signed APK from GitHub releases. Ads, but no Play purchase (it can't work there),
    //          Gemini may operate the screen step by step after the user's Allow (sideloaded, opt-in).
    //  play:   Google Play. Occasional ads with a ₹99 ad-free pass; Gemini never operates the
    //          screen through Accessibility (Play forbids AI agents doing so); voice navigation stays.
    // AdMob, both builds. Google's published test IDs; real ones come from ~/.gradle/gradle.properties
    // (ADMOB_APP_ID, ADMOB_BANNER_ID, ADMOB_INTERSTITIAL_ID), never the repo.
    fun admob(name: String, test: String) = providers.gradleProperty(name).orNull ?: test
    defaultConfig.manifestPlaceholders["admobAppId"] = admob("ADMOB_APP_ID", "ca-app-pub-3940256099942544~3347511713")
    defaultConfig.buildConfigField("String", "ADMOB_BANNER_ID", "\"${admob("ADMOB_BANNER_ID", "ca-app-pub-3940256099942544/9214589741")}\"")
    // Phones that always get test ads (ADMOB_TEST_DEVICES, comma-separated hashed IDs from the SDK's
    // log), so the developer's own testing never counts as invalid traffic on the real ad units.
    defaultConfig.buildConfigField("String", "ADMOB_TEST_DEVICES", "\"${admob("ADMOB_TEST_DEVICES", "")}\"")
    defaultConfig.buildConfigField("String", "ADMOB_INTERSTITIAL_ID", "\"${admob("ADMOB_INTERSTITIAL_ID", "ca-app-pub-3940256099942544/1033173712")}\"")
    flavorDimensions += "store"
    productFlavors {
        create("github") {
            dimension = "store"
            buildConfigField("boolean", "ADS", "false")
            buildConfigField("boolean", "PLAY_BILLING", "false")
            buildConfigField("boolean", "AI_SCREEN_CONTROL", "true")
            buildConfigField("String", "STORE", "\"github\"")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // SpeexDSP's echo canceller (BSD), built from src/main/cpp.
    ndkVersion = "27.0.12077973"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    // Android calls such as Log do nothing in local unit tests instead of throwing.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.okhttp)
    // Offline speech for local commands (Vosk, Apache 2.0); the model comes from fetchVoskModel.
    implementation(libs.vosk.android)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // Usage statistics (opt-in, allowlisted events only; see data/UsageStats).
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.functions)
    // Ads and Google's consent form (both builds); the ad-free pass (Play build only).
    implementation(libs.play.services.ads)
    implementation(libs.ump)

    testImplementation(libs.junit)
    // Android's own org.json is a stub in local unit tests.
    testImplementation(libs.org.json)
}

// Vosk's small Indian-English model (Apache 2.0, 36 MB zip): too big for git, so it is
// downloaded once at build time and checked against a pinned SHA-256.
val voskModel = "vosk-model-small-en-in-0.4"
val voskSha256 = "20663dcac4d5cb783a579c54d98339344a688e4ec6e1b4a4b059fd1235454cc7"
val voskAssets = layout.buildDirectory.dir("generated/vosk-assets")

val fetchVoskModel by tasks.registering {
    val out = voskAssets.get().asFile
    outputs.dir(out)
    doLast {
        if (out.resolve("vosk/am/final.mdl").exists()) return@doLast
        val zip = temporaryDir.resolve("$voskModel.zip")
        uri("https://alphacephei.com/vosk/models/$voskModel.zip").toURL().openStream().use { input ->
            zip.outputStream().use { input.copyTo(it) }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(zip.readBytes())
            .joinToString("") { "%02x".format(it) }
        check(digest == voskSha256) { "Vosk model download doesn't match its pinned hash ($digest)" }
        project.copy {
            from(zipTree(zip))
            into(out)
            exclude("**/README")
            eachFile { path = path.replaceFirst(voskModel, "vosk") }
            includeEmptyDirs = false
        }
    }
}

android.sourceSets["main"].assets.srcDir(voskAssets)
tasks.named("preBuild") { dependsOn(fetchVoskModel) }

// Firebase config (app/google-services.json) is private to the publisher and not in the repo.
// Without it the build still works; usage statistics are then simply off.
if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")
