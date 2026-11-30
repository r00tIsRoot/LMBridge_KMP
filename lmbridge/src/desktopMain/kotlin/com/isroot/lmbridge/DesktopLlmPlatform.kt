package com.isroot.lmbridge

/** 데스크톱에는 앱 번들 모델 개념이 없다. */
internal actual fun PlatformContext.extractBundledModel(fileName: String): String? = null
