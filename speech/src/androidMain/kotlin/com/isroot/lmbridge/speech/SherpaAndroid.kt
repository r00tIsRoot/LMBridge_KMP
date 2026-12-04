package com.isroot.lmbridge.speech

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineCohereTranscribeModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineQwen3AsrModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

// Android: sherpa-onnx AAR의 Kotlin API(데이터 클래스). 데스크톱판(SherpaDesktop.kt)과 설정 내용은 같다.

internal actual fun createNativeRecognizer(spec: RecognizerSpec): NativeRecognizer {
    val p = spec.paths
    val model = when (spec.kind) {
        SpeechModelKind.QWEN3_ASR -> OfflineModelConfig(
            qwen3Asr = OfflineQwen3AsrModelConfig(
                convFrontend = p.getValue(FileRole.CONV_FRONTEND),
                encoder = p.getValue(FileRole.ENCODER),
                decoder = p.getValue(FileRole.DECODER),
                tokenizer = spec.tokenizerDir!!,
                maxTotalLen = 1024,
                maxNewTokens = spec.maxNewTokens,
            ),
            numThreads = spec.numThreads,
        )
        SpeechModelKind.COHERE_TRANSCRIBE -> OfflineModelConfig(
            cohereTranscribe = OfflineCohereTranscribeModelConfig(
                encoder = p.getValue(FileRole.ENCODER),
                decoder = p.getValue(FileRole.DECODER),
                language = spec.configLanguage,
                usePunct = true,
                useItn = true,
            ),
            tokens = p.getValue(FileRole.TOKENS),
            numThreads = spec.numThreads,
        )
        SpeechModelKind.WHISPER -> OfflineModelConfig(
            whisper = OfflineWhisperModelConfig(
                encoder = p.getValue(FileRole.ENCODER),
                decoder = p.getValue(FileRole.DECODER),
                language = spec.configLanguage,
                task = "transcribe",
            ),
            tokens = p.getValue(FileRole.TOKENS),
            numThreads = spec.numThreads,
        )
        SpeechModelKind.MOONSHINE -> OfflineModelConfig(
            moonshine = OfflineMoonshineModelConfig(
                encoder = p.getValue(FileRole.ENCODER),
                mergedDecoder = p.getValue(FileRole.DECODER),
            ),
            tokens = p.getValue(FileRole.TOKENS),
            numThreads = spec.numThreads,
        )
        SpeechModelKind.SENSE_VOICE -> OfflineModelConfig(
            senseVoice = OfflineSenseVoiceModelConfig(
                model = p.getValue(FileRole.MODEL),
                language = spec.configLanguage, // 빈 값이면 자동 감지
                useInverseTextNormalization = true,
            ),
            tokens = p.getValue(FileRole.TOKENS),
            numThreads = spec.numThreads,
        )
        else -> error("음성 인식 모델이 아닙니다: ${spec.kind}")
    }
    val config = OfflineRecognizerConfig(
        featConfig = FeatureConfig(sampleRate = 16_000, featureDim = if (spec.kind == SpeechModelKind.QWEN3_ASR) 128 else 80),
        modelConfig = model,
    )
    val recognizer = OfflineRecognizer(null, config)
    return object : NativeRecognizer {
        override fun decode(samples: FloatArray, sampleRate: Int, streamOptions: Map<String, String>): String {
            val stream = recognizer.createStream()
            try {
                streamOptions.forEach { (k, v) -> stream.setOption(k, v) }
                stream.acceptWaveform(samples, sampleRate)
                recognizer.decode(stream)
                return recognizer.getResult(stream).text
            } finally {
                stream.release()
            }
        }

        override fun release() = recognizer.release()
    }
}

internal actual fun createNativeVad(modelPath: String, options: VadOptions, sampleRate: Int): NativeVad {
    val vad = Vad(
        null,
        VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = modelPath,
                threshold = options.threshold,
                minSilenceDuration = options.minSilenceSeconds,
                minSpeechDuration = options.minSpeechSeconds,
                windowSize = VoiceActivityDetector.WINDOW,
                maxSpeechDuration = options.maxSpeechSeconds,
            ),
            sampleRate = sampleRate,
            numThreads = 1,
        ),
    )
    return object : NativeVad {
        override fun acceptWindow(window: FloatArray) = vad.acceptWaveform(window)
        override fun flush() = vad.flush()
        override fun drain(): List<SpeechSegment> {
            val out = ArrayList<SpeechSegment>()
            while (!vad.empty()) {
                val seg = vad.front()
                vad.pop()
                out += SpeechSegment(seg.start.toLong(), seg.samples)
            }
            return out
        }
        override fun release() = vad.release()
    }
}

internal actual fun createNativeEmbedder(modelPath: String, numThreads: Int): NativeEmbedder {
    val ex = SpeakerEmbeddingExtractor(null, SpeakerEmbeddingExtractorConfig(model = modelPath, numThreads = numThreads))
    return object : NativeEmbedder {
        override fun embed(samples: FloatArray, sampleRate: Int): FloatArray? {
            val stream = ex.createStream()
            try {
                stream.acceptWaveform(samples, sampleRate)
                stream.inputFinished()
                return if (ex.isReady(stream)) ex.compute(stream) else null
            } finally {
                stream.release()
            }
        }
        override fun release() = ex.release()
    }
}
