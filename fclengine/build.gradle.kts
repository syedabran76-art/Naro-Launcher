plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    // Package must stay com.tungsten.fclauncher: the vendored JNI symbols are bound to these class names.
    namespace = "com.tungsten.fclauncher"
    compileSdk = 35
    ndkVersion = "27.0.12077973"

    defaultConfig {
        minSdk = 26
        ndk { abiFilters += listOf("arm64-v8a") }
        externalNativeBuild { cmake { arguments("-DANDROID_STL=c++_shared") } }
    }

    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    buildFeatures { prefab = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // Vendored upstream code is not ours to restyle; lint reports are still produced and uploaded.
    lint { abortOnError = false; xmlReport = true; htmlReport = true }

    // Prebuilt runtime inputs are assembled from the pinned FoldCraftLauncher commit by
    // scripts/prepare-engine-assets.sh (git-ignored output, nothing binary is committed).
    sourceSets.getByName("main") {
        assets.srcDir("build-inputs/assets")
        jniLibs.srcDir("build-inputs/jniLibs")
    }
    packaging { jniLibs { useLegacyPackaging = true; pickFirsts += listOf("**/libbytehook.so", "**/libc++_shared.so") } }
}

val checkEngineInputs by tasks.registering {
    doLast {
        val marker = file("build-inputs/READY")
        if (!marker.exists()) throw GradleException(
            "Engine inputs missing. Run ./scripts/fetch-engine.sh && ./scripts/prepare-engine-assets.sh first.")
    }
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(checkEngineInputs) }

dependencies {
    implementation("androidx.annotation:annotation:1.9.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    implementation("com.bytedance:bytehook:1.0.10")
    testImplementation("junit:junit:4.13.2")
}
