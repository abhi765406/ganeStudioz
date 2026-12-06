plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.gameforge.editor"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.gameforge.editor"; minSdk = 24; targetSdk = 34
        versionCode = 1; versionName = "0.1"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    sourceSets.getByName("main")
    androidResources { noCompress += listOf("apk", "p12") }
}
dependencies {
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("com.android.tools.build:apksig:8.5.2")
}
