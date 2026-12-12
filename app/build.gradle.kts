import java.security.KeyStore

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val releaseVersionName = (findProperty("versionNameOverride") as String?)?.takeIf { it.isNotBlank() }
val releaseVersionCode = (findProperty("versionCodeOverride") as String?)?.toIntOrNull()

fun signingValue(env: String): String? = System.getenv(env)?.takeIf { it.isNotBlank() }

val keystoreFile = signingValue("KEYSTORE_FILE")
val keystorePassword = signingValue("KEYSTORE_PASSWORD")
val keystoreAlias = signingValue("KEY_ALIAS") ?: keystoreFile?.let { path ->
    val f = file(path)
    if (f.isFile) {
        KeyStore.getInstance("PKCS12").run {
            f.inputStream().use { load(it, keystorePassword?.toCharArray()) }
            aliases().toList().firstOrNull()
        }
    } else null
}

android {
    namespace = "io.github.lcebot.arcardia"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "io.github.lcebot.arcardia"
        // From Android 16 the NFC stack is the same mainline module on every phone, so one set of
        // hooks covers every release the app runs on.
        minSdk = 36
        targetSdk = 37
        versionCode = releaseVersionCode ?: 100
        versionName = releaseVersionName ?: "0.1.0"

        ndk {
            abiFilters += setOf("arm64-v8a")
        }
    }

    signingConfigs {
        if (keystoreAlias != null) create("release") {
            storeFile = file(keystoreFile!!)
            storeType = "PKCS12"
            storePassword = keystorePassword
            keyAlias = keystoreAlias
            keyPassword = signingValue("KEY_PASSWORD") ?: keystorePassword
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = true
            enableV4Signing = false
        }
    }

    // Unit tests exist only for this build type. Testing the release type lets CI build the APK from
    // the classes the tests compiled.
    testBuildType = "release"

    buildTypes {
        release {
            if (keystoreAlias != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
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

    buildFeatures {
        compose = true
    }

    // The one native library, Compose's graphics-path, ships already stripped, so there is nothing
    // left to strip, and CI installs no NDK to try with.
    packaging {
        jniLibs {
            keepDebugSymbols += "**/*.so"
        }
    }
}

dependencies {
    // The LSPosed half; the framework provides the API at runtime, so it is not packaged.
    compileOnly(libs.libxposed.api)
    // The app's half: the framework's own view of the module, and the preferences the hooks read.
    implementation(libs.libxposed.service)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    // Draws the transfer QR code; Arcardia never scans.
    implementation(libs.zxing.core)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)

    testImplementation(libs.kotlin.test.junit)
}
