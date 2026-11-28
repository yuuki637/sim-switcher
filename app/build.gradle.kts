plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "jp.yuukinet.simswitcher"
    compileSdk = 34
    defaultConfig {
        applicationId = "jp.yuukinet.simswitcher"
        minSdk = 29
        targetSdk = 34
        versionCode = 5
        versionName = "1.4"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    // Shizuku: 権限のあるプロセス経由でデータSIMを直接切り替えるために使用
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
