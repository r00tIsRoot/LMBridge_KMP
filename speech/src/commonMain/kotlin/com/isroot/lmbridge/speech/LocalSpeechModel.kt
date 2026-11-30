package com.isroot.lmbridge.speech

import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/** 기기에 있는 음성 모델(역할별 파일 경로). [SpeechModelManager.local] 또는 [fromDirectory]로 얻는다. */
class LocalSpeechModel internal constructor(
    val model: SpeechModel,
    private val paths: Map<FileRole, String>,
) {
    fun path(role: FileRole): String = paths[role] ?: error("${model.id}: ${role} 파일이 없습니다")

    fun pathOrNull(role: FileRole): String? = paths[role]

    /** 토크나이저 파일들이 있는 디렉터리(Qwen3-ASR). */
    internal fun tokenizerDir(): String = Path(path(FileRole.TOKENIZER_VOCAB)).parent.toString()

    companion object {
        /**
         * 이미 받아 둔 디렉터리(예: sherpa-onnx 릴리스 압축을 푼 폴더, adb push한 폴더)에서 모델을 연다.
         * 파일 구성이 [model]과 같아야 한다(크기는 확인하지 않음).
         */
        fun fromDirectory(model: SpeechModel, dir: String): LocalSpeechModel {
            val paths = model.files.associate { f -> f.role to Path(dir, f.path).toString() }
            val missing = paths.filterValues { !SystemFileSystem.exists(Path(it)) }
            require(missing.isEmpty()) { "${model.id}: $dir 에 없는 파일 ${missing.values}" }
            return LocalSpeechModel(model, paths)
        }
    }
}
