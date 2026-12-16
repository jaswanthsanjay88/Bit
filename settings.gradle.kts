pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
        maven(url = "https://jitpack.io")
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven(url = "https://jitpack.io")
    }
}

rootProject.name = "Bit"
include(":app")
include(":memory-vault")
include(":neuron-packet")
include(":system_encryptor")
include(":file_ops")
include(":ums")
include(":llama-kt")
include(":workspace")
include(":bitnet-kt")
include(":cactus-whistle")


