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

rootProject.name = "open-bt-manager"

include(
    ":app",
    ":core:bluetooth",
    ":core:data",
    ":feature:reconnect",
    ":feature:battery",
    ":feature:remap",
    ":feature:diagnostics",
    ":privileged",
)
