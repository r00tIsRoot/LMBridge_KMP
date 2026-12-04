package com.isroot.lmbridge.speech

import com.isroot.lmbridge.download.ModelDownloadManager

/** sherpa-onnx가 불러올 수 있는 음성 모델 종류. */
enum class SpeechModelKind(val isRecognizer: Boolean) {
    QWEN3_ASR(true),
    COHERE_TRANSCRIBE(true),
    WHISPER(true),
    MOONSHINE(true),
    /** 비자기회귀(한 번에 문장 전체). Whisper보다 훨씬 빠르고 작아 저사양 기기에 맞다. */
    SENSE_VOICE(true),
    SILERO_VAD(false),
    SPEAKER_EMBEDDING(false),
}

/** 모델 묶음 안에서 파일이 맡는 역할. 엔진 설정의 어느 칸에 들어갈지를 정한다. */
enum class FileRole {
    CONV_FRONTEND,
    ENCODER,
    /** 외부 가중치 파일(encoder.onnx.data 등). 경로를 넘기지 않지만 [ENCODER] 옆에 있어야 한다. */
    ENCODER_DATA,
    DECODER,
    TOKENS,
    /** 토크나이저 디렉터리의 파일들. 엔진에는 이 파일들이 있는 디렉터리를 넘긴다. */
    TOKENIZER_VOCAB,
    TOKENIZER_MERGES,
    TOKENIZER_CONFIG,
    /** 단일 파일 모델(VAD·화자 임베딩). */
    MODEL,
}

/** 저장소 안의 파일 하나. [path]는 저장소 루트 기준 상대 경로. */
data class SpeechModelFile(
    val role: FileRole,
    val path: String,
    val sizeInBytes: Long,
    /** LFS 파일의 SHA-256. 작은 텍스트 파일처럼 없으면 크기로만 검증한다. */
    val sha256: String? = null,
)

/**
 * 여러 파일로 이루어진 음성 모델. HuggingFace 저장소 [repo]의 [commitHash] 리비전에 고정된다.
 *
 * @property languages 지원 언어(ISO 639-1). 비어 있으면 언어와 무관(VAD·화자 임베딩).
 */
data class SpeechModel(
    val id: String,
    val displayName: String,
    val kind: SpeechModelKind,
    val repo: String,
    val commitHash: String,
    val files: List<SpeechModelFile>,
    val languages: Set<String> = emptySet(),
    val license: String = "",
) {
    val sizeInBytes: Long get() = files.sumOf { it.sizeInBytes }

    fun file(role: FileRole): SpeechModelFile? = files.firstOrNull { it.role == role }

    /** 파일 하나를 core 다운로드 관리자가 받을 수 있는 형태로 바꾼다(같은 저장소 → 같은 디렉터리). */
    internal fun modelInfo(file: SpeechModelFile) = ModelDownloadManager.ModelInfo(
        modelId = repo,
        modelFile = file.path,
        commitHash = commitHash,
        sizeInBytes = file.sizeInBytes,
        sha256 = file.sha256,
        displayName = displayName,
    )
}

/**
 * 검증한 음성 모델 목록. 리비전·크기·SHA-256은 HuggingFace API(`?blobs=true`)에서 가져와 고정했다(2026-11-23).
 *
 * 한국어 실측(실제 회의 5분, 같은 구간, 맥 CPU 6스레드, 처리 시간 ÷ 오디오 길이):
 * Qwen3-ASR 0.6B x0.41, Cohere Transcribe x0.31, Whisper turbo x0.53, Moonshine 한국어 x0.04.
 * 정확도 순위는 정답 녹취가 없어 아직 정하지 못했다 — 어떤 모델을 쓸지는 앱이 고른다.
 */
object SpeechModels {
    val QWEN3_ASR_0_6B = SpeechModel(
        id = "qwen3-asr-0.6b-int8",
        displayName = "Qwen3-ASR 0.6B (int8)",
        kind = SpeechModelKind.QWEN3_ASR,
        repo = "csukuangfj2/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25",
        commitHash = "68818b2313fe77bd06f6a7c5068ff3ef59d02b8a",
        files = listOf(
            SpeechModelFile(FileRole.CONV_FRONTEND, "conv_frontend.onnx", 44148281, "d22dc4423e0940e49884e903d2ea2f7e5567c14fc1aed97e4e26d6b8f208ef9e"),
            SpeechModelFile(FileRole.ENCODER, "encoder.int8.onnx", 182491662, "60748d3e6744a57c9c91e1b17424a6c2990567e8adceb0783940c03ed98fa9d9"),
            SpeechModelFile(FileRole.DECODER, "decoder.int8.onnx", 755914231, "4f6885be5959ae26af3089d38ee7972c5fafbeeb1cf8d5e76eab6d8b61ca5771"),
            SpeechModelFile(FileRole.TOKENIZER_MERGES, "tokenizer/merges.txt", 1671853),
            SpeechModelFile(FileRole.TOKENIZER_CONFIG, "tokenizer/tokenizer_config.json", 12487, "4942d005604266809309cabc9f4e9cb89ce855d59b14681fdc0e1cc62ea26c4c"),
            SpeechModelFile(FileRole.TOKENIZER_VOCAB, "tokenizer/vocab.json", 2776833, "ca10d7e9fb3ed18575dd1e277a2579c16d108e32f27439684afa0e10b1440910"),
        ),
        // 30개 언어 중 모델 카드 표에서 확인한 것만 적는다.
        languages = setOf("zh", "en", "yue", "ar", "de", "fr", "es", "pt", "id", "it", "ko", "ru", "th", "vi", "ja"),
        license = "Apache-2.0",
    )

    val COHERE_TRANSCRIBE = SpeechModel(
        id = "cohere-transcribe-int8",
        displayName = "Cohere Transcribe (int8)",
        kind = SpeechModelKind.COHERE_TRANSCRIBE,
        repo = "csukuangfj2/sherpa-onnx-cohere-transcribe-14-lang-int8-2026-04-01",
        commitHash = "156a470cf08eefe706a0004f3c52d9ee567ca7a0",
        files = listOf(
            SpeechModelFile(FileRole.ENCODER, "encoder.int8.onnx", 3090822, "cf704f8cfa90e3f0a76f9ffc05998bdf00ba9ae983192c14a85a3a5eb008b367"),
            SpeechModelFile(FileRole.ENCODER_DATA, "encoder.int8.onnx.data", 2731503072, "bcf1b7148c8518ae52df1ad2d2fc2b4e89261ea23e6c874eef1d9f55bcbaa4a3"),
            SpeechModelFile(FileRole.DECODER, "decoder.int8.onnx", 153250705, "8372ca6c8ff4db8b916ca3592f5c757a715e691b9edec751ba19b29fc854baf9"),
            SpeechModelFile(FileRole.TOKENS, "tokens.txt", 207437),
        ),
        languages = setOf("en", "fr", "de", "it", "es", "pt", "el", "nl", "pl", "zh", "ja", "ko", "vi", "ar"),
        license = "Apache-2.0",
    )

    val WHISPER_TURBO = SpeechModel(
        id = "whisper-large-v3-turbo-int8",
        displayName = "Whisper large-v3-turbo (int8)",
        kind = SpeechModelKind.WHISPER,
        repo = "csukuangfj/sherpa-onnx-whisper-turbo",
        commitHash = "2ca6ff69fc878651b770880507669577ac41c2ff",
        files = listOf(
            SpeechModelFile(FileRole.ENCODER, "turbo-encoder.int8.onnx", 674716297, "b02dcdf54f348741e93fe732b67d933c8dcb6735655f710640143081db38878b"),
            SpeechModelFile(FileRole.DECODER, "turbo-decoder.int8.onnx", 361080764, "20accd02388482eb3a46bd615631adfdc85e1eb2c7db9ea3f02a40ffe6b81547"),
            SpeechModelFile(FileRole.TOKENS, "turbo-tokens.txt", 816730),
        ),
        languages = setOf("ko", "en", "ja", "zh", "de", "fr", "es"), // Whisper는 99개 언어. 대표 언어만 표기
        license = "MIT",
    )

    val MOONSHINE_TINY_KO = SpeechModel(
        id = "moonshine-tiny-ko",
        displayName = "Moonshine tiny 한국어",
        kind = SpeechModelKind.MOONSHINE,
        repo = "csukuangfj2/sherpa-onnx-moonshine-tiny-ko-quantized-2026-02-27",
        commitHash = "3f2e79d6fe04ae0009fcb150a035586c12ac742f",
        files = listOf(
            SpeechModelFile(FileRole.ENCODER, "encoder_model.ort", 13238176, "947260d46252f48eada86a34986b3f70c01d68a343959949a77375b94debd055"),
            SpeechModelFile(FileRole.DECODER, "decoder_model_merged.ort", 58327336, "95aa9f2e764b80625d2889d6ec9f05c965808e540ac50c16abd10c7ea33fe44b"),
            SpeechModelFile(FileRole.TOKENS, "tokens.txt", 549350),
        ),
        languages = setOf("ko"),
    )

    /**
     * SenseVoice Small (int8, 2024-07-17판). 중국어·영어·일본어·한국어·광둥어.
     * 실측(맥, 한국어 회의 22분): CER 25.7%(Whisper turbo 21.9%), 처리 속도 약 15배, 모델 239MB.
     * SM-A426N(4GB): 22분 회의 받아쓰기 172초, 최대 PSS 1.28GB(Whisper turbo는 불러오다 메모리 부족으로 종료).
     * 같은 저장소의 int8-2025-09-09판은 한국어가 깨져 나와(CER 72~97%) 쓰지 않는다.
     */
    val SENSE_VOICE_SMALL = SpeechModel(
        id = "sense-voice-small-int8",
        displayName = "SenseVoice Small (int8)",
        kind = SpeechModelKind.SENSE_VOICE,
        repo = "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17",
        commitHash = "2365baeacb507f821a0c8120fcee3d484dba7a07",
        files = listOf(
            SpeechModelFile(FileRole.MODEL, "model.int8.onnx", 239233841, "c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51"),
            SpeechModelFile(FileRole.TOKENS, "tokens.txt", 315894),
        ),
        languages = setOf("zh", "en", "ja", "ko", "yue"),
        license = "FunASR Model License", // https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE
    )

    val SILERO_VAD = SpeechModel(
        id = "silero-vad",
        displayName = "Silero VAD",
        kind = SpeechModelKind.SILERO_VAD,
        repo = "csukuangfj/vad",
        commitHash = "fba88cd2e921609e7675c3aaf51e0b9b295da4bc",
        files = listOf(SpeechModelFile(FileRole.MODEL, "silero_vad.onnx", 1807522, "a35ebf52fd3ce5f1469b2a36158dba761bc47b973ea3382b3186ca15b1f5af28")),
        license = "MIT",
    )

    /** 3D-Speaker CAM++ (중국어·영어 학습, 한국어 회의에서 4화자로 정리되는 것 확인). */
    val CAMPPLUS_ZH_EN = SpeechModel(
        id = "3dspeaker-campplus-zh-en",
        displayName = "CAM++ 화자 임베딩",
        kind = SpeechModelKind.SPEAKER_EMBEDDING,
        repo = "csukuangfj/speaker-embedding-models",
        commitHash = "a8055d6daef723a6a4ecf4de233708575bf4994f",
        files = listOf(
            SpeechModelFile(FileRole.MODEL, "3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx", 28281165, "53cab20ba8f2eb2f6e2d89ecc18e88ef3222169b61b4419cbc13666744a4574b"),
        ),
        license = "Apache-2.0",
    )

    val RECOGNIZERS = listOf(QWEN3_ASR_0_6B, COHERE_TRANSCRIBE, WHISPER_TURBO, SENSE_VOICE_SMALL, MOONSHINE_TINY_KO)
    val ALL = RECOGNIZERS + listOf(SILERO_VAD, CAMPPLUS_ZH_EN)

    fun byId(id: String): SpeechModel? = ALL.firstOrNull { it.id == id }
}
