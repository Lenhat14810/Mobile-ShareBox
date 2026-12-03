import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

val supabaseProperties = Properties()
val localProperties = rootProject.file("local.properties")
if (localProperties.isFile) localProperties.inputStream().use { supabaseProperties.load(it) }
val supabaseKey = providers.environmentVariable("SUPABASE_PUBLISHABLE_KEY")
    .orElse(supabaseProperties.getProperty("supabase.publishableKey", "")).get().trim()
require(supabaseKey.isEmpty() || Regex("sb_publishable_[A-Za-z0-9_-]+").matches(supabaseKey)) {
    "Set a Supabase publishable key. Privileged keys are forbidden in the Android build."
}
val supabaseUrl = providers.environmentVariable("SUPABASE_URL")
    .orElse(supabaseProperties.getProperty("supabase.url", "https://eonfzgegfdlppsifiqge.supabase.co/"))
    .get().trim().trimEnd('/') + "/"
require(Regex("https://[a-z0-9]+[.]supabase[.]co/").matches(supabaseUrl)) {
    "Set the HTTPS URL of the Supabase project."
}

android {
    namespace = "com.example.shareboxapp"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        applicationId = "com.example.shareboxapp"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$supabaseKey\"")
        buildConfigField("boolean", "SHAREBOX_DEMO_MODE", "false")
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    buildTypes {
        debug {
            val demo = providers.gradleProperty("shareboxDemoMode").orNull == "true"
            buildConfigField("boolean", "SHAREBOX_DEMO_MODE", demo.toString())
        }
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.1")
    implementation("androidx.navigation:navigation-fragment:2.8.9")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.8.7")
    implementation("androidx.lifecycle:lifecycle-livedata:2.8.7")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")
    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
}
