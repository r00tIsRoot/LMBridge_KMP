package com.isroot.lmbridge

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

// Android와 데스크톱(JVM)이 공유하는 core 플랫폼 구현.

@InternalLMBridgeApi
actual val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
