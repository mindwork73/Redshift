plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.secrets)
}

android {
  namespace = "ru.redpillcloud.redshift"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.redshift.rkzvpt"
    minSdk = 24
    targetSdk = 36
    // Централизованная схема версионирования (semver).
    // Поднимай ВЕРСИЮ_ПРИЛОЖЕНИЯ при каждом релизе/сборке — versionCode
    // пересчитается автоматически, и Android корректно перезапишет APK.
    // Пока продукт не готов — держим мажор 0 (0.x.y).
    val appVersionName = System.getenv("APP_VERSION") ?: "0.4.8"
    val versionParts = appVersionName.split('.').map { it.toInt() }
    versionCode = versionParts[0] * 1_000_000 + versionParts[1] * 10_000 + versionParts[2] * 100
    versionName = appVersionName
    buildConfigField("boolean", "SUBSCRIPTION_RESERVE",
        (System.getenv("REDSHIFT_SUBSCRIPTION_RESERVE") != "off").toString())

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    // The tunnel core (libsingbox.so, libgojni.so) exists only for arm64. Shipping other ABIs from
    // AndroidX made x86/ARM-translating devices pick x86 and then fail to load the core.
    ndk { abiFilters += setOf("arm64-v8a") }
  }

  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  packaging {
    jniLibs {
      keepDebugSymbols += setOf("*/arm64-v8a/libsingbox.so")
      useLegacyPackaging = true
    }
    resources {
      // Duplicate licence/metadata files from third-party jars collide at merge time.
      // They are not runtime resources, so dropping them is safe.
      excludes += setOf(
        "META-INF/versions/9/previous-compilation-data.bin",
        "META-INF/{AL2.0,LGPL2.1}",
        "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST",
        "META-INF/LICENSE", "META-INF/LICENSE.txt", "META-INF/LICENSE.md",
        "META-INF/LICENSE-notice.md", "META-INF/NOTICE", "META-INF/NOTICE.txt", "META-INF/NOTICE.md",
        "META-INF/ASL2.0", "META-INF/*.version", "META-INF/com.android.tools/**",
        "**/*.kotlin_builtins", "kotlin-tooling-metadata.json"
      )
    }
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
}

dependencies {
  // gomobile bindings for the olcRTC (WebRTC-over-Telemost) client tunnel.
  implementation(fileTree("libs") { include("*.aar") })
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.okhttp)
  implementation(libs.androidx.work.runtime.ktx)
  // WorkManager runs on Room. Pin Room 2.7: the Room 2.5 that WorkManager 2.9 pulls in by itself
  // ships R8 rules without <init>(), so R8 full mode stripped WorkDatabase_Impl's constructor and
  // the app crashed on start (0.3.25).
  implementation(libs.androidx.room.runtime)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation("androidx.work:work-testing:2.9.1")
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
}
