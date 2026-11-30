package com.isroot.lmbridge

import com.isroot.lmbridge.inference.InferenceEngine

// LLM 모듈 전용 플랫폼 기능. 공유 플랫폼 핸들(PlatformContext·환경·IO 디스패처)은 core 모듈에 있다.

/**
 * 앱에 번들된 기본 모델을 쓸 수 있는 경로로 꺼낸다. 번들 개념이 없는 플랫폼은 null.
 * (Android는 assets에서 내부 저장소로 한 번 복사한다.)
 */
internal expect fun PlatformContext.extractBundledModel(fileName: String): String?

/** 현재 플랫폼의 추론 엔진 구현을 만든다. */
internal expect fun createInferenceEngine(): InferenceEngine
