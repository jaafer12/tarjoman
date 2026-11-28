import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val appVersionName: String = libs.versions.appVersionName.get()
val appVersionCode: Int = libs.versions.appVersionCode.get().toInt()

/*
 * Release signing. Locally: android/keystore.properties (never committed).
 * On GitHub Actions: the TARJOMAN_* environment variables from repository secrets.
 * Every release MUST use the same key, or phones refuse to install the update.
 */
val keystoreFile: File = rootProject.file("keystore.properties")
val keyProps: Properties? = keystoreFile.takeIf { it.isFile }?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }
fun signingValue(prop: String, env: String): String? = keyProps?.getProperty(prop) ?: System.getenv(env)

android {
    namespace = "com.jaafer12.tarjoman"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        // Never change after the first release: another id is another app.
        applicationId = "com.jaafer12.tarjoman"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        val store = signingValue("storeFile", "TARJOMAN_KEYSTORE")
        if (store != null) {
            create("release") {
                storeFile = if (keyProps != null) keystoreFile.parentFile.resolve(store) else file(store)
                storePassword = signingValue("storePassword", "TARJOMAN_STORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "TARJOMAN_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "TARJOMAN_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
            // Phones are ARM; leaving out x86 halves the offline-translation native libraries.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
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
}

base.archivesName = "Tarjoman-$appVersionName"

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    // On-device Arabic <-> Persian translation when there is no internet
    implementation(libs.mlkit.translate)
    // WebSocket for Gemini Live (voice-to-voice interpreting)
    implementation(libs.okhttp)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
}
