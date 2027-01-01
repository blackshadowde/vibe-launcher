pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Foldo"

include(":app")

// Sending to devices nearby, shared with Closeby. See scripts/take-share.sh.
for (one in listOf("core-protocol", "discovery-android", "service-android")) {
    include(":$one")
    project(":$one").projectDir = file("share/$one")
}

// Only for the trial on a virtual phone.
include(":sender")
project(":sender").projectDir = file("scripts/sender")
