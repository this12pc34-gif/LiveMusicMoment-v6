plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
  namespace = "com.livemusicmoment.app"
  compileSdk = 35
  defaultConfig {
    applicationId = "com.livemusicmoment.app"
    minSdk = 24
    targetSdk = 35
    versionCode = 10
    versionName = "10.0"
  }
  signingConfigs {
    getByName("debug") {
      storeFile = file("debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }
  buildTypes {
    debug {
      signingConfig = signingConfigs.getByName("debug")
    }
  }
  compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
  kotlinOptions { jvmTarget = "17" }
}
dependencies {
  implementation("androidx.credentials:credentials:1.3.0")
  implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
  implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
}
