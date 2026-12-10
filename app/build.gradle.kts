plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val runtimeEvaluation64Only = providers.gradleProperty("runtimeEvaluation64Only").orNull == "true"
val runtimeAbis = if (runtimeEvaluation64Only) listOf("arm64-v8a", "x86_64") else listOf("arm64-v8a", "armeabi-v7a", "x86_64")

android {
    namespace = "com.downbound.mobile"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.downbound.mobile"
        minSdk = 25
        targetSdk = 36
        versionCode = 68
        versionName = "0.28.9"
        testInstrumentationRunner = "com.downbound.mobile.ExportQaInstrumentation"
    }

    testBuildType = "release"

    // In-app language selection must remain available without a Play language split download.
    bundle {
        language { enableSplit = false }
    }
    splits {
        abi {
            isEnable = true
            reset()
            include(*runtimeAbis.toTypedArray())
            isUniversalApk = false
        }
    }
    sourceSets.getByName("main").jniLibs.srcDir("libs/source-ffmpeg")
    sourceSets.getByName("main").jniLibs.srcDir("libs/source-runtime")
    sourceSets.getByName("main").assets.srcDir("libs/source-runtime-notices")
    buildFeatures { compose = true }
    buildTypes {
        getByName("release") {
            // Production signing is supplied externally after verifying the release certificate.
            // Cold runtime initialization failed only in the minified release.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }

    packaging {
        jniLibs { useLegacyPackaging = true }
        resources.excludes += setOf(
            "/META-INF/AL2.0",
            "/META-INF/LGPL2.1",
            "/META-INF/DEPENDENCIES"
        )
    }
}

dependencies {
    implementation(platform("com.fasterxml.jackson:jackson-bom:2.23.0"))
    constraints {
        implementation("commons-io:commons-io:2.22.0")
        implementation("org.apache.commons:commons-compress:1.28.0")
    }
    implementation(files("libs/jlibtorrent-2.1.3.0.jar"))
    implementation("org.jsoup:jsoup:1.24.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    // Extractor Kotlin sources are compiled in this app; no old runtime AAR.
    implementation("com.fasterxml.jackson.core:jackson-databind:2.23.0")
    implementation("com.fasterxml.jackson.core:jackson-annotations:2.23")
    implementation("commons-io:commons-io:2.22.0")
    implementation("org.apache.commons:commons-compress:1.28.0")

    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

val verifySourceFFmpeg by tasks.registering {
    group = "verification"
    val runtimeDir = layout.projectDirectory.dir("libs/source-ffmpeg")
    inputs.dir(runtimeDir)
    doLast {
        for (abi in runtimeAbis) {
            for (name in listOf("libffmpeg.so", "libffprobe.so")) {
                val file = runtimeDir.file("$abi/$name").asFile
                check(file.isFile && file.length() > 1_000_000) { "Missing source-built runtime: $abi/$name" }
            }
        }
    }
}
tasks.named("preBuild") { dependsOn(verifySourceFFmpeg) }

val verifySourceRuntime by tasks.registering {
    group = "verification"
    val runtimeDir = layout.projectDirectory.dir("libs/source-runtime")
    inputs.dir(runtimeDir)
    doLast {
        for (abi in runtimeAbis) {
            for (name in listOf("libpython.so", "libpython.zip.so", "libqjs.so")) {
                val file = runtimeDir.file("$abi/$name").asFile
                check(file.isFile && file.length() > 1024) { "Missing rebuilt runtime: $abi/$name" }
            }
        }
    }
}
tasks.named("preBuild") { dependsOn(verifySourceRuntime) }
