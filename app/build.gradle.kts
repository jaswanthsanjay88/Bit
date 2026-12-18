import java.io.FileInputStream
import java.time.Instant
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.google.dagger.hilt)
}

val gitCommitHashProvider = providers.exec {
    commandLine("git", "rev-parse", "--short", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().ifBlank { "unknown" } }.orElse("unknown")

val gitStatusProvider = providers.exec {
    commandLine("git", "status", "--porcelain")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().isEmpty().toString() }.orElse("true")

val localPropertiesFile = rootProject.file("local.properties")

android {
    namespace = "com.bit"
    compileSdk = 37
    ndkVersion = "28.2.13676358"

    val isBuildingBundle = gradle.startParameter.taskNames.any { it.contains("bundle", ignoreCase = true) }
    val isPlayStoreTarget = project.hasProperty("playstore") ||
        project.hasProperty("play") ||
        System.getenv("TARGET_STORE")?.equals("playstore", ignoreCase = true) == true ||
        System.getenv("PLAY_STORE_BUILD")?.equals("true", ignoreCase = true) == true ||
        project.findProperty("distribution") == "playstore" ||
        isBuildingBundle

    defaultConfig {
        applicationId = "com.bit.agent"
        minSdk = 29
        targetSdk = 36
        versionCode = 100
        versionName = "2.2.2"
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        val gitHash = gitCommitHashProvider.get()
        val isClean = gitStatusProvider.get()
        val buildIso = Instant.now().toString()
        buildConfigField("String", "GIT_COMMIT_HASH", "\"$gitHash\"")
        buildConfigField("String", "BUILD_TIME_ISO", "\"$buildIso\"")
        buildConfigField("boolean", "IS_HEAD_COMMIT", isClean)
        buildConfigField("String", "ALIAS", getProperty("ALIAS"))
        buildConfigField("Long", "BUILD_TIMESTAMP", "${System.currentTimeMillis()}L")
        buildConfigField("int", "BETA_EXPIRY_DAYS", "0")
        buildConfigField("boolean", "ENABLE_GITHUB_UPDATES", (!isPlayStoreTarget).toString())
        buildConfigField("boolean", "FEATURE_BITNET_ENGINE", "true")
        buildConfigField(
            "String",
            "GITHUB_CLIENT_ID",
            getProperty("GITHUB_CLIENT_ID", "").ifBlank { getProperty("BIT_GITHUB_CLIENT_ID", "") },
        )
    }
    splits {
        abi {
            isEnable = !isBuildingBundle
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }

    sourceSets {
        getByName("release") {
            if (isPlayStoreTarget) {
                manifest.srcFile("src/playstore/AndroidManifest.xml")
            }
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    androidResources {
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:<dir>_*:!CVS:!thumbs.db:!picasa.ini:!*~:qnnlibs.tar.xz"
    }

    signingConfigs {
        create("release") {
            val localProps = Properties().apply {
                val propFile = rootProject.file("local.properties")
                if (propFile.exists()) {
                    FileInputStream(propFile).use { load(it) }
                }
            }

            val ksPath = System.getenv("KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
                ?: localProps.getProperty("storeFile")?.takeIf { it.isNotBlank() }
                ?: rootProject.file("release-key.jks").absolutePath

            val ksFile = file(ksPath)
            if (ksFile.exists()) {
                val ksPass = System.getenv("KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
                    ?: localProps.getProperty("storePassword")?.takeIf { it.isNotBlank() }
                val alias = System.getenv("KEY_ALIAS")?.takeIf { it.isNotBlank() }
                    ?: localProps.getProperty("keyAlias")?.takeIf { it.isNotBlank() }
                val keyPass = System.getenv("KEY_PASSWORD")?.takeIf { it.isNotBlank() }
                    ?: localProps.getProperty("keyPassword")?.takeIf { it.isNotBlank() }

                if (!ksPass.isNullOrBlank() && !alias.isNullOrBlank() && !keyPass.isNullOrBlank()) {
                    storeFile = ksFile
                    storePassword = ksPass.trim()
                    keyAlias = alias.trim()
                    keyPassword = keyPass.trim()
                }
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("int", "BETA_EXPIRY_DAYS", "30") // Debug builds expire after 30 days
            buildConfigField("String", "BUILD_TYPE_NAME", "\"debug\"")
        }
        release {
            buildConfigField("int", "BETA_EXPIRY_DAYS", "0") // 0 = Never expires (production)
            buildConfigField("String", "BUILD_TYPE_NAME", "\"release\"")
            isMinifyEnabled = true
            isShrinkResources = true
            val relConfig = signingConfigs.findByName("release")
            if (relConfig?.storeFile != null && !relConfig.storePassword.isNullOrBlank()) {
                signingConfig = relConfig
            } else {
                signingConfig = signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += setOf(
                "lib/arm64-v8a/libc++_shared.so",
                "lib/x86_64/libc++_shared.so",
                "**/libonnxruntime.so",
                "**/libonnxruntime4j_jni.so",
                "**/libai_sherpa.so",
                "**/libtermux.so"
            )
        }
        resources {
            excludes += setOf(
                "META-INF/version-control-info.textproto",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/license.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/notice.txt",
                "META-INF/ASL2.0",
                "META-INF/*.kotlin_module",
                "META-INF/ECLIPSE_.SF",
                "META-INF/ECLIPSE_.RSA",
                "META-INF/ECLIPSE_.DSA",
                "plugin.properties",
                "about.html",
                "assets/qnnlibs/qnnlibs.tar.xz"
            )
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {

    // Local AI Libraries (first priority for JNI pickFirsts)
    implementation("com.github.jaswanthsanjay88.bit-dependencies:ai_sherpa_v3:1.1.0@aar")
    implementation("com.github.jaswanthsanjay88.bit-dependencies:ai_sd:1.1.0@aar")
    implementation(libs.onnxruntime.android)

    // Image & Vector Loading
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.svg)
    implementation(libs.coil.gif)

    // Media Playback (Audio / Video Viewer)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)

    // In-process Git Engine (Eclipse JGit)
    implementation(libs.jgit)

    // Dependency Injection
    implementation(libs.hilt.android)
    ksp(libs.hilt.android.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    // Background Tasks & Networking
    implementation(libs.androidx.work.runtime.ktx)
    implementation("androidx.browser:browser:1.8.0")
    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging.interceptor)
    implementation(libs.jsoup)

    // Document Parsing & On-Device OCR
    implementation(libs.pdfbox.android) {
        exclude(group = "org.bouncycastle")
    }
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation(libs.slf4j.android)

    // Markdown AST Parser & Renderer
    implementation("com.mikepenz:multiplatform-markdown-renderer-m3:0.41.0")
    implementation("org.jetbrains:markdown-jvm:0.7.7")

    // Markwon Editor (Live syntax-highlighted EditText)
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:editor:4.6.2")
    implementation("io.noties.markwon:ext-strikethrough:4.6.2")
    implementation("io.noties.markwon:ext-tasklist:4.6.2")

    // Sora Code Editor (Gutter line numbers, syntax highlighting, undo/redo)
    implementation("io.github.Rosemoe.sora-editor:editor:0.23.6")

    // Rive vector mascot runtime
    implementation(libs.rive.android)

    // Reorderable LazyList for Drag-to-Reorder
    implementation("sh.calvin.reorderable:reorderable:2.4.3")

    // Database & Storage
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // Serialization & API
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)

    // Local Projects & AI Libraries
    // Resolved from JitPack for F-Droid compliance
    implementation(project(":llama-kt"))
    implementation("com.google.code.gson:gson:2.10.1")
    implementation(project(":memory-vault"))
    implementation(project(":neuron-packet"))
    implementation(project(":system_encryptor"))
    implementation(project(":file_ops"))
    implementation(project(":ums"))
    implementation(project(":workspace"))
    implementation("com.termux.termux-app:terminal-view:0.118.0")
    implementation("com.termux.termux-app:terminal-emulator:0.118.0")
    //implementation(project(":character-engine"))

    // AndroidX Core & Lifecycle
    implementation(libs.androidx.core.ktx)
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // Jetpack Compose
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.runtime)
    implementation(libs.androidx.compose.ui.text)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.androidx.metrics.performance)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.liquid)
    implementation(libs.backdrop)
    implementation(libs.haze)

    // Material Design
    implementation(libs.androidx.material)
    implementation(libs.androidx.material3)
    implementation("androidx.compose.material:material-icons-extended")
    implementation("sh.calvin.reorderable:reorderable:2.4.3")
    implementation("com.google.zxing:core:3.5.3")

    // Debug
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // Testing
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:5.3.2")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")

    // CameraX for Vision AI
    implementation("androidx.camera:camera-core:1.4.1")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")

    // BitNet isolated engine module
    implementation(project(":bitnet-kt"))

    // Cactus Whistle on-device STT engine module
    implementation(project(":cactus-whistle"))
}

fun getProperty(value: String, defaultValue: String = "dev_alias"): String {
    val gradleProp = project.findProperty(value)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    val localProp = if (localPropertiesFile.exists()) {
        val localProps = Properties().apply {
            FileInputStream(localPropertiesFile).use { load(it) }
        }
        localProps.getProperty(value)?.trim()?.takeIf { it.isNotEmpty() }
    } else {
        null
    }
    val envProp = System.getenv(value)?.trim()?.takeIf { it.isNotEmpty() }
    val raw = gradleProp ?: localProp ?: envProp ?: defaultValue
    val clean = raw.trim().removeSurrounding("\"").removeSurrounding("'")
    return "\"$clean\""
}
