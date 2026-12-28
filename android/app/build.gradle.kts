import java.util.Properties

plugins {
    alias(libs.plugins.android.application)   // AGP 9: Kotlin support is built in
}

// Lets a checkout install over an app that was first sideloaded under a different id, without
// that id living in the published source. Set `app.applicationId=...` in local.properties
// (gitignored); everyone else builds app.airplanemodecode.
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "app.airplanemodecode"
    compileSdk = 37
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = localProperties.getProperty("app.applicationId") ?: "app.airplanemodecode"
        // A second install (a test build beside the real one) can carry its own name on the home screen:
        // `app.appName=Airplane Mode Code Test` in local.properties, with its own app.applicationId.
        manifestPlaceholders["appName"] = localProperties.getProperty("app.appName") ?: "Airplane Mode Code"
        // The label under the home-screen icon: short enough that launchers don't cut it ("Airplane Mode…").
        // The full name stays the app's own (app info, Settings). A test build's app.appName is used for both.
        manifestPlaceholders["launcherLabel"] = localProperties.getProperty("app.appName") ?: "Air Mode Code"
        minSdk = 30
        // Apps targeting API 29+ can't exec binaries from their own writable data directory: proot and its
        // loader ship as jniLibs instead and run from nativeLibraryDir (Sandbox); proot maps the guest's binaries.
        targetSdk = 37
        versionCode = 57
        versionName = "2.12.4"
        ndk { abiFilters += "arm64-v8a" }
    }

    // Release signing comes from local.properties (gitignored), never from the repo:
    //   signing.storeFile=keystore/release.jks   (relative to the project root)
    //   signing.storePassword=…  signing.keyAlias=…  signing.keyPassword=…
    // Every update must be signed with the same key, or it won't install over the previous one.
    val releaseSigning = localProperties.getProperty("signing.storeFile")?.let { store ->
        signingConfigs.create("release") {
            storeFile = rootProject.file(store)
            storePassword = localProperties.getProperty("signing.storePassword")
            keyAlias = localProperties.getProperty("signing.keyAlias")
            keyPassword = localProperties.getProperty("signing.keyPassword")
        }
    }
    buildTypes {
        release {
            signingConfig = releaseSigning
            // R8 drops unused Kotlin/library code (~2 MB). The stock rules keep classes with native
            // methods by name, which is what libtermux's JNI entry points need. Keep each release's
            // build/outputs/mapping/release/mapping.txt to read its stack traces.
            // `app.minify=false` in local.properties builds a test release without R8: bigger, but its
            // stack traces read as written, and it tells a shrinking problem from any other.
            val minify = localProperties.getProperty("app.minify") != "false"
            isMinifyEnabled = minify
            isShrinkResources = minify
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures { aidl = true }   // IShellService, Phone Use's Shizuku user service interface

    // No AppCompat here, so its advice on custom views doesn't apply.
    lint { disable += listOf("AppCompatCustomView") }

    // Assets are binaries and an already-gzipped tarball. Leaving aapt to compress them makes
    // AssetManager refuse to stream anything over ~1 MB, which is what broke the rootfs unpack.
    androidResources {
        noCompress += listOf("tgz", "so", "2", "ttf")   // ttf: Font.Builder maps it in place
    }

    // libtermux, built from source so it's 16 KB page-aligned (see src/main/cpp/CMakeLists.txt).
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }
    // terminal-emulator's AAR ships its own (4 KB-aligned) libtermux.so; ours is packaged first.
    // Legacy packaging: Android unpacks the native libraries to nativeLibraryDir, proot and its loader
    // among them, the one place this app may exec from (Sandbox).
    packaging {
        jniLibs {
            pickFirsts += "lib/*/libtermux.so"
            useLegacyPackaging = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(libs.termux.terminal.view)
    // Phone Use: adb-shell access through the Shizuku app; see module/phone/ShizukuBridge.
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    // Offline Model: Gemini Nano through Android's AICore (see module/offline/Nano). Google's ML Kit Prompt API,
    // which is the only way an app reaches AICore; it brings Play services' base libraries and Kotlin coroutines.
    implementation(libs.mlkit.genai.prompt)
    // Unit tests (src/test), which run on the build machine: the Offline Model bridge is plain Kotlin apart from
    // the model itself. org.json as the phone has it (a port of Android's own: the one in the Android jar the tests
    // see only throws, and the reference library reads JSON more strictly than Android does).
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
    testImplementation(libs.android.json)
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }
