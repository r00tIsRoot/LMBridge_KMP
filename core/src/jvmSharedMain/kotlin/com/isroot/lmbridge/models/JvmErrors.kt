package com.isroot.lmbridge.models

import com.isroot.lmbridge.InternalLMBridgeApi

@InternalLMBridgeApi
actual fun Throwable.isOutOfMemory(): Boolean = this is OutOfMemoryError
