import org.jetbrains.intellij.platform.gradle.extensions.intellijPlatform

rootProject.name = "Tea-time-travel-plugin"

pluginManagement {
    repositories {
        gradlePluginPortal()
    }
}

plugins {
    id("org.jetbrains.intellij.platform.settings") version "2.1.0"
}

include(":plugin")

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS

    repositories {
        mavenCentral()
        google()
        maven("https://packages.jetbrains.team/maven/p/kpm/public/")

        intellijPlatform {
            // use the recommended repository list
            defaultRepositories()
        }
    }
}
