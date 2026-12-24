plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.ktlint)
  alias(libs.plugins.detekt)
}

detekt {
  buildUponDefaultConfig = true
  config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
}

ktlint {
  android.set(true)
}

val versionCodeOffset = 10_000
val localVersionBand = 1_000_000

val gitCommitCount =
  providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
    .standardOutput.asText.map { it.trim().toIntOrNull() ?: 0 }

android {
  namespace = "org.daemonlogic.scry"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "org.daemonlogic.scry"
    minSdk = 24
    targetSdk = 36

    val buildNumber = System.getenv("BUILD_NUMBER")?.toIntOrNull() ?: 0
    val commitCount = gitCommitCount.get()
    val computedVersionCode = if (buildNumber > 0) {
      versionCodeOffset + maxOf(buildNumber, commitCount)
    } else {
      versionCodeOffset + localVersionBand + commitCount
    }
    versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: computedVersionCode
    val buildSha = System.getenv("GIT_SHA") ?: "dev"
    versionName = "1.0.$versionCode+$buildSha"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    ndkVersion = "27.0.12077973"

    ndk {
      abiFilters += listOf("arm64-v8a")
    }

    externalNativeBuild {
      cmake {
        arguments += listOf("-DANDROID_STL=c++_static")
        abiFilters += listOf("arm64-v8a")
      }
    }
  }

  signingConfigs {
    create("release") {
      val keystorePath =
        System.getenv("ANDROID_KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
      keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: "upload"
      keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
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
  externalNativeBuild {
    cmake {
      path = file("src/main/cpp/CMakeLists.txt")
      version = "3.22.1"
    }
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  androidResources {
    noCompress += listOf("cact", "onnx", "bin")
  }
  lint {
    checkReleaseBuilds = false
    abortOnError = false
  }
  packaging {
    jniLibs {
      useLegacyPackaging = false
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

androidComponents {
  onVariants { variant ->
    variant.outputs.forEach { output ->
      (output as com.android.build.api.variant.impl.VariantOutputImpl)
        .outputFileName
        .set("app-arm64-v8a-${variant.name}.apk")
    }
  }
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  implementation(libs.onnxruntime.android)

  testImplementation(libs.onnxruntime.desktop)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.mockwebserver)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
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

configurations.configureEach {
  if (name.startsWith("test") || name.contains("UnitTest", ignoreCase = true)) {
    exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android")
  }
}

tasks.withType<Test>().configureEach {
  maxHeapSize = "2g"
  systemProperty("verifyArtifactNetwork", System.getProperty("verifyArtifactNetwork") ?: "false")
  systemProperty("verifyLargeModel", System.getProperty("verifyLargeModel") ?: "false")
}
