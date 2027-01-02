plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.secrets)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.balaspeak.ym"
    minSdk = 23   // Android 6.0 — androidx.core 1.18 / Compose 1.10 refuse to go lower
    targetSdk = 36
    versionCode = 106
    versionName = "1.1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    ndk {
      // Universal build: every ABI Android runs on. 64-bit phones get the voice models
      // pre-placed by the installer (lib/arm64-v8a); 32-bit and x86 devices still install
      // and synthesise with the phone's own voices, then download the neural packs once.
      abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
    }
  }

  androidResources {
    // The built-in APK ships the voice models already unpacked. Storing them
    // uncompressed keeps install-time/copy-time CPU down; they are int8 weights
    // and barely compress anyway.
    noCompress += listOf("onnx", "bin", "txt", "json", "fbin")
  }

  signingConfigs {
    // A single, stable release key lives in keystore/ (see keystore/README.md).
    // KEYSTORE_PATH / STORE_PASSWORD / KEY_ALIAS / STORE_TYPE override it for
    // private builds (Play Store upload key, CI secrets, ...).
    val releaseKeystore = file(
      System.getenv("KEYSTORE_PATH") ?: "${rootDir}/keystore/balaspeak-release.p12"
    )
    if (releaseKeystore.exists()) {
      create("release") {
        storeFile = releaseKeystore
        val pass = System.getenv("STORE_PASSWORD")
          ?: runCatching { File(rootDir, "keystore/password.txt").readText().trim() }.getOrNull()
        storePassword = pass
        keyAlias = System.getenv("KEY_ALIAS") ?: "upload"
        keyPassword = System.getenv("KEY_PASSWORD") ?: pass
        storeType = System.getenv("STORE_TYPE")
          ?: if (releaseKeystore.extension.lowercase() in listOf("p12", "pfx")) "PKCS12" else "JKS"
        // Sign with every scheme AGP supports. v1 (JAR) is what older devices and
        // third-party APK installers look for; v2/v3 are what modern Android uses.
        enableV1Signing = true
        enableV2Signing = true
        enableV3Signing = true
      }
    }
    val debugKeystore = file("${rootDir}/debug.keystore")
    if (debugKeystore.exists()) {
      create("debugConfig") {
        storeFile = debugKeystore
        storePassword = "android"
        keyAlias = "androiddebugkey"
        keyPassword = "android"
      }
    }
  }

  buildTypes {
    release {
      // Shipped build: never debuggable, no debug logging (see proguard-rules.pro),
      // no debug tooling in the APK.
      isDebuggable = false
      isCrunchPngs = false
      isMinifyEnabled = !project.hasProperty("noMinify")
      isShrinkResources = !project.hasProperty("noMinify") && !project.hasProperty("noShrink")
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfigs.findByName("release")?.let { signingConfig = it }
    }
    debug {
      // Prefer an explicit debug keystore; otherwise sign debug builds with the
      // same stable release key so debug/ release APKs can replace each other.
      val dbg = signingConfigs.findByName("debugConfig")
        ?: signingConfigs.findByName("release")
      dbg?.let { signingConfig = it }
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  // The tinyasr engine is built per ABI by scripts/build-tinyasr-android.sh and
  // lands in src/main/jniLibs/<abi>/libtinyasr_jni.so (git-ignored). Without it the
  // app still builds and runs; the offline engine then simply is not offered.
  packaging {
    // No bundled native model libraries any more: every voice comes from the
    // phone's own TTS engine (Google Speech Services and friends).
    jniLibs {
      useLegacyPackaging = true
    }
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  // implementation(libs.coil.compose)
  implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  implementation(libs.mlkit.translate)
  // implementation(libs.play.services.location)
  implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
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
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}
