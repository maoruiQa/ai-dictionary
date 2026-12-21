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

rootProject.name = "ai-dictionary"

include(":app")
include(":core:model")
include(":core:dict")
include(":core:srs")
include(":core:ai")
include(":core:online")
include(":core:sync")
include(":core:database")
include(":core:llama")
