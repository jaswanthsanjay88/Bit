plugins {
    id("com.android.library")
}

val hasLocalBitnetSdk = rootProject.file("scratch/BitNet/build-android-arm64/3rdparty/llama.cpp/src/libllama.a").exists()
val forceBitnetCmake = project.findProperty("buildBitnetNative")?.toString()?.toBoolean() == true
val prebuiltBitnetSo = file("src/main/jniLibs/arm64-v8a/libbitnet_engine.so")
val enableBitnetCmake = forceBitnetCmake || (hasLocalBitnetSdk && !prebuiltBitnetSo.exists())

android {
    namespace = "com.bit.bitnet"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        minSdk = 29

        consumerProguardFiles("consumer-rules.pro")
        if (enableBitnetCmake) {
            externalNativeBuild {
                cmake {
                    cppFlags("-std=c++17")
                    arguments(
                        "-DANDROID_STL=c++_shared",
                        "-Wno-deprecated",
                        "-Wno-dev"
                    )
                    abiFilters.addAll(listOf("arm64-v8a"))
                }
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    if (enableBitnetCmake) {
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = "3.22.1"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("javax.inject:javax.inject:1")
}
