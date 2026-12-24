import java.time.Duration
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

// Version is injected by CI (-PversionCode=N -PversionName=0.1.N). Local builds default to 1 / 0.0.1-dev.
val forgeVersionCode = (findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
val forgeVersionName = (findProperty("versionName") as String?) ?: "0.0.1-dev"

// Release signing comes ONLY from environment variables (set by CI from repository secrets).
val keystoreFile: String? = System.getenv("FORGE_KEYSTORE_FILE")
val hasReleaseSigning = !keystoreFile.isNullOrBlank()

android {
    namespace = "com.namanbansal.forge"
    compileSdk = 37
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.namanbansal.forge"
        minSdk = 30
        targetSdk = 37
        versionCode = forgeVersionCode
        versionName = forgeVersionName
        externalNativeBuild {
            cmake {
                // qpdf + MozJPEG. arm64 only: other ABIs fall back to the pure Java compressor.
                abiFilters += "arm64-v8a"
                arguments += "-DANDROID_STL=c++_static"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(keystoreFile!!)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // The shipped APK is for phones: one ABI. (Debug keeps all of them so it still runs on emulators.)
            ndk { abiFilters += "arm64-v8a" }
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }
    }

    // PDFBox pulls in BouncyCastle, whose post-quantum parameter tables (4 MB) are never used by PDF encryption.
    packaging { resources { excludes += "org/bouncycastle/pqc/**" } }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true // Robolectric needs merged resources/manifest
            isReturnDefaultValues = true
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.pdfbox.android)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode)
    implementation(libs.zxing.core)
    implementation(libs.mlkit.subject)
    implementation(libs.mlkit.face)
    implementation(libs.androidsvg)
    implementation(libs.media3.transformer)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.effect)
    implementation(libs.media3.common)
    debugImplementation(libs.compose.ui.tooling)

    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
}

// A hung test must fail the build with a clear culprit instead of burning CI hours.
tasks.withType<Test>().configureEach {
    timeout.set(Duration.ofMinutes(50))
    // CI passes -PskipEveryToolSmoke outside pull requests (the PR run already covered it).
    if (project.hasProperty("skipEveryToolSmoke")) exclude("**/EveryToolSmokeTest*")
    // CI runners have 4 cores; two forks halve the Robolectric suite time. Local agents keep one.
    maxParallelForks = if (System.getenv("CI") == "true") 2 else 1
    testLogging { events("failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.SHORT }
    maxHeapSize = "3g"
}

// Unit tests run on the host JVM, so the same native sources are also built for the host and handed to the tests.
val hostNativeDir = layout.buildDirectory.dir("host-native")
val configureHostNative = tasks.register<Exec>("configureHostPdfNative") {
    commandLine("cmake", "-S", file("src/main/cpp").absolutePath, "-B", hostNativeDir.get().asFile.absolutePath, "-DCMAKE_BUILD_TYPE=Release")
}
val buildHostNative = tasks.register<Exec>("buildHostPdfNative") {
    dependsOn(configureHostNative)
    commandLine("cmake", "--build", hostNativeDir.get().asFile.absolutePath, "--parallel", "2")
}
tasks.withType<Test>().configureEach {
    dependsOn(buildHostNative)
    systemProperty("forge.nativepdf", hostNativeDir.get().file("libforgepdf.so").asFile.absolutePath)
}
