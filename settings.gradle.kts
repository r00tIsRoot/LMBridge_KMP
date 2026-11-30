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
        // sherpa-onnx는 Maven Central에 없고 GitHub 릴리스로만 배포된다. 릴리스 파일을 그대로
        // Maven 레이아웃으로 둔 저장소(scripts/vendor-sherpa.sh가 만든다).
        maven { url = uri("third-party-repo") }
    }
}

rootProject.name = "LMBridge-KMP"
// 프로젝트 이름이 Maven 아티팩트 이름이 된다(lmbridge-kmp, lmbridge-kmp-android, lmbridge-kmp-desktop).
include(":lmbridge-kmp")
project(":lmbridge-kmp").projectDir = file("lmbridge")
// 공통 기반(플랫폼 컨텍스트·다운로드·오류). 아티팩트 kmp-core
include(":lmbridge-kmp-core")
project(":lmbridge-kmp-core").projectDir = file("core")
// 음성(VAD·음성 인식·화자 임베딩, sherpa-onnx). 아티팩트 kmp-speech
include(":lmbridge-kmp-speech")
project(":lmbridge-kmp-speech").projectDir = file("speech")
