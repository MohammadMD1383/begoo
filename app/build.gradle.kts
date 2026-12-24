import groovy.json.JsonSlurper
import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

val modelVersion = "1.6"
val modelAsset = "shenava-rizeh-v$modelVersion.tzf"

@Suppress("UNCHECKED_CAST")
val upstream = JsonSlurper().parse(rootProject.file("engine/UPSTREAM.json")) as Map<String, Any>
val engineBuild = (upstream["build"] as Number).toLong()

/** "owner/name" of the GitHub repository that publishes engine and app updates, or "" if unknown. */
fun updateRepository(): String {
    val named = providers.gradleProperty("begoo.repo").orNull?.trim().orEmpty()
    if (named.isNotEmpty()) return named
    val onGitHub = providers.environmentVariable("GITHUB_REPOSITORY").orNull?.trim().orEmpty()
    if (onGitHub.isNotEmpty()) return onGitHub
    val config = rootProject.file(".git/config")
    if (!config.isFile) return ""
    return Regex("""github\.com[:/]([\w.-]+/[\w.-]+?)(?:\.git)?\s""").find(config.readText() + "\n")?.groupValues?.get(1).orEmpty()
}

fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

// Release signing: signing.properties for local builds, environment variables on CI (docs/RELEASING.md).
val signing = Properties().apply {
    rootProject.file("signing.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
fun signingValue(key: String, env: String): String? =
    signing.getProperty(key) ?: providers.environmentVariable(env).orNull?.takeIf { it.isNotBlank() }

android {
    namespace = "app.begoo"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.begoo"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "1.0.3"

        buildConfigField("String", "UPDATE_REPO", "\"${updateRepository()}\"")
        buildConfigField("String", "MODEL_VERSION", "\"$modelVersion\"")
        buildConfigField("String", "MODEL_ASSET", "\"model/$modelAsset\"")
        buildConfigField("String", "MODEL_SHA256", "\"${sha256(file("src/main/assets/model/$modelAsset"))}\"")
        buildConfigField("long", "ENGINE_BUILD", "${engineBuild}L")
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    androidResources {
        // The engine maps the model straight out of the APK, which needs it uncompressed.
        noCompress += listOf("tzf", "onnx")
        localeFilters += listOf("en", "fa")
    }

    signingConfigs {
        val store = signingValue("storeFile", "SIGNING_STORE_FILE")
        if (store != null) {
            create("release") {
                storeFile = rootProject.file(store)
                storePassword = signingValue("storePassword", "SIGNING_STORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "SIGNING_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "SIGNING_KEY_PASSWORD")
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
    }

    // One APK per processor type, plus one that runs everywhere.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    // The app can show itself in either language, whatever the phone's is.
    bundle.language.enableSplit = false

    sourceSets.getByName("main").jniLibs.directories.add(rootProject.file("engine/prebuilt").path)

    buildFeatures {
        aidl = true
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.maxHeapSize = "2g" }
        }
    }

    lint {
        warningsAsErrors = false
        abortOnError = true
        disable += listOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable")
    }

    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.lifecycle.compose)
    implementation(libs.androidx.work)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
