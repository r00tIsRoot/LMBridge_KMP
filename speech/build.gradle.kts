import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// LMBridge 음성 모듈: VAD(Silero)·음성 인식(Qwen3-ASR, Cohere Transcribe, Whisper, Moonshine)·화자 임베딩(CAM++).
// 엔진은 sherpa-onnx 하나로 통일해 플랫폼마다 같은 모델 파일·같은 결과를 쓴다.
// sherpa 타입은 androidMain/desktopMain의 Sherpa*.kt에만 import한다(어댑터 경계).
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
        @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
        instrumentedTestVariant.sourceSetTree.set(org.jetbrains.kotlin.gradle.plugin.KotlinSourceSetTree.test)
        publishLibraryVariants("release")
        mavenPublication { artifactId = "kmp-speech-android" }
    }
    jvm("desktop") {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        mavenPublication { artifactId = "kmp-speech-desktop" }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":lmbridge-kmp-core"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        androidMain.dependencies {
            implementation(libs.sherpa.android)
        }
        val androidInstrumentedTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.androidx.test.runner)
                implementation(libs.androidx.test.ext.junit)
            }
        }
        val desktopMain by getting {
            dependencies {
                implementation(libs.sherpa.jvm)
                // 네이티브는 OS별 JAR 안에 있고 sherpa가 실행 시 현재 OS 것을 골라 불러온다.
                runtimeOnly(libs.sherpa.native.osx.aarch64)
                runtimeOnly(libs.sherpa.native.osx.x64)
                runtimeOnly(libs.sherpa.native.linux.x64)
                runtimeOnly(libs.sherpa.native.linux.aarch64)
                runtimeOnly(libs.sherpa.native.win.x64)
            }
        }
    }
}

// 실제 모델 통합 테스트(없으면 해당 테스트는 건너뛴다).
tasks.named<Test>("desktopTest") {
    listOf("LMBRIDGE_SPEECH_MODELS_DIR", "LMBRIDGE_SPEECH_TEST_WAV", "LMBRIDGE_SPEECH_NETWORK").forEach { k ->
        System.getenv(k)?.let { environment(k, it) }
    }
    testLogging { showStandardStreams = true }
}

android {
    namespace = "com.isroot.lmbridge.speech"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    testOptions { targetSdk = 36 }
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
        if (name == "kotlinMultiplatform") artifactId = "kmp-speech"
        pom {
            name.set("LMBridge KMP Speech")
            description.set("온디바이스 VAD·음성 인식·화자 임베딩(sherpa-onnx) — Android, Desktop JVM")
            url.set("https://github.com/r00tIsRoot/LMBridge_KMP")
            licenses { license { name.set("Apache-2.0"); url.set("https://www.apache.org/licenses/LICENSE-2.0") } }
        }
    }
}
