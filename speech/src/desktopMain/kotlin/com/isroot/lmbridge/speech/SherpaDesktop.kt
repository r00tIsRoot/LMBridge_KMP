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

// 데스크톱: sherpa-onnx JVM 판의 Java API(빌더). 네이티브는 OS별 JAR에서 sherpa가 스스로 불러온다.
// Android판(SherpaAndroid.kt)과 설정 내용은 같다.

internal actual fun createNativeRecognizer(spec: RecognizerSpec): NativeRecognizer {
    val p = spec.paths
    val model = OfflineModelConfig.builder().setNumThreads(spec.numThreads)
    when (spec.kind) {
        SpeechModelKind.QWEN3_ASR -> model.setQwen3Asr(
            OfflineQwen3AsrModelConfig.builder()
                .setConvFrontend(p.getValue(FileRole.CONV_FRONTEND))
                .setEncoder(p.getValue(FileRole.ENCODER))
                .setDecoder(p.getValue(FileRole.DECODER))
                .setTokenizer(spec.tokenizerDir!!)
                .setMaxTotalLen(1024)
                .setMaxNewTokens(spec.maxNewTokens)
                .build(),
        )
        SpeechModelKind.COHERE_TRANSCRIBE -> model.setCohereTranscribe(
            OfflineCohereTranscribeModelConfig.builder()
                .setEncoder(p.getValue(FileRole.ENCODER))
                .setDecoder(p.getValue(FileRole.DECODER))
                .setLanguage(spec.configLanguage)
                .setUsePunct(true)
                .setUseItn(true)
                .build(),
        ).setTokens(p.getValue(FileRole.TOKENS))
        SpeechModelKind.WHISPER -> model.setWhisper(
            OfflineWhisperModelConfig.builder()
                .setEncoder(p.getValue(FileRole.ENCODER))
                .setDecoder(p.getValue(FileRole.DECODER))
                .setLanguage(spec.configLanguage)
                .setTask("transcribe")
                .build(),
        ).setTokens(p.getValue(FileRole.TOKENS))
        SpeechModelKind.MOONSHINE -> model.setMoonshine(
            OfflineMoonshineModelConfig.builder()
                .setEncoder(p.getValue(FileRole.ENCODER))
                .setMergedDecoder(p.getValue(FileRole.DECODER))
                .build(),
        ).setTokens(p.getValue(FileRole.TOKENS))
        SpeechModelKind.SENSE_VOICE -> model.setSenseVoice(
            OfflineSenseVoiceModelConfig.builder()
                .setModel(p.getValue(FileRole.MODEL))
                .setLanguage(spec.configLanguage) // 빈 값이면 자동 감지
                .setInverseTextNormalization(true)
                .build(),
        ).setTokens(p.getValue(FileRole.TOKENS))
        else -> error("음성 인식 모델이 아닙니다: ${spec.kind}")
    }
    val config = OfflineRecognizerConfig.builder()
        .setFeatureConfig(
            FeatureConfig.builder().setSampleRate(16_000)
                .setFeatureDim(if (spec.kind == SpeechModelKind.QWEN3_ASR) 128 else 80).build(),
        )
        .setOfflineModelConfig(model.build())
        .build()
    val recognizer = OfflineRecognizer(config)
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
        VadModelConfig.builder()
            .setSileroVadModelConfig(
                SileroVadModelConfig.builder()
                    .setModel(modelPath)
                    .setThreshold(options.threshold)
                    .setMinSilenceDuration(options.minSilenceSeconds)
                    .setMinSpeechDuration(options.minSpeechSeconds)
                    .setWindowSize(VoiceActivityDetector.WINDOW)
                    .setMaxSpeechDuration(options.maxSpeechSeconds)
                    .build(),
            )
            .setSampleRate(sampleRate)
            .setNumThreads(1)
            .build(),
    )
    return object : NativeVad {
        override fun acceptWindow(window: FloatArray) = vad.acceptWaveform(window)
        override fun flush() = vad.flush()
        override fun drain(): List<SpeechSegment> {
            val out = ArrayList<SpeechSegment>()
            while (!vad.empty()) {
                val seg = vad.front()
                vad.pop()
                out += SpeechSegment(seg.start, seg.samples)
            }
            return out
        }
        override fun release() = vad.release()
    }
}

internal actual fun createNativeEmbedder(modelPath: String, numThreads: Int): NativeEmbedder {
    val ex = SpeakerEmbeddingExtractor(
        SpeakerEmbeddingExtractorConfig.builder().setModel(modelPath).setNumThreads(numThreads).build(),
    )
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
