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
        // sherpa-onnx（离线 TTS）的 Android AAR 只发布在 GitHub Releases，不在 Maven Central。
        // GitHub 下载慢时可以先手动放到 third_party/sherpa-onnx/v<版本>/<文件名>（已在 .gitignore 里），优先用本地文件。
        exclusiveContent {
            forRepositories(
                ivy {
                    name = "sherpa-onnx local copy"
                    url = uri(settingsDir.resolve("third_party/sherpa-onnx"))
                    patternLayout { artifact("v[revision]/[module]-[revision].[ext]") }
                    metadataSources { artifact() }
                },
                ivy {
                    name = "sherpa-onnx GitHub releases"
                    url = uri("https://github.com/k2-fsa/sherpa-onnx/releases/download")
                    patternLayout { artifact("v[revision]/[module]-[revision].[ext]") }
                    metadataSources { artifact() }
                },
            )
            filter { includeGroup("com.k2fsa.sherpa") }
        }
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
include(":core:speech")
