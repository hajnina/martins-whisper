plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val nativeEnabled = providers.gradleProperty("martins.native").orNull?.lowercase() == "true"
val vulkanEnabled = providers.gradleProperty("martins.vulkan").orNull?.lowercase() == "true"
// ABIs for the bundled whisper.cpp. Default keeps the release APK arm64-v8a only;
// the CI emulator gate overrides it (-PwhisperAbis=x86_64) for x86_64 system images.
val nativeAbis = providers.gradleProperty("whisperAbis").orNull
    ?.split(',')
    ?.map { it.trim() }
    ?.filter { it.isNotEmpty() }
    ?.takeIf { it.isNotEmpty() }
    ?: listOf("arm64-v8a")
// NDK used only by native builds. CI pins the official r27; the aarch64 sandbox can
// override it to the community r30 package installed by scripts/bootstrap-build.sh --with-ndk.
val nativeNdkVersion = providers.gradleProperty("martins.ndkVersion").orNull
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?: "27.0.12077973"
// CMake is resolved from the SDK. CI reuses the runner's preinstalled CMake instead of
// downloading the default one; override only when you know the SDK copy exists.
val nativeCmakeVersion = providers.gradleProperty("martins.cmakeVersion").orNull
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
    ?: "3.22.1"

android {
    namespace = "com.martins.whisper"
    compileSdk = 35

    // One committed debug key so every build (CI included) has the same signature:
    // `adb install -r` across builds never fails with INSTALL_FAILED_UPDATE_INCOMPATIBLE
    // (which would also wipe the downloaded model). Well-known Android debug pattern.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    defaultConfig {
        applicationId = "com.martins.whisper"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        if (nativeEnabled) {
            ndk {
                abiFilters += nativeAbis
            }
            externalNativeBuild {
                cmake {
                    arguments += listOf(
                        "-DCMAKE_BUILD_TYPE=Release",
                        "-DGGML_VULKAN=${if (vulkanEnabled) "ON" else "OFF"}",
                        "-DGGML_NATIVE=OFF",
                        "-DGGML_OPENMP=OFF",
                        "-DWHISPER_BUILD_TESTS=OFF",
                        "-DWHISPER_BUILD_EXAMPLES=OFF",
                        "-DWHISPER_BUILD_SERVER=OFF",
                    )
                    cppFlags += listOf("-std=c++17")
                }
            }
        }
    }

    buildTypes {
        debug {
            if (nativeEnabled) {
                externalNativeBuild {
                    cmake {
                        arguments += "-DCMAKE_BUILD_TYPE=Release"
                    }
                }
            }
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (nativeEnabled) {
                externalNativeBuild {
                    cmake {
                        arguments += "-DCMAKE_BUILD_TYPE=Release"
                    }
                }
            }
        }
    }

    if (nativeEnabled) {
        ndkVersion = nativeNdkVersion
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = nativeCmakeVersion
            }
        }
        packaging {
            jniLibs {
                useLegacyPackaging = false
                // whisper.cpp 1.9.5 also builds a standalone parakeet library. Nothing in this
                // app links it (libwhisper.so has no DT_NEEDED on it), so keep it out of the APK.
                excludes += "**/libparakeet.so"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

// scripts/host-jni-test.sh passes -Pwhisper.host.libDir=<build/host-native/lib> so the JVM
// test can System.loadLibrary("martins_whisper") and exercise the real JNI path on this host.
tasks.withType<Test>().configureEach {
    providers.gradleProperty("whisper.host.libDir").orNull?.let { dir ->
        val existing = System.getProperty("java.library.path").orEmpty()
        val joined = if (existing.isBlank()) dir else "$dir${File.pathSeparator}$existing"
        systemProperty("java.library.path", joined)
    }
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3:1.5.0-alpha16")
    implementation("androidx.graphics:graphics-shapes:1.1.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.compose.material:material-icons-core")

    testImplementation(testFixtures(project(":core")))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}
