// Changed for Rethink Multi in 2026, see NOTICE.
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
    }
}

rootProject.name = "rethink"
include(":app")
include(":benchmark")

dependencyResolutionManagement {
    versionCatalogs {
        create("libs") {
            from(files("gradle/lib.toml"))
        }
    }

    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)

    repositories {
        google()
        mavenCentral()
    }
}
