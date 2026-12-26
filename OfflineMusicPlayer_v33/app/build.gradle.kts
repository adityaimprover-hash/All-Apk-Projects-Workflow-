plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.offline.musicplayer"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.offline.musicplayer"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Keep only English resources; drops unused locale strings shipped by AndroidX libs
        resourceConfigurations += listOf("en")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Use debug keystore fallback when no private release keystore is configured (e.g. CI verification builds)
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/*.version"
            excludes += "/META-INF/*.kotlin_module"
            excludes += "/META-INF/**/LICENSE*"
            excludes += "/META-INF/**/NOTICE*"
            excludes += "DebugProbesKt.bin"
            excludes += "kotlin/**"
            excludes += "**/*.kotlin_builtins"
        }
        jniLibs {
            useLegacyPackaging = false
            // core:audio and core:metadata each package the identical NDK libc++_shared.so
            pickFirsts += "**/libc++_shared.so"
            // arm64-v8a only: drop stray 32-bit / emulator .so files from dependencies
            excludes += "lib/armeabi-v7a/**"
            excludes += "lib/x86/**"
            excludes += "lib/x86_64/**"
        }
    }
}

val verifySoundFontAsset by tasks.registering {
    doLast {
        val sf2 = file("src/main/assets/soundfont/gm_compact.sf2")
        if (!sf2.exists() || sf2.length() < 1024L) {
            throw GradleException("Missing or invalid GM SoundFont asset at ${sf2.absolutePath}")
        }
        val header = sf2.inputStream().use { s -> ByteArray(12).also { s.read(it) } }
        val riff = String(header, 0, 4, Charsets.US_ASCII)
        val sfbk = String(header, 8, 4, Charsets.US_ASCII)
        if (riff != "RIFF" || sfbk != "sfbk") {
            throw GradleException("Invalid SF2 header in ${sf2.absolutePath}: expected RIFF/sfbk")
        }
    }
}

val verifyMeasuredHrirAssets by tasks.registering {
    doLast {
        val requireMeasured = (findProperty("requireMeasuredHrir")?.toString()?.equals("ON", ignoreCase = true) == true)
        val hrirDir = file("src/main/assets/hrir")
        val f44 = File(hrirDir, "hrir_measured_44100.omph")
        val f48 = File(hrirDir, "hrir_measured_48000.omph")
        val lic = File(hrirDir, "LICENSE.txt")
        if (requireMeasured) {
            listOf(f44, f48).forEach { f ->
                if (!f.exists() || f.length() < 1024L) {
                    throw GradleException("Missing measured SADIE II HRIR pack at ${f.absolutePath}. Run ./scripts/fetch_sadie2_hrtf.sh first.")
                }
                val magic = f.inputStream().use { s -> ByteArray(4).also { s.read(it) } }
                if (String(magic, Charsets.US_ASCII) != "OMPH") {
                    throw GradleException("Invalid OMPH header in ${f.absolutePath}")
                }
            }
            if (!lic.exists() || lic.length() < 40L) {
                throw GradleException("Missing SADIE II Apache-2.0 attribution file at ${lic.absolutePath}")
            }
        }
    }
}

tasks.named("preBuild") {
    dependsOn(verifySoundFontAsset, verifyMeasuredHrirAssets)
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:metadata"))
    implementation(project(":core:audio"))
    implementation(project(":core:data"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.documentfile)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.androidx.palette.ktx)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
}
