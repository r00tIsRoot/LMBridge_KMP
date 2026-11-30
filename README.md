# LMBridge KMP

Google LiteRT-LM 기반 온디바이스 LLM SDK의 **Kotlin Multiplatform** 판입니다.
온디바이스 **음성(VAD·음성 인식·화자 임베딩, sherpa-onnx)** 모듈도 함께 제공합니다.

## 모듈

필요한 기능만 골라 쓰도록 아티팩트를 나눴습니다. 버전은 모두 같이 올라갑니다.

| 아티팩트 | 내용 | 네이티브(arm64 기준) |
|---|---|---|
| `kmp-core` | `PlatformContext`, 로그, 모델 다운로드(이어받기·SHA-256)·저장소, 오류 타입 | 없음 |
| `kmp` | LLM — LiteRT-LM (`kmp-core` 포함) | litertlm 약 23MB |
| `kmp-speech` | 음성 — VAD(Silero), 음성 인식(Qwen3-ASR·Cohere Transcribe·Whisper·Moonshine), 화자 임베딩(CAM++) (`kmp-core` 포함) | sherpa-onnx 약 23MB |

`kmp`와 `kmp-speech`는 같은 패키지(`com.isroot.lmbridge`)·같은 `PlatformContext`·같은 다운로드 관리자를 씁니다.
한 앱에서 함께 써도 됩니다(회의록 앱에서 litertlm과 sherpa-onnx가 한 프로세스에서 동작하는 것 확인).
Android 전용 [LMBridge](https://github.com/r00tIsRoot/LMBridge) 0.3.2의 공개 API를 공통 코드로 옮겨,
같은 코드로 Android와 데스크톱(JVM, Compose Multiplatform Desktop 등)에서 모델을 돌립니다.

## 지원 플랫폼

| 타깃 | 런타임 | 상태 |
|---|---|---|
| Android (minSdk 26) | `litertlm-android` | ✅ 기기 검증(SM-A426N: SmolLM2-135M GPU/CPU, Gemma-4-E2B GPU) |
| Desktop JVM — macOS Apple Silicon | `litertlm-jvm` | ✅ 검증(SmolLM2-135M CPU/GPU) |
| Desktop JVM — Windows x64, Linux x64/arm64 | `litertlm-jvm` | 🔶 네이티브 포함, 미검증 |
| Desktop JVM — macOS Intel | — | ❌ litertlm-jvm에 네이티브 없음 |
| iOS | `CLiteRTLM.xcframework`(C API) | ⏳ 예정 — Kotlin/Native cinterop |
| Web | `@litert-lm/core`(npm) | ⏳ 예정 — Kotlin/JS 바인딩 |

`litertlm-android`와 `litertlm-jvm`은 같은 버전으로 함께 배포되고 공개 클래스가 같아(0.18.0에서 96개 클래스 일치 확인),
어댑터 코드 한 벌을 Android와 데스크톱이 공유합니다.

## 설치

```kotlin
dependencies {
    implementation("com.isroot.lmbridge-kmp:kmp:0.2.0")
}
```

KMP 프로젝트라면 `commonMain`에 선언하면 됩니다. Gradle 메타데이터가 타깃에 맞는
`kmp-android` / `kmp-desktop`을 고릅니다. Kotlin 2.4 이상이 필요합니다(litertlm 요구 사항).

## 사용법

공통 코드는 `PlatformContext`만 받으면 플랫폼과 무관하게 같습니다.

```kotlin
suspend fun ask(context: PlatformContext, modelPath: String): String {
    val client = LMBridgeClient.Builder(context)
        .setModelPath(modelPath)
        .setBackend(LMBridge.Backend.GPU)
        .build()
    client.initialize()
    return try {
        client.generateText("Name three colors.")
    } finally {
        client.release()
    }
}
```

- **Android**: `PlatformContext`는 `android.content.Context`의 별칭입니다. `LMBridgeClient.Builder(context)` 그대로 씁니다.
- **데스크톱**: `DesktopContext.forApp("MyApp")`이 OS 관례 경로(macOS `~/Library/Application Support/MyApp`,
  Windows `%LOCALAPPDATA%\MyApp`, Linux `~/.local/share/MyApp`)에 모델(`models/`)과 엔진 캐시(`cache/`)를 둡니다.
  경로를 직접 정하려면 `DesktopContext(File(...))`를 씁니다.

대화(`newChat`), 단발 생성(`generate`/`generateText`), 도구 호출, 추론(thinking), 멀티모달 입력,
모델 카탈로그·다운로드(`client.models`), 초기화 실패 분류(`InvalidModel` / `BackendUnavailable`)는 LMBridge와 같습니다.

### 이미지 입력

플랫폼 이미지 타입은 확장 함수로 넣습니다. 인코딩 정책(`ImageEncoding`)은 공통입니다.

```kotlin
import com.isroot.lmbridge.models.image

MultimodalInput.Builder()
    .image(bitmap, ImageEncoding.COMPACT_JPEG)      // Android: Bitmap
    .image(bufferedImage, ImageEncoding.COMPACT_JPEG) // 데스크톱: BufferedImage
    .text("이 사진을 설명해줘")
    .build()
```

이미 인코딩된 바이트(`imageBytes`)와 파일 경로(`imageFile`)는 공통 코드에서 바로 쓸 수 있습니다.

## 음성 (`kmp-speech`)

```kotlin
dependencies {
    implementation("com.isroot.lmbridge-kmp:kmp-speech:0.2.0")
}
```

```kotlin
val models = SpeechModelManager(context)
models.download(SpeechModels.WHISPER_TURBO).collect { /* 진행률 */ }   // 파일별 이어받기·SHA-256
models.download(SpeechModels.SILERO_VAD).collect { }

val vad = VoiceActivityDetector.create(models.local(SpeechModels.SILERO_VAD)!!)
val asr = SpeechRecognizer.create(models.local(SpeechModels.WHISPER_TURBO)!!, RecognizerOptions(language = "ko"))

for (segment in vad.accept(pcm16kFloat)) {          // 말이 멈춘 지점에서 자른 발화
    println(asr.transcribe(segment.samples))
}
asr.release(); vad.release()
```

- 화자 구분: `SpeakerEmbedder`로 발화마다 목소리 벡터를 구하고 `OnlineSpeakerClusterer`(실시간)·
  `Agglomerative`(회의 후 재정리, 짧은 군집 합치기·최대 인원 지정)로 묶습니다.
- `language`는 지정을 권장합니다. Qwen3-ASR은 지정하지 않으면 짧은 구간을 다른 언어로 오판했고,
  Cohere Transcribe는 필수입니다. `hotwords`(이름·용어 힌트)는 Qwen3-ASR만 씁니다.
- 이미 받아 둔 폴더(sherpa 릴리스 압축 해제본, adb push한 폴더)는 `LocalSpeechModel.fromDirectory`로 엽니다.
- 어떤 모델을 쓸지는 앱이 정합니다. 실측(16kHz 한국어, 처리 시간 ÷ 오디오 길이):

| 모델 | 크기 | 맥 M CPU 6스레드 | SM-A426N(4GB) CPU |
|---|---|---|---|
| Moonshine tiny 한국어 | 72MB | x0.03 | x0.26 |
| Whisper large-v3-turbo int8 | 1.0GB | x0.37 | x1.95 |
| Qwen3-ASR 0.6B int8 | 0.98GB | x0.28 | x3.19 |
| Cohere Transcribe int8 | 2.9GB | x0.24 | (4GB 기기에서는 시험 안 함) |

  깨끗한 합성 음성에서는 Cohere·Whisper가 정확했고, Moonshine은 긴 구간 뒷부분을 놓쳤습니다.
  실제 회의 녹음에서의 정확도 순위는 아직 정하지 못했습니다(정답 녹취 필요).
- 4GB 기기에서는 큰 모델을 하나씩만 올리세요. 여러 모델을 한 프로세스에서 차례로 만들다가 LMK에 종료된 적이 있습니다.

### sherpa-onnx 바이너리

sherpa-onnx는 Maven Central에 없어 GitHub 릴리스 파일을 그대로 로컬 Maven 저장소에 둡니다.
빌드 전에 한 번 실행합니다(`third-party-repo/`, git에 넣지 않음).

```bash
./scripts/vendor-sherpa.sh        # v2.0.1: Android AAR, JVM JAR, 데스크톱 OS별 네이티브 JAR
```

`kmp-speech`를 배포할 때는 이 좌표(`com.isroot.lmbridge-kmp.thirdparty:*`)도 packages 저장소에 함께 올려야 합니다.

## 0.2.0 변경 사항

- **모듈 분리**: `kmp-core`(공통 기반) · `kmp`(LLM) · `kmp-speech`(음성). 패키지 이름은 그대로라 `kmp` 사용자는
  버전만 올리면 됩니다(`kmp-core`는 자동으로 따라옵니다). **0.1.x와 같은 버전 번호로 섞어 쓰지 마세요** —
  예전 통짜 `kmp-android`와 새 `kmp-core`가 같은 클래스를 가져 중복 클래스 오류가 납니다.
- **음성 모듈 추가**(`kmp-speech`): 위 "음성" 절 참고.
- **`Builder.setActivationPrecision(LMBridge.ActivationPrecision)`** 추가(기본은 엔진 기본값).
  litertlm 0.18 GPU 기본 정밀도(FP16)에서 입력이 약 4,000자를 넘으면 Gemma 4(E2B·E4B) 출력이 깨졌고
  (날짜 "2026-11-19" → "2226-1-1-1" 등), `FLOAT32`로 지정하면 정확했습니다(맥 GPU·SM-S948N 실측).
  FP32는 메모리를 더 씁니다(SM-S948N E4B, KV 16,384에서 최대 PSS 약 7GB → 10.8GB, KV 8,192에서 약 7GB).
- **수정**: Android GPU 샘플러 네이티브(`libLiteRtTopKOpenClSampler.so`·`libLiteRtTopKWebGpuSampler.so`)가
  0.1.x에 빠져 있던 것을 포함했습니다(Android판 LMBridge의 `jniLibs`에서 옮겨 오며 누락).
- **수정**: `ModelStore`가 하위 경로가 있는 파일(`tokenizer/vocab.json`)의 상위 디렉터리를 만듭니다.

## LMBridge(Android) 0.3.2와 다른 점

| 항목 | LMBridge 0.3.2 | LMBridge KMP |
|---|---|---|
| 좌표 | `com.isroot:lmbridge` | `com.isroot.lmbridge-kmp:kmp` |
| `Builder(context)` | `Context` | `PlatformContext`(Android에서는 `Context`와 같음) |
| 비트맵 입력 | `Builder.image(bitmap)` 멤버 | 확장 함수 — `import com.isroot.lmbridge.models.image` 필요. 추가 시점에 인코딩된다 |
| `MultimodalInput.textAndImages` | 멤버 | 확장 함수(Android) |
| `MultimodalContent.Image` | 있음 | 제거(인코딩된 `ImageBytes`로 들어감) |
| 문서 문자셋 | `Charset` | 문자셋 이름 `String`(JVM은 `Charset` 오버로드 확장 제공) |
| `ModelStore` 경로 | `File` 반환 | `String` 반환 |
| 도구 인자(`Tool.executor`) | 배열·객체가 `org.json` 타입 | `List`·`Map` |
| 하위호환 shim | `GenerationResult`, `generateWith*`, `stopGeneration`, `close`, `getDownloadManager`, `Builder.audio` | 제거 |
| 연산 정밀도 | 없음 | `Builder.setActivationPrecision` |

## 구조

```
core/src        (kmp-core)   PlatformContext·환경·IO 디스패처, 로그, 모델 다운로드(이어받기·SHA-256)·저장소, LMBridgeError
lmbridge/src    (kmp)        LLM 공개 API·도메인 타입·카탈로그·초기화 실패 분류, LiteRtEngineAdapter(litertlm)
speech/src      (kmp-speech) VAD·음성 인식·화자 임베딩 API, 모델 카탈로그, SherpaAndroid/SherpaDesktop(sherpa-onnx)
```

- 각 모듈은 `commonMain` → (`jvmSharedMain`) → `androidMain` / `desktopMain` 구조입니다.
- 모듈끼리만 쓰는 core API는 `@InternalLMBridgeApi`(opt-in)로 표시합니다. 앱 코드에서 쓰지 마세요.
- litertlm 타입은 `lmbridge/.../inference/LiteRtEngineAdapter.kt`에서만, sherpa 타입은 `speech/.../Sherpa*.kt`에서만
  import합니다(어댑터 경계).
- `jvmSharedMain`은 `litertlm-jvm`에 컴파일 시점에만 의존하고, 런타임은 각 플랫폼이 제공합니다
  (Android `litertlm-android`, 데스크톱 `litertlm-jvm`).

## 개발

```bash
./scripts/vendor-sherpa.sh                    # 처음 한 번(sherpa-onnx 바이너리 → third-party-repo/)
./gradlew desktopTest testDebugUnitTest       # 세 모듈 공통 + 데스크톱 + Android JVM 단위 테스트
LMBRIDGE_TEST_MODEL=/path/SmolLM2_135M_Instruct.litertlm ./gradlew :lmbridge-kmp:desktopTest  # LLM 실제 모델
LMBRIDGE_SPEECH_MODELS_DIR=<sherpa 모델 폴더들의 상위> LMBRIDGE_SPEECH_TEST_WAV=<16k mono wav> \
  LMBRIDGE_SPEECH_NETWORK=1 ./gradlew :lmbridge-kmp-speech:desktopTest                       # 음성 실제 모델
./gradlew publishAllPublicationsToLocalRepository   # build/repo 에 아홉 아티팩트
```

Android 계측 테스트는 기기의 모델 파일을 지우지 않도록 `connectedAndroidTest` 대신 직접 설치해 실행합니다.

```bash
./gradlew :lmbridge-kmp:assembleDebugAndroidTest
adb install -r -t lmbridge/build/outputs/apk/androidTest/debug/lmbridge-kmp-debug-androidTest.apk
adb shell am instrument -w -e backend GPU -e modelPath /data/local/tmp/lmbridge/smol135.litertlm \
  com.isroot.lmbridge.test/androidx.test.runner.AndroidJUnitRunner
```

## 배포

기존 LMBridge와 같은 방식입니다. `vX.Y.Z` 태그를 push하면 로컬 pre-push hook이 `scripts/publish-local.sh`를 실행해
`r00tIsRoot/packages`(gh-pages, https://r00tisroot.github.io/packages/)의 `com/isroot/lmbridge-kmp/` 한 폴더 아래로
**세 모듈의 아홉 아티팩트(`kmp`·`kmp-core`·`kmp-speech`와 각각의 `-android`·`-desktop`)를 같은 버전으로 함께**,
그리고 sherpa-onnx 미러(`thirdparty/`)를 올립니다. 배포 전에 `./scripts/vendor-sherpa.sh`가 한 번 실행되어 있어야 합니다.

> 0.1.0·0.1.1은 처음에 이전 좌표(`com.isroot:lmbridge-kmp`)로 배포되었으나, 같은 소스를 새 좌표로 다시 빌드해 이 경로로 옮겼습니다.
> 0.1.0은 Android GPU 버그(OpenCL 선언 누락)가 있으니 0.1.1 이상을 쓰세요.
배포가 실패하면 태그 push도 중단됩니다.

```bash
git config core.hooksPath .githooks          # 저장소마다 한 번
# 루트 build.gradle.kts 의 lmbridgeVersion 을 올리고 커밋한 뒤
git tag v0.2.0 && git push origin v0.2.0     # 빌드 → 배포 → 태그 push
DRY_RUN=1 ./scripts/publish-local.sh         # push 직전까지만 검증
```

- 태그 버전과 `lmbridgeVersion`이 다르면 배포를 중단합니다.
- packages 클론은 `~/.cache/lmbridge-packages`를 LMBridge와 함께 씁니다(`PACKAGES_DIR`로 변경 가능).
- `.github/workflows/publish.yml`은 같은 일을 하는 수동 실행(workflow_dispatch) 전용입니다.

소비 측 저장소 설정:

```kotlin
repositories { maven { url = uri("https://r00tisroot.github.io/packages/") } }
```

## 다음 단계

1. **iOS**: LiteRT-LM 릴리스의 `CLiteRTLM.xcframework`(C API)를 cinterop으로 묶고 `iosMain` 어댑터 작성.
   HTTP 다운로드는 `NSURLSession` 또는 Ktor로 `downloadToPart`를 구현.
2. **Web**: npm `@litert-lm/core`를 Kotlin/JS 외부 선언으로 감싸 `jsMain` 어댑터 작성(파일 경로 대신 URL·바이트 입력).
3. 임베딩(`EmbeddingEngine`) 래퍼 — 두 litertlm 모두 같은 API로 제공.
