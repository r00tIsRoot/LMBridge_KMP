package com.isroot.lmbridge.speech

import com.isroot.lmbridge.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 음성 인식 설정.
 *
 * @property language ISO 639-1 코드(예: "ko"). 지정을 권장한다 — Qwen3-ASR은 지정하지 않으면 짧은 구간을
 *   중국어·일본어로 오판했다(실측: 한국어 회의 38구간 중 다수 → 지정 후 1구간). Cohere Transcribe는 필수.
 * @property hotwords 이름·용어 힌트. Qwen3-ASR만 쓴다(다른 모델은 무시).
 */
data class RecognizerOptions(
    val language: String? = null,
    val numThreads: Int = 4,
    val hotwords: List<String> = emptyList(),
    val maxNewTokens: Int = 384,
)

/**
 * 오디오 구간 → 텍스트. 한 번에 한 구간(Whisper·Qwen3-ASR·Cohere는 약 30초 이하 권장)을 넣는다.
 * 긴 녹음은 [VoiceActivityDetector]로 발화 단위로 나눠 넣는다.
 *
 * 네이티브 엔진은 스레드 안전하지 않아 호출을 직렬화한다. 다 쓰면 [release]한다.
 */
class SpeechRecognizer private constructor(
    val model: SpeechModel,
    val options: RecognizerOptions,
    private val native: NativeRecognizer,
) {
    private val mutex = Mutex()
    private var released = false

    suspend fun transcribe(
        samples: FloatArray,
        sampleRate: Int = 16_000,
        hotwords: List<String> = options.hotwords,
    ): String = mutex.withLock {
        check(!released) { "SpeechRecognizer가 이미 해제되었습니다" }
        withContext(Dispatchers.Default) {
            cleanText(native.decode(samples, sampleRate, streamOptions(model.kind, options.language, hotwords)))
        }
    }

    fun release() {
        if (released) return
        released = true
        native.release()
    }

    companion object {
        private const val TAG = "SpeechRecognizer"

        /** 엔진을 만든다(모델 로딩이 수 초 걸리므로 기본 디스패처에서 실행). */
        suspend fun create(local: LocalSpeechModel, options: RecognizerOptions = RecognizerOptions()): SpeechRecognizer {
            val model = local.model
            require(model.kind.isRecognizer) { "${model.id}는 음성 인식 모델이 아닙니다(${model.kind})" }
            if (model.kind == SpeechModelKind.COHERE_TRANSCRIBE) {
                requireNotNull(options.language) { "Cohere Transcribe는 language가 필요합니다(자동 감지 없음)" }
            }
            options.language?.let { lang ->
                if (model.languages.isNotEmpty() && lang !in model.languages) {
                    Logger.w(TAG, "${model.id}의 확인된 지원 언어에 '$lang'이 없습니다")
                }
            }
            val spec = recognizerSpec(local, options)
            val native = withContext(Dispatchers.Default) { createNativeRecognizer(spec) }
            return SpeechRecognizer(model, options, native)
        }

        internal fun recognizerSpec(local: LocalSpeechModel, options: RecognizerOptions) = RecognizerSpec(
            kind = local.model.kind,
            paths = local.model.files.associate { it.role to local.path(it.role) },
            tokenizerDir = if (local.model.kind == SpeechModelKind.QWEN3_ASR) local.tokenizerDir() else null,
            numThreads = options.numThreads,
            configLanguage = options.language.orEmpty(),
            maxNewTokens = options.maxNewTokens,
        )

        /** 모델 종류별 구간 옵션(공통 정책을 한 곳에 둔다). */
        internal fun streamOptions(kind: SpeechModelKind, language: String?, hotwords: List<String>): Map<String, String> =
            buildMap {
                when (kind) {
                    SpeechModelKind.QWEN3_ASR -> {
                        qwenLanguageName(language)?.let { put("language", it) }
                        if (hotwords.isNotEmpty()) put("hotwords", hotwords.joinToString(","))
                    }
                    // 기본 상한(초당 6토큰)은 한국어·일본어·중국어에서 문장을 자른다(실측: 한국어 구간 다수가 잘림).
                    SpeechModelKind.WHISPER -> if (language in CJK) put("max_tokens_per_second", "25")
                    else -> Unit
                }
            }

        private val CJK = setOf("ko", "ja", "zh", "yue")

        /** SentencePiece 단어 경계 기호(▁)가 결과에 남는 모델(Moonshine)이 있어 공백으로 바꾼다. */
        internal fun cleanText(raw: String): String =
            raw.replace('\u2581', ' ').replace(Regex(" {2,}"), " ").trim()

        /** Qwen3-ASR 프롬프트는 언어 이름(영문)을 쓴다. */
        internal fun qwenLanguageName(iso: String?): String? = when (iso) {
            null, "" -> null
            "ko" -> "Korean"; "en" -> "English"; "ja" -> "Japanese"; "zh" -> "Chinese"; "yue" -> "Cantonese"
            "ar" -> "Arabic"; "de" -> "German"; "fr" -> "French"; "es" -> "Spanish"; "pt" -> "Portuguese"
            "id" -> "Indonesian"; "it" -> "Italian"; "ru" -> "Russian"; "th" -> "Thai"; "vi" -> "Vietnamese"
            else -> null
        }
    }
}
