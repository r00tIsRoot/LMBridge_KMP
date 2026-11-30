package com.isroot.lmbridge.speech

/**
 * 발화 → 화자 임베딩(목소리 특징 벡터). [OnlineSpeakerClusterer]·[Agglomerative]로 묶어 화자를 나눈다.
 * [minSeconds]보다 짧은 발화("네")는 임베딩이 불안정해 null을 돌려준다.
 */
class SpeakerEmbedder private constructor(private val native: NativeEmbedder, val minSeconds: Float) {
    private var released = false

    fun embed(samples: FloatArray, sampleRate: Int = 16_000): FloatArray? {
        check(!released) { "SpeakerEmbedder가 이미 해제되었습니다" }
        if (samples.size < minSeconds * sampleRate) return null
        return native.embed(samples, sampleRate)
    }

    fun release() {
        if (released) return
        released = true
        native.release()
    }

    companion object {
        fun create(local: LocalSpeechModel, numThreads: Int = 2, minSeconds: Float = 1.0f): SpeakerEmbedder {
            require(local.model.kind == SpeechModelKind.SPEAKER_EMBEDDING) { "${local.model.id}는 화자 임베딩 모델이 아닙니다" }
            return SpeakerEmbedder(createNativeEmbedder(local.path(FileRole.MODEL), numThreads), minSeconds)
        }
    }
}
