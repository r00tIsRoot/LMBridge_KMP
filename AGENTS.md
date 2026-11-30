# AGENTS.md - LMBridge KMP

Kotlin Multiplatform on-device LLM SDK on Google LiteRT-LM. 상세는 `README.md`.

## Structure
- 모듈 셋(그룹 `com.isroot.lmbridge-kmp`, 버전은 루트 `build.gradle.kts`의 `lmbridgeVersion` 하나):
  - `:lmbridge-kmp-core` (`core/`, 아티팩트 `kmp-core*`): PlatformContext·환경·IO 디스패처(`Platform.kt`), 로그(`LMBridge.kt`), 다운로드·저장소, `LMBridgeError`. 엔진 의존성 없음.
  - `:lmbridge-kmp` (`lmbridge/`, 아티팩트 `kmp*`): LLM(litertlm). core에 `api` 의존.
  - `:lmbridge-kmp-speech` (`speech/`, 아티팩트 `kmp-speech*`): VAD·음성 인식·화자 임베딩(sherpa-onnx). core에 `api` 의존.
- 모듈끼리만 쓰는 core API는 `@InternalLMBridgeApi`(opt-in, ERROR)로 표시한다. 각 모듈은 compilerOptions에서 opt-in한다.
- **두 모듈에 같은 패키지·같은 파일 이름을 두지 않는다** — JVM 클래스(`XxxKt`)가 겹쳐 런타임에 `NoSuchMethodError`가 난다(실제로 겪음: `DesktopPlatform.kt`).
- 소스 세트: `commonMain` → `jvmSharedMain`(Android+Desktop 공유, core·LLM) → `androidMain` / `desktopMain`.
- **litertlm 타입은 `lmbridge/.../inference/LiteRtEngineAdapter.kt` 한 파일에만**, **sherpa 타입은 `speech/.../SherpaAndroid.kt`·`SherpaDesktop.kt`에만** import한다.
  sherpa는 Android(Kotlin API, 데이터 클래스)와 데스크톱(Java API, 빌더)의 모양이 달라 어댑터가 둘이다.
- sherpa-onnx 바이너리는 `scripts/vendor-sherpa.sh`가 `third-party-repo/`(git 제외)에 만든다. 빌드 전에 필요.
- 파일 접근은 공통 코드에서 kotlinx-io를 쓴다(향후 iOS 공유). `java.io`는 jvmShared/플랫폼 소스에서만.

## Tech
- Kotlin 2.4.21 (litertlm 0.18 → kotlin-stdlib 2.4), AGP 8.8.2, Gradle 8.14.4, JVM 17.
- litertlm 0.18.0: Android `litertlm-android`, Desktop `litertlm-jvm`(같은 버전·같은 API). 버전은 `gradle/libs.versions.toml`에서 함께 올린다.

## Verify
- `./gradlew desktopTest testDebugUnitTest` (세 모듈 전체)
- 음성 실제 모델 데스크톱 테스트: `LMBRIDGE_SPEECH_MODELS_DIR=<sherpa 모델 폴더들의 상위> LMBRIDGE_SPEECH_TEST_WAV=<16k mono wav> LMBRIDGE_SPEECH_NETWORK=1 ./gradlew :lmbridge-kmp-speech:desktopTest`
- 음성 Android: `assembleDebugAndroidTest` → `adb install -r -t` → `am instrument -w -e modelsDir /data/local/tmp/lmbridge-speech -e wav <wav> [-e models <id,…>] com.isroot.lmbridge.speech.test/androidx.test.runner.AndroidJUnitRunner`
- 실제 모델 데스크톱 테스트: `LMBRIDGE_TEST_MODEL=<.litertlm> ./gradlew :lmbridge-kmp:desktopTest`
- Android 계측 테스트: `connectedAndroidTest` 금지(기기 모델 삭제 위험). `assembleDebugAndroidTest` → `adb install -r -t` → `am instrument`.
- 어댑터 경계: `grep -rl com.google.ai.edge.litertlm */src/*Main` → `LiteRtEngineAdapter.kt`(+`InferenceEngine.kt` 주석)만, `grep -rl com.k2fsa speech/src/*Main` → `Sherpa*.kt`만.

## Release
- 배포는 사용자가 한다. `vX.Y.Z` 태그 push → `.githooks/pre-push` → `scripts/publish-local.sh`가
  packages(gh-pages)의 `com/isroot/lmbridge-kmp/{kmp,kmp-core,kmp-speech}{,-android,-desktop}/<버전>`과 `thirdparty/`(sherpa 미러)를 함께 올린다. `com/isroot/lmbridge`(Android판)는 건드리지 않는다.
- 버전은 루트 `build.gradle.kts`의 `lmbridgeVersion`(세 모듈 공통). 버전 변경은 별도 커밋(`[chore] 버전명 변경 vX.Y.Z`).
