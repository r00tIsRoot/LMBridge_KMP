package com.isroot.lmbridge.speech

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpeechModelsTest {

    private val requiredRoles = mapOf(
        SpeechModelKind.QWEN3_ASR to setOf(FileRole.CONV_FRONTEND, FileRole.ENCODER, FileRole.DECODER, FileRole.TOKENIZER_VOCAB),
        SpeechModelKind.COHERE_TRANSCRIBE to setOf(FileRole.ENCODER, FileRole.DECODER, FileRole.TOKENS),
        SpeechModelKind.WHISPER to setOf(FileRole.ENCODER, FileRole.DECODER, FileRole.TOKENS),
        SpeechModelKind.MOONSHINE to setOf(FileRole.ENCODER, FileRole.DECODER, FileRole.TOKENS),
        SpeechModelKind.SENSE_VOICE to setOf(FileRole.MODEL, FileRole.TOKENS),
        SpeechModelKind.SILERO_VAD to setOf(FileRole.MODEL),
        SpeechModelKind.SPEAKER_EMBEDDING to setOf(FileRole.MODEL),
    )

    @Test
    fun catalog_isConsistent() {
        assertEquals(SpeechModels.ALL.size, SpeechModels.ALL.map { it.id }.toSet().size, "id 중복")
        for (m in SpeechModels.ALL) {
            assertTrue(Regex("[0-9a-f]{40}").matches(m.commitHash), "${m.id} 커밋 해시")
            assertTrue(m.files.map { it.role }.containsAll(requiredRoles.getValue(m.kind)), "${m.id} 필수 파일")
            assertEquals(m.files.size, m.files.map { it.role }.toSet().size, "${m.id} 역할 중복")
            m.files.forEach { f ->
                assertTrue(f.sizeInBytes > 0, "${m.id}/${f.path} 크기")
                f.sha256?.let { assertTrue(Regex("[0-9a-f]{64}").matches(it), "${m.id}/${f.path} sha256") }
            }
            assertEquals(m, SpeechModels.byId(m.id))
        }
    }

    @Test
    fun qwenTokenizerFiles_shareOneDirectory() {
        val dirs = SpeechModels.QWEN3_ASR_0_6B.files
            .filter { it.role.name.startsWith("TOKENIZER") }.map { it.path.substringBeforeLast('/') }.toSet()
        assertEquals(setOf("tokenizer"), dirs)
    }

    @Test
    fun filesOfOneModel_mapToOneStoreDirectory() {
        val m = SpeechModels.COHERE_TRANSCRIBE
        // encoder.int8.onnx.data는 encoder 옆에 있어야 onnxruntime이 찾는다 → 같은 저장소 디렉터리
        assertEquals(1, m.files.map { m.modelInfo(it).toDirName() }.toSet().size)
    }

    @Test
    fun streamOptions_perModelPolicy() {
        val q = SpeechRecognizer.streamOptions(SpeechModelKind.QWEN3_ASR, "ko", listOf("박민수", "결제 모듈"))
        assertEquals(mapOf("language" to "Korean", "hotwords" to "박민수,결제 모듈"), q)
        assertEquals(emptyMap(), SpeechRecognizer.streamOptions(SpeechModelKind.QWEN3_ASR, null, emptyList()))
        assertEquals(mapOf("max_tokens_per_second" to "25"), SpeechRecognizer.streamOptions(SpeechModelKind.WHISPER, "ko", emptyList()))
        assertEquals(emptyMap(), SpeechRecognizer.streamOptions(SpeechModelKind.WHISPER, "en", emptyList()))
        assertEquals(emptyMap(), SpeechRecognizer.streamOptions(SpeechModelKind.COHERE_TRANSCRIBE, "ko", listOf("x")))
        assertNull(SpeechRecognizer.qwenLanguageName("xx"))
        assertEquals("오늘 참석자는", SpeechRecognizer.cleanText(" \u2581오늘 참석자는 "))
    }
}
