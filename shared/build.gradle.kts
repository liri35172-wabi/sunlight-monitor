plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android { namespace = "org.wabi.sunlight.shared"; compileSdk = 35
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    defaultConfig { minSdk = 26 }
}
dependencies { implementation("com.google.android.gms:play-services-wearable:19.0.0"); testImplementation("junit:junit:4.13.2") }
