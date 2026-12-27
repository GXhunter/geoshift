plugins { id("com.android.application") }
android {
    namespace = "test.probe"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    defaultConfig { applicationId = "test.probe"; minSdk = 31; targetSdk = 37; versionCode = 4; versionName = "1.3" }
    buildTypes { getByName("debug") { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
