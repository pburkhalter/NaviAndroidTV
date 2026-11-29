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

rootProject.name = "NaviAndroidTV"
include(":app", ":core")
include(":plugins:jellyfin", ":plugins:homeassistant", ":plugins:samsungtv", ":plugins:cec", ":plugins:spotify", ":plugins:psn", ":plugins:nintendo", ":plugins:swisscomtv", ":plugins:seerr")
// Go + tsnet (docs/plugins.md → Tailscale): every build needs Go and the NDK (scripts/setup.sh).
include(":plugins:tailscale")
