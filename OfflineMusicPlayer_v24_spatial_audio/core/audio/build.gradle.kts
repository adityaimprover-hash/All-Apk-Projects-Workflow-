plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val requestedAbis: List<String> = (project.findProperty("targetAbis") as String?)
    ?.split(",")
    ?.map { it.trim() }
    ?.filter { it.isNotEmpty() }
    ?: listOf("arm64-v8a", "armeabi-v7a", "x86_64")

val requireNativeDeps: String = (project.findProperty("requireNativeDeps") as String?) ?: "ON"

android {
    namespace = "com.offline.musicplayer.core.audio"
    compileSdk = 36

    defaultConfig {
        minSdk = 29
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild {
            cmake {
                cppFlags("-std=c++17", "-O2", "-fexceptions")
                arguments(
                    "-DANDROID_STL=c++_shared",
                    "-DREQUIRE_NATIVE_DEPS=$requireNativeDeps"
                )
            }
        }

        ndk {
            // arm64-v8a prioritized first for modern Android 10-16 devices
            abiFilters.clear()
            abiFilters += requestedAbis
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    testOptions {
        unitTests {
            // Pre-existing PlaybackErrorMappingTest builds media3 PlaybackException, which calls
            // android.os.SystemClock.elapsedRealtime(); return default values instead of
            // throwing "not mocked" so the JVM test task can run.
            isReturnDefaultValues = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.guava)

    api(libs.androidx.media3.exoplayer)
    api(libs.androidx.media3.session)
    api(libs.androidx.media3.common)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
