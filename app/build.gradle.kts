import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

val supabaseProperties = Properties()
val localProperties = rootProject.file("local.properties")
if (localProperties.isFile) localProperties.inputStream().use { supabaseProperties.load(it) }
val stagingDebug = providers.gradleProperty("shareboxStaging")
    .orElse(supabaseProperties.getProperty("sharebox.stagingDebug", "false")).get() == "true"
val environmentUrl = providers.environmentVariable("SUPABASE_URL")
val environmentKey = providers.environmentVariable("SUPABASE_PUBLISHABLE_KEY")
val publishableFormat = Regex("sb_publishable_[A-Za-z0-9_-]+")
val configuredKey = supabaseProperties.getProperty("supabase.publishableKey", "").trim()
val productionUrl = providers.gradleProperty("shareboxProductionUrl").get()
val configuredUrl = supabaseProperties.getProperty("supabase.url", productionUrl)
val supabaseKey = if (stagingDebug) configuredKey else environmentKey.orElse(configuredKey).get().trim()
require(supabaseKey.isEmpty() || publishableFormat.matches(supabaseKey)) {
    "Set a Supabase publishable key. Privileged keys are forbidden in the Android build."
}
val baseUrl = if (stagingDebug) configuredUrl else environmentUrl.orElse(configuredUrl).get()
val supabaseUrl = baseUrl.trim().trimEnd('/') + "/"
require(Regex("https://[a-z0-9]+[.]supabase[.]co/").matches(supabaseUrl)) {
    "Set the HTTPS URL of the Supabase project."
}
// Retain the original filenames for existing Production installs.
fun sessionFileSuffix(projectUrl: String): String =
    if (projectUrl == productionUrl) "" else "." + projectUrl.removePrefix("https://").removeSuffix("/")

val stagingUrl = providers.gradleProperty("shareboxStagingUrl").get()
require(stagingUrl != productionUrl && Regex("https://[a-z0-9]+[.]supabase[.]co/").matches(stagingUrl)) {
    "The Staging project must use a different Supabase origin."
}
val stagingKey = if (stagingDebug) {
    val suppliedUrl = environmentUrl.orNull?.trim()?.trimEnd('/')
    require(suppliedUrl == null || suppliedUrl == stagingUrl.trimEnd('/')) {
        "SUPABASE_URL must target ShareBox Staging when staging Debug is enabled."
    }
    val localStagingKey = supabaseProperties.getProperty("supabase.stagingPublishableKey", "")
    val key = (if (suppliedUrl == null) localStagingKey else environmentKey.orElse(localStagingKey).get()).trim()
    val reusesOtherProjectKey = supabaseUrl != stagingUrl && key == configuredKey
    require(publishableFormat.matches(key) && !reusesOtherProjectKey) {
        "Set supabase.stagingPublishableKey in local.properties or pass the Staging URL and publishable key together."
    }
    key
} else ""

android {
    namespace = "com.example.shareboxapp"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        applicationId = "com.example.shareboxapp"
        minSdk = 26
        targetSdk = 37
        versionCode = 5
        versionName = "1.0.6"
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$supabaseKey\"")
        buildConfigField("String", "SUPABASE_SESSION_SUFFIX", "\"${sessionFileSuffix(supabaseUrl)}\"")
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
    buildTypes {
        debug {
            if (stagingDebug) {
                buildConfigField("String", "SUPABASE_URL", "\"$stagingUrl\"")
                buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$stagingKey\"")
                buildConfigField("String", "SUPABASE_SESSION_SUFFIX", "\"${sessionFileSuffix(stagingUrl)}\"")
            }
        }
        release {
            optimization {
                // AGP 9.3 enables R8 and resource optimization together.
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) { variant ->
    if (stagingDebug) variant.enable = false
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.1")
    implementation("androidx.navigation:navigation-fragment:2.8.9")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.8.7")
    implementation("androidx.lifecycle:lifecycle-livedata:2.8.7")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.2.0")
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")
}
