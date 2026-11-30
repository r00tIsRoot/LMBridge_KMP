package com.isroot.lmbridge

import kotlinx.coroutines.CoroutineDispatcher

/**
 * LMBridge 모듈끼리만 쓰는 API 표시. 앱 코드에서 쓰지 않는다(호환성 보장 대상이 아님).
 * core의 플랫폼 환경·IO 디스패처처럼 LLM(`kmp`)·음성(`kmp-speech`) 모듈이 함께 쓰는 내부 기능에 붙인다.
 */
@RequiresOptIn(
    message = "LMBridge 모듈 내부용 API입니다. 앱 코드에서 쓰지 마세요.",
    level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY, AnnotationTarget.CONSTRUCTOR)
annotation class InternalLMBridgeApi

/**
 * 플랫폼별 실행 환경의 진입 핸들.
 *
 * - Android: `android.content.Context`의 별칭이라 기존처럼 `LMBridgeClient.Builder(context)`로 쓴다.
 * - 데스크톱: `DesktopContext`(앱 데이터 디렉터리를 지정)를 넘긴다.
 */
expect abstract class PlatformContext

/** 초기화 시점에 플랫폼에서 읽어 오는 값. */
@InternalLMBridgeApi
class PlatformEnvironment(
    /** 엔진 캐시 디렉터리(컴파일된 커널 등). null이면 엔진 기본값. */
    val cacheDir: String?,
    /** 다운로드한 모델을 둘 루트 디렉터리. */
    val modelRootDir: String,
    /** 기기 총 메모리(바이트). 인메모리 입력 예산 산출에 쓴다. */
    val totalMemoryBytes: Long,
    /** 저사양 기기 여부(Android `isLowRamDevice`). 예산을 한 단계 낮춘다. */
    val isLowRamDevice: Boolean,
    /** NPU 벤더 런타임을 찾을 디렉터리(Android `nativeLibraryDir`). 없으면 null. */
    val nativeLibraryDir: String?,
)

@InternalLMBridgeApi
expect fun PlatformContext.environment(): PlatformEnvironment

/** 파일·네트워크 IO용 디스패처. */
@InternalLMBridgeApi
expect val ioDispatcher: CoroutineDispatcher
