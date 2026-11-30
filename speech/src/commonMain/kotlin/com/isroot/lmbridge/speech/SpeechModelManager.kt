package com.isroot.lmbridge.speech

import com.isroot.lmbridge.PlatformContext
import com.isroot.lmbridge.download.ModelDownloadManager
import com.isroot.lmbridge.download.ModelDownloadManager.DownloadStatus
import com.isroot.lmbridge.download.ModelStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * 음성 모델 다운로드·조회. 파일마다 core의 [ModelDownloadManager](이어받기·SHA-256 검증·원자적 승격)를 쓰고,
 * 진행률은 모델 전체 바이트 기준으로 합쳐서 내보낸다.
 */
class SpeechModelManager(context: PlatformContext) {
    private val store = ModelStore(context)
    private val downloader = ModelDownloadManager(context, store)

    fun isDownloaded(model: SpeechModel): Boolean = model.files.all { store.isPresent(model.modelInfo(it)) }

    fun local(model: SpeechModel): LocalSpeechModel? {
        if (!isDownloaded(model)) return null
        return LocalSpeechModel(model, model.files.associate { it.role to store.fileFor(model.modelInfo(it)) })
    }

    /** 모든 파일을 순서대로 받는다. 이미 있는 파일은 건너뛰고, 실패하면 그 자리에서 멈춘다(다시 부르면 이어받음). */
    fun download(model: SpeechModel, accessToken: String? = null): Flow<DownloadStatus> = flow {
        emit(DownloadStatus.NotStarted)
        val total = model.sizeInBytes
        var done = 0L
        for (file in model.files) {
            val info = model.modelInfo(file)
            var failed: DownloadStatus.Failed? = null
            downloader.downloadModel(info, accessToken).collect { st ->
                when (st) {
                    is DownloadStatus.Downloading -> {
                        val received = done + st.receivedBytes
                        emit(DownloadStatus.Downloading(total, received, ((received * 100) / total.coerceAtLeast(1)).toInt()))
                    }
                    is DownloadStatus.Verifying -> emit(st)
                    is DownloadStatus.Failed -> failed = st
                    else -> Unit
                }
            }
            failed?.let { emit(DownloadStatus.Failed("${file.path}: ${it.message}", it.error)); return@flow }
            done += file.sizeInBytes
        }
        emit(DownloadStatus.Completed(store.dirFor(model.modelInfo(model.files.first()))))
    }

    fun delete(model: SpeechModel): Boolean = store.delete(model.modelInfo(model.files.first()))
}
