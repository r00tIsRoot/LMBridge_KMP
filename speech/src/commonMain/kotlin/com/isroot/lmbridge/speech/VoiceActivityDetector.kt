package com.isroot.lmbridge.speech

/** VAD가 잘라낸 발화 구간. [startSample]은 detector에 넣기 시작한 지점부터의 샘플 위치. */
class SpeechSegment(val startSample: Long, val samples: FloatArray) {
    val endSample: Long get() = startSample + samples.size
}

/**
 * @property maxSpeechSeconds 한 발화가 이보다 길면 강제로 자른다(음성 인식 1회 입력 상한 대비).
 */
data class VadOptions(
    val threshold: Float = 0.5f,
    val minSilenceSeconds: Float = 0.5f,
    val minSpeechSeconds: Float = 0.25f,
    val maxSpeechSeconds: Float = 20f,
)

/**
 * 오디오 스트림 → 발화 구간(Silero VAD). 크기가 제각각인 블록을 그대로 넣으면 내부에서 512샘플 창으로 맞춘다.
 * 한 코루틴(스레드)에서만 쓴다. 다 쓰면 [release]한다.
 */
class VoiceActivityDetector private constructor(
    private val native: NativeVad,
    val sampleRate: Int,
) {
    private val window = FloatArray(WINDOW)
    private var fill = 0
    private var released = false

    /** 지금까지 넣은 샘플 수(= 현재 시각). */
    var totalSamples: Long = 0
        private set

    fun accept(samples: FloatArray, count: Int = samples.size): List<SpeechSegment> {
        check(!released) { "VoiceActivityDetector가 이미 해제되었습니다" }
        val out = ArrayList<SpeechSegment>()
        var i = 0
        while (i < count) {
            val n = minOf(WINDOW - fill, count - i)
            samples.copyInto(window, fill, i, i + n)
            fill += n; i += n
            if (fill == WINDOW) {
                native.acceptWindow(window.copyOf())
                fill = 0
                out += native.drain()
            }
        }
        totalSamples += count
        return out
    }

    /** 입력이 끝났을 때 남은 발화를 내보낸다. */
    fun flush(): List<SpeechSegment> {
        native.flush()
        return native.drain()
    }

    fun release() {
        if (released) return
        released = true
        native.release()
    }

    companion object {
        internal const val WINDOW = 512

        fun create(local: LocalSpeechModel, options: VadOptions = VadOptions(), sampleRate: Int = 16_000): VoiceActivityDetector {
            require(local.model.kind == SpeechModelKind.SILERO_VAD) { "${local.model.id}는 VAD 모델이 아닙니다" }
            return VoiceActivityDetector(createNativeVad(local.path(FileRole.MODEL), options, sampleRate), sampleRate)
        }
    }
}
