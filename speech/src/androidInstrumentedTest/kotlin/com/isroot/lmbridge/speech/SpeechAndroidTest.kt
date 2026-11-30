package com.isroot.lmbridge.speech

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.isroot.lmbridge.download.ModelDownloadManager.DownloadStatus
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.assertTrue

/**
 * 실기기 검증. `connectedAndroidTest` 대신 APK를 설치하고 인자를 넘겨 실행한다(AGENTS.md).
 *   adb shell am instrument -w -e modelsDir /data/local/tmp/lmbridge-speech -e wav /data/local/tmp/lmbridge-speech/ko.wav \
 *     com.isroot.lmbridge.speech.test/androidx.test.runner.AndroidJUnitRunner
 * 인자가 없으면 건너뛴다.
 */
@RunWith(AndroidJUnit4::class)
class SpeechAndroidTest {
    private val args = InstrumentationRegistry.getArguments()
    private val modelsDir = args.getString("modelsDir")
    private val wav = args.getString("wav")?.let(::readWav16k)
    private val only = args.getString("models")?.split(",")?.toSet()

    @Test
    fun recognizers_transcribeKorean() = runBlocking {
        if (modelsDir == null || wav == null) { log("SKIP: modelsDir/wav 인자 없음"); return@runBlocking }
        val clip = wav.copyOf(minOf(wav.size, 16_000 * 20))
        for (m in SpeechModels.RECOGNIZERS) {
            if (only != null && m.id !in only) continue
            val dir = File(modelsDir, m.repo.substringAfterLast('/'))
            if (!dir.isDirectory) { log("SKIP ${m.id}: $dir 없음"); continue }
            val t0 = System.nanoTime()
            val r = SpeechRecognizer.create(LocalSpeechModel.fromDirectory(m, dir.path), RecognizerOptions(language = "ko", numThreads = 6))
            val load = (System.nanoTime() - t0) / 1e9
            val t1 = System.nanoTime()
            val text = r.transcribe(clip)
            val proc = (System.nanoTime() - t1) / 1e9
            r.release()
            log("RESULT %s load=%.1fs rtf=%.2f | %s".format(m.id, load, proc / (clip.size / 16000.0), text))
            assertTrue(Regex("[가-힣]").containsMatchIn(text), "${m.id}: $text")
        }
    }

    @Test
    fun vadAndSpeakerEmbedding_downloadAndRun() = runBlocking {
        if (wav == null) { log("SKIP: wav 인자 없음"); return@runBlocking }
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val mgr = SpeechModelManager(ctx)
        for (m in listOf(SpeechModels.SILERO_VAD, SpeechModels.CAMPPLUS_ZH_EN)) {
            val st = mgr.download(m).last()
            assertTrue(st is DownloadStatus.Completed, "${m.id}: $st")
        }
        val vad = VoiceActivityDetector.create(mgr.local(SpeechModels.SILERO_VAD)!!)
        val segs = ArrayList<SpeechSegment>()
        var i = 0
        while (i < wav.size) { val n = minOf(1600, wav.size - i); segs += vad.accept(wav.copyOfRange(i, i + n)); i += n }
        segs += vad.flush(); vad.release()
        val emb = SpeakerEmbedder.create(mgr.local(SpeechModels.CAMPPLUS_ZH_EN)!!)
        val vecs = segs.mapNotNull { emb.embed(it.samples) }
        emb.release()
        val sim = Embeddings.cosine(Embeddings.normalize(vecs[0]), Embeddings.normalize(vecs[1]))
        log("RESULT vad=${segs.size}개 dim=${vecs[0].size} 같은화자유사도=%.2f".format(sim))
        assertTrue(segs.isNotEmpty() && sim > 0.5f)
    }

    private fun log(s: String) { Log.i("SpeechAndroidTest", s); println(s) }

    private fun readWav16k(path: String): FloatArray {
        val bytes = File(path).readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4); val len = bb.getInt(pos + 4)
            if (id == "data") return FloatArray(len / 2) { bb.getShort(pos + 8 + it * 2) / 32768f }
            pos += 8 + len
        }
        error("WAV data 청크 없음")
    }
}
