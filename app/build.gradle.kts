import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.ktlint)
  alias(libs.plugins.detekt)
  id("jacoco")
}

detekt {
  buildUponDefaultConfig = true
  config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
}

ktlint {
  android.set(true)
}

/**
 * Base for every generated `versionCode`.
 *
 * `versionCode` must only ever rise: Android refuses to install an APK whose
 * versionCode is lower than the installed copy and reports it as "package
 * appears to be invalid". Earlier schemes (a CI run number, a local band or a
 * one-off 2_000_000 override) could produce a code lower than an already
 * published build, so the next APK refused to install over the last one. This
 * base sits above every code shipped so far. Each release tag (`v1.0.N`) adds a
 * fixed step of [tagVersionStep], so the code advances with the tag and cannot
 * fall behind it when git history changes.
 */
val localProperties =
  Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
  }
val localPredictFunApiKey = localProperties.getProperty("PREDICT_FUN_API_KEY")
val projectPredictFunApiKey = project.findProperty("PREDICT_FUN_API_KEY")?.toString()
val envPredictFunApiKey = System.getenv("PREDICT_FUN_API_KEY")
val predictFunApiKeyRaw =
  listOf(localPredictFunApiKey, projectPredictFunApiKey, envPredictFunApiKey)
    .firstOrNull { !it.isNullOrBlank() }
    ?: ""
val predictFunApiKey = predictFunApiKeyRaw.trim()

val versionCodeBase = 20_000_000
val tagVersionStep = 10_000

fun gitText(vararg args: String): String =
  providers
    .exec {
      commandLine(listOf("git") + args)
      isIgnoreExitValue = true
    }
    .standardOutput.asText.get().trim()

val latestTag =
  gitText("tag", "--sort=-v:refname", "--merged", "HEAD", "--list", "v*")
    .lineSequence()
    .firstOrNull()
    .orEmpty()
val latestTagNumber =
  Regex("""^v(\d+)\.(\d+)\.(\d+)$""").matchEntire(latestTag)?.let { m ->
    m.groupValues[1].toInt() * 1000 + m.groupValues[2].toInt() * 100 + m.groupValues[3].toInt()
  }
val commitsSinceTag =
  if (latestTagNumber == null) {
    0
  } else {
    gitText("rev-list", "--count", "$latestTag..HEAD").toIntOrNull() ?: 0
  }
val gitCommitCount = gitText("rev-list", "--count", "HEAD").toIntOrNull() ?: 0
val computedVersionCode =
  if (latestTagNumber == null) {
    versionCodeBase + gitCommitCount
  } else {
    versionCodeBase + latestTagNumber * tagVersionStep +
      commitsSinceTag.coerceIn(0, tagVersionStep - 1)
  }

android {
  namespace = "org.daemonlogic.scry"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "org.daemonlogic.scry"
    minSdk = 24
    targetSdk = 36

    versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: computedVersionCode
    val buildSha = System.getenv("GIT_SHA") ?: "dev"
    versionName = System.getenv("VERSION_NAME") ?: (latestTag.ifBlank { "dev" })

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    buildConfigField(
      "String",
      "PREDICT_FUN_API_KEY",
      "\"${predictFunApiKey.replace("\\", "\\\\").replace("\"", "\\\"")}\"",
    )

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
      enableUnitTestCoverage = true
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

ksp {
  arg("room.schemaLocation", "${project.projectDir}/schemas")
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
  implementation(libs.androidx.compose.material.icons.extended)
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

jacoco {
  toolVersion = "0.8.12"
}

tasks.register<JacocoReport>("coreCalculationCoverageReport") {
  dependsOn("testDebugUnitTest")
  group = "verification"
  description = "JaCoCo coverage report for Scry core calculation modules."

  reports {
    xml.required.set(true)
    html.required.set(true)
    csv.required.set(false)
  }

  val coverageExcludes = listOf(
    "**/R.class",
    "**/R$*.class",
    "**/BuildConfig.*",
    "**/Manifest*.*",
    "**/*Test*.*",
    "android/**/*.*",
  )

  val kotlinClasses = fileTree("${buildDir}/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes") {
    include("org/daemonlogic/scry/core/**")
    include("org/daemonlogic/scry/domain/quant/**")
    include("org/daemonlogic/scry/domain/MarketEdgeEvaluator*")
    include("org/daemonlogic/scry/domain/QuantileProbabilityEstimator*")
    include("org/daemonlogic/scry/domain/alignment/**")
    include("org/daemonlogic/scry/domain/chart/**")
    include("org/daemonlogic/scry/domain/decision/DecisionStripCalculator*")
    include("org/daemonlogic/scry/domain/AlignPredictionToSpot*")
    include("org/daemonlogic/scry/domain/BucketClockScheduler*")
    include("org/daemonlogic/scry/domain/HorizonFeedRouter*")
    exclude(coverageExcludes)
  }
  val javaClasses = fileTree("${buildDir}/intermediates/javac/debug/compileDebugJavaWithJavac/classes") {
    include("org/daemonlogic/scry/core/**")
    include("org/daemonlogic/scry/domain/quant/**")
    include("org/daemonlogic/scry/domain/MarketEdgeEvaluator*")
    include("org/daemonlogic/scry/domain/QuantileProbabilityEstimator*")
    include("org/daemonlogic/scry/domain/alignment/**")
    include("org/daemonlogic/scry/domain/chart/**")
    include("org/daemonlogic/scry/domain/decision/DecisionStripCalculator*")
    include("org/daemonlogic/scry/domain/AlignPredictionToSpot*")
    include("org/daemonlogic/scry/domain/BucketClockScheduler*")
    include("org/daemonlogic/scry/domain/HorizonFeedRouter*")
    exclude(coverageExcludes)
  }

  classDirectories.setFrom(files(kotlinClasses, javaClasses))
  sourceDirectories.setFrom(files("src/main/java", "src/main/kotlin"))
  executionData.setFrom(
    fileTree(buildDir) {
      include("outputs/unit_test_code_coverage/debugUnitTest/testDebugUnitTest.exec")
      include("jacoco/testDebugUnitTest.exec")
    },
  )
}
