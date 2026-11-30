package com.isroot.lmbridge.speech

// 플랫폼 엔진 경계. sherpa-onnx 타입은 androidMain/desktopMain의 Sherpa*.kt에만 등장한다.

/** 음성 인식 엔진 생성에 필요한 값(공통 코드에서 계산해 플랫폼에 넘긴다). */
internal data class RecognizerSpec(
    val kind: SpeechModelKind,
    val paths: Map<FileRole, String>,
    val tokenizerDir: String?,
    val numThreads: Int,
    /** 모델 설정에 넣는 언어(Whisper·Cohere). Qwen3-ASR은 구간 옵션으로 넣는다. */
    val configLanguage: String,
    val maxNewTokens: Int,
)

internal interface NativeRecognizer {
    /** [streamOptions]는 sherpa 구간 옵션(`language`, `hotwords`, `max_tokens_per_second` 등). */
    fun decode(samples: FloatArray, sampleRate: Int, streamOptions: Map<String, String>): String
    fun release()
}

internal interface NativeVad {
    /** 정확히 [VoiceActivityDetector.WINDOW] 샘플을 넣는다. */
    fun acceptWindow(window: FloatArray)
    fun flush()
    /** 확정된 발화 구간을 꺼낸다(꺼낸 것은 엔진에서 지운다). */
    fun drain(): List<SpeechSegment>
    fun release()
}

internal interface NativeEmbedder {
    fun embed(samples: FloatArray, sampleRate: Int): FloatArray?
    fun release()
}

internal expect fun createNativeRecognizer(spec: RecognizerSpec): NativeRecognizer

internal expect fun createNativeVad(modelPath: String, options: VadOptions, sampleRate: Int): NativeVad

internal expect fun createNativeEmbedder(modelPath: String, numThreads: Int): NativeEmbedder
