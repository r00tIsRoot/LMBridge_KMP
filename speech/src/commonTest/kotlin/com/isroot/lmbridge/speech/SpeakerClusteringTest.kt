package com.isroot.lmbridge.speech

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class SpeakerClusteringTest {
    private val rnd = Random(7)
    private fun voice(seed: Int): () -> FloatArray {
        val base = FloatArray(32) { Random(seed).nextFloat() - 0.5f }
        return { FloatArray(32) { i -> base[i] + (rnd.nextFloat() - 0.5f) * 0.05f } }
    }

    @Test
    fun online_separatesTwoVoices() {
        val a = voice(1); val b = voice(2)
        val c = OnlineSpeakerClusterer(0.7f)
        assertEquals(listOf(0, 0, 1, 0, 1, 1), listOf(a(), a(), b(), a(), b(), b()).map(c::assign))
        assertEquals(2, c.speakerCount)
    }

    @Test
    fun agglomerative_relabelsByFirstAppearance_andSkipsNull() {
        val a = voice(1); val b = voice(2); val c = voice(3)
        assertContentEquals(intArrayOf(0, 1, -1, 0, 2, 1), Agglomerative.cluster(listOf(b(), a(), null, b(), c(), a()), 0.7f))
    }

    @Test
    fun agglomerative_mergesTinyClusters_andCapsCount() {
        val a = voice(1); val b = voice(2); val c = voice(3)
        val embs = listOf(a(), a(), b(), b(), c())
        assertEquals(2, Agglomerative.cluster(embs, 0.7f, weights = listOf(20.0, 20.0, 20.0, 20.0, 3.0)).distinct().size)
        assertEquals(setOf(0), Agglomerative.cluster(embs, 0.7f, maxClusters = 1).toSet())
    }
}
