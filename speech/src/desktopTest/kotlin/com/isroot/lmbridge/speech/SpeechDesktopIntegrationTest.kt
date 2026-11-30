package com.isroot.lmbridge.speech

import com.isroot.lmbridge.DesktopContext
import com.isroot.lmbridge.download.ModelDownloadManager.DownloadStatus
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 실제 모델로 하는 데스크톱 통합 테스트. 환경변수가 없으면 건너뛴다.
 * - LMBRIDGE_SPEECH_MODELS_DIR: sherpa 릴리스 압축을 푼 폴더들의 상위(폴더 이름 = HF 저장소 이름)
 * - LMBRIDGE_SPEECH_TEST_WAV: 16kHz mono 16-bit 한국어 WAV
 * - LMBRIDGE_SPEECH_NETWORK=1: VAD·화자 임베딩 모델을 SpeechModelManager로 실제로 내려받아 시험
 */
class SpeechDesktopIntegrationTest {
    private val modelsDir = System.getenv("LMBRIDGE_SPEECH_MODELS_DIR")
    private val wav = System.getenv("LMBRIDGE_SPEECH_TEST_WAV")?.let(::readWav16k)

    @Test
    fun recognizers_transcribeKorean() = runBlocking {
        if (modelsDir == null || wav == null) { println("SKIP: LMBRIDGE_SPEECH_MODELS_DIR / TEST_WAV 없음"); return@runBlocking }
        val clip = wav.copyOf(minOf(wav.size, 16_000 * 20)) // 앞 20초
        for (m in SpeechModels.RECOGNIZERS) {
            val dir = File(modelsDir, m.repo.substringAfterLast('/'))
            if (!dir.isDirectory) { println("SKIP ${m.id}: $dir 없음"); continue }
            val t0 = System.nanoTime()
            val r = SpeechRecognizer.create(LocalSpeechModel.fromDirectory(m, dir.path), RecognizerOptions(language = "ko", numThreads = 6))
            val load = (System.nanoTime() - t0) / 1e9
            val t1 = System.nanoTime()
            val text = r.transcribe(clip)
            val proc = (System.nanoTime() - t1) / 1e9
            r.release()
            println("%-28s load=%.1fs rtf=%.2f | %s".format(m.id, load, proc / (clip.size / 16000.0), text))
            assertTrue(Regex("[가-힣]").containsMatchIn(text), "${m.id}: 한국어 결과가 아님: $text")
        }
    }

    @Test
    fun vadAndSpeakerEmbedding_downloadAndRun() = runBlocking {
        if (System.getenv("LMBRIDGE_SPEECH_NETWORK") != "1" || wav == null) { println("SKIP: LMBRIDGE_SPEECH_NETWORK=1 / TEST_WAV 없음"); return@runBlocking }
        val ctx = DesktopContext(Files.createTempDirectory("lmbridge-speech").toFile())
        val mgr = SpeechModelManager(ctx)
        for (m in listOf(SpeechModels.SILERO_VAD, SpeechModels.CAMPPLUS_ZH_EN)) {
            val st = mgr.download(m).last()
            assertTrue(st is DownloadStatus.Completed, "${m.id} 다운로드: $st")
            assertTrue(mgr.isDownloaded(m))
        }
        val vad = VoiceActivityDetector.create(mgr.local(SpeechModels.SILERO_VAD)!!)
        val segs = ArrayList<SpeechSegment>()
        wav.toList().chunked(1600).forEach { segs += vad.accept(it.toFloatArray()) } // 0.1초 블록
        segs += vad.flush(); vad.release()
        println("VAD: ${segs.size}개 발화 " + segs.joinToString { "%.1f~%.1fs".format(it.startSample / 16000.0, it.endSample / 16000.0) })
        assertTrue(segs.isNotEmpty())

        val emb = SpeakerEmbedder.create(mgr.local(SpeechModels.CAMPPLUS_ZH_EN)!!)
        val vecs = segs.mapNotNull { emb.embed(it.samples) }
        emb.release()
        assertTrue(vecs.size >= 2, "임베딩 ${vecs.size}개")
        // 한 사람(TTS)의 발화끼리는 서로 비슷해야 한다
        val sim = Embeddings.cosine(Embeddings.normalize(vecs[0]), Embeddings.normalize(vecs[1]))
        println("임베딩 dim=${vecs[0].size}, 같은 화자 유사도=%.2f".format(sim))
        assertTrue(sim > 0.5f)
    }

    private fun readWav16k(path: String): FloatArray {
        val bytes = File(path).readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        while (pos + 8 <= bytes.size) { // "data" 청크 찾기
            val id = String(bytes, pos, 4); val len = bb.getInt(pos + 4)
            if (id == "data") return FloatArray(len / 2) { bb.getShort(pos + 8 + it * 2) / 32768f }
            pos += 8 + len
        }
        error("WAV data 청크 없음: $path")
    }
}
