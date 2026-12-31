plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.google.devtools.ksp)
}

android {
  namespace = "app.bookera"
  compileSdk { version = release(37) }

  defaultConfig {
    applicationId = "app.bookera"
    minSdk = 26
    targetSdk = 36
    versionCode = 2
    versionName = "0.5.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Signing happens outside Gradle: the release workflow builds this unsigned APK and the
      // isolated publish job signs it with the owner's key (see docs/releasing.md).
    }
    debug {
      // Local builds sign debug APKs with the standard Android debug key (~/.android/debug.keystore).
    }
    // T20b: a local measuring build for the 10,000-book benchmark. Same shrinking and resources
    // as `release`, but signed with the debug key and with its own application id, so a large
    // generated library never touches the real app's data. Never publish an APK built from this
    // variant.
    create("benchmark") {
      initWith(getByName("release"))
      applicationIdSuffix = ".benchmark"
      versionNameSuffix = "-benchmark"
      signingConfig = signingConfigs.getByName("debug")
      matchingFallbacks += listOf("release")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
    isCoreLibraryDesugaringEnabled = true
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all {
        // Print the whole error in the build log: without it a failure on GitHub shows only a line number.
        it.testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
        val androidAllPath = "org/robolectric/android-all-instrumented/16-robolectric-13921718-i7"
        val m2Repo = File(System.getProperty("user.home"), ".m2/repository")
        val m2RobolectricDir = File(m2Repo, androidAllPath)
        // Robolectric's native runtime (SQLite, ICU) can't load android-all from a path with a
        // space, e.g. C:\Users\First Last\.m2 (it looks for "First%20Last"). Then use a
        // git-ignored repository inside the project, seeded from ~/.m2 when that copy exists.
        if (m2Repo.absolutePath.contains(' ')) {
          val localRepo = rootProject.file(".robolectric-m2")
          val localDir = File(localRepo, androidAllPath)
          it.systemProperty("robolectric.localRepository.dir", localRepo.absolutePath)
          if (m2RobolectricDir.isDirectory) {
            it.systemProperty("robolectric.offline", "true")
            it.systemProperty("robolectric.dependency.dir", localDir.absolutePath)
            it.doFirst {
              m2RobolectricDir.listFiles()?.forEach { src ->
                val dst = File(localDir, src.name)
                if (src.isFile && (!dst.isFile || dst.length() != src.length())) {
                  src.copyTo(dst, overwrite = true)
                }
              }
            }
          }
        } else if (m2RobolectricDir.isDirectory) {
          it.systemProperty("robolectric.offline", "true")
          it.systemProperty("robolectric.dependency.dir", m2RobolectricDir.absolutePath)
        }
      }
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Compile against the library versions the app actually ships with. Readium needs newer AndroidX
// (lifecycle 2.11 -> Compose 1.10+) on the runtime classpath only, so the app was compiled against
// Compose 1.7 from the BOM and crashed at runtime with NoSuchMethodError (FlowRow).
afterEvaluate {
    configurations.filter { it.name.endsWith("CompileClasspath") }.forEach { compile ->
        val runtime = configurations.findByName(compile.name.removeSuffix("CompileClasspath") + "RuntimeClasspath")
        if (runtime != null) compile.shouldResolveConsistentlyWith(runtime)
    }
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.appcompat)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.media3.common)
  implementation(libs.androidx.media3.session)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.paging.runtime)
  implementation(libs.androidx.paging.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.paging)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)

  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.pdfiumandroid)
  implementation(libs.readium.shared)
  implementation(libs.readium.streamer)
  implementation(libs.readium.navigator)
  testImplementation(libs.androidx.compose.ui.test.junit4)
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
  coreLibraryDesugaring(libs.desugar.jdk.libs)
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

// Robolectric reads assets from apk-for-local-test; AGP 9 does not invalidate that packaging task
// when src/main/assets changes, so asset-backed tests could keep testing a stale APK.
tasks.matching { it.name == "packageDebugUnitTestForUnitTest" }.configureEach {
  dependsOn("mergeDebugAssets")
  inputs.dir(layout.projectDirectory.dir("src/main/assets"))
    .withPropertyName("mainAssetsForRobolectric")
    .withPathSensitivity(org.gradle.api.tasks.PathSensitivity.RELATIVE)
}
