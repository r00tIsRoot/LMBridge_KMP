import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// LMBridge 공통 기반: 플랫폼 핸들(PlatformContext)·로그·모델 다운로드/저장소·오류 타입.
// LLM(`kmp`)과 음성(`kmp-speech`) 모듈이 함께 쓴다. 엔진(네이티브) 의존성이 없다.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidLibrary)
    `maven-publish`
}

group = "com.isroot.lmbridge-kmp"
version = rootProject.extra["lmbridgeVersion"] as String

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
        optIn.add("com.isroot.lmbridge.InternalLMBridgeApi")
    }
    androidTarget {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        publishLibraryVariants("release")
        mavenPublication { artifactId = "kmp-core-android" }
    }
    jvm("desktop") {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        mavenPublication { artifactId = "kmp-core-desktop" }
    }

    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("jvmShared") {
                withAndroidTarget()
                withJvm()
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.io.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

android {
    namespace = "com.isroot.lmbridge.core"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

publishing {
    repositories {
        maven {
            name = "local"
            url = uri(rootProject.layout.buildDirectory.dir("repo"))
        }
    }
    publications.withType<MavenPublication>().configureEach {
        if (name == "kotlinMultiplatform") artifactId = "kmp-core"
        pom {
            name.set("LMBridge KMP Core")
            description.set("LMBridge 공통 기반(플랫폼 컨텍스트, 모델 다운로드·저장소, 오류 타입)")
            url.set("https://github.com/r00tIsRoot/LMBridge_KMP")
            licenses { license { name.set("Apache-2.0"); url.set("https://www.apache.org/licenses/LICENSE-2.0") } }
        }
    }
}
