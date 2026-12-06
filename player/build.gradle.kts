plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.gameforge.player"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.gameforge.player"; minSdk = 24
        targetSdk = 29 // keeps resources.arsc rules simple for re-packaging
        versionCode = 1; versionName = "0.1"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    sourceSets.getByName("main")
}
dependencies { implementation("androidx.webkit:webkit:1.11.0") }
