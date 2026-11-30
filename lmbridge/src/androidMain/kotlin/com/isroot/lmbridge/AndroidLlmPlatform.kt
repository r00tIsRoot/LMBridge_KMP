package com.isroot.lmbridge

import java.io.File
import java.io.FileOutputStream

internal actual fun PlatformContext.extractBundledModel(fileName: String): String? {
    val outFile = File(filesDir, fileName)
    if (!outFile.exists()) {
        try {
            assets.open(fileName).use { input ->
                FileOutputStream(outFile).use { output -> input.copyTo(output) }
            }
        } catch (e: Exception) {
            outFile.delete()
            return null
        }
    }
    return outFile.absolutePath
}
