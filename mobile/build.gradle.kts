plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.plugin.compose") }
val sunlightStorePath = System.getenv("SUNLIGHT_STORE_FILE")?.takeIf { it.isNotBlank() }
val sunlightSigningValues = listOf(
    System.getenv("SUNLIGHT_STORE_PASSWORD"),
    System.getenv("SUNLIGHT_KEY_ALIAS"),
    System.getenv("SUNLIGHT_KEY_PASSWORD")
)
if (sunlightStorePath != null) require(sunlightSigningValues.all { !it.isNullOrBlank() }) {
    "SUNLIGHT_STORE_FILE requires SUNLIGHT_STORE_PASSWORD, SUNLIGHT_KEY_ALIAS and SUNLIGHT_KEY_PASSWORD"
}

android {
    signingConfigs {
        if (sunlightStorePath != null) create("sunlight") {
            storeFile = rootProject.file(sunlightStorePath)
            storePassword = System.getenv("SUNLIGHT_STORE_PASSWORD")
            keyAlias = System.getenv("SUNLIGHT_KEY_ALIAS")
            keyPassword = System.getenv("SUNLIGHT_KEY_PASSWORD")
        }
    }
    buildTypes {
        getByName("debug") {
            signingConfig = if (sunlightStorePath != null) signingConfigs.getByName("sunlight")
                else signingConfigs.getByName("debug")
        }
        getByName("release") {
            if (sunlightStorePath != null) signingConfig = signingConfigs.getByName("sunlight")
        }
    }
    namespace = "com.suntime.wear.mobile"; compileSdk = 35
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    defaultConfig { applicationId = "com.suntime.wear"; minSdk = 26; targetSdk = 35; versionCode = 2; versionName = "0.1.1" }
    buildFeatures { compose = true }
}
dependencies {
    implementation(project(":shared")); implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0"); implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7"); implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui"); implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.glance:glance-appwidget:1.1.1"); implementation("androidx.glance:glance-material3:1.1.1")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
}
