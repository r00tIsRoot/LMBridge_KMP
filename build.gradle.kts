plugins {
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.kotlinSerialization) apply false
}

// 모든 모듈(kmp, kmp-core, kmp-speech)을 같은 버전으로 함께 배포한다.
extra["lmbridgeVersion"] = "0.1.1"
