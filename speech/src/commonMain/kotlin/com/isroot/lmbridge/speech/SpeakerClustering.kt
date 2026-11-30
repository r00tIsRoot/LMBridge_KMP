package com.isroot.lmbridge.speech

import kotlin.math.sqrt

/** 화자 임베딩 벡터 유틸(순수 로직). */
object Embeddings {
    fun normalize(v: FloatArray): FloatArray {
        var n = 0.0
        for (x in v) n += x * x
        val inv = if (n > 0) (1.0 / sqrt(n)).toFloat() else 0f
        return FloatArray(v.size) { v[it] * inv }
    }

    /** 두 벡터가 정규화되어 있다고 가정한 코사인 유사도. */
    fun cosine(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    fun mean(vs: List<FloatArray>): FloatArray {
        val out = FloatArray(vs.first().size)
        for (v in vs) for (i in v.indices) out[i] += v[i]
        return normalize(out)
    }
}

/**
 * 회의 중 실시간 화자 배정. 가장 가까운 화자 중심과의 유사도가 [threshold] 이상이면 그 화자,
 * 아니면 새 화자를 만든다. 중심은 누적 평균으로 갱신한다.
 * 실시간 라벨은 임시값이고, 회의 종료 후 [Agglomerative]로 전체를 다시 묶는다.
 */
class OnlineSpeakerClusterer(private val threshold: Float = 0.5f) {
    private val sums = mutableListOf<FloatArray>()
    private val centroids = mutableListOf<FloatArray>()

    val speakerCount: Int get() = centroids.size

    fun assign(embedding: FloatArray): Int {
        val e = Embeddings.normalize(embedding)
        var best = -1
        var bestSim = -2f
        centroids.forEachIndexed { i, c ->
            val s = Embeddings.cosine(e, c)
            if (s > bestSim) { bestSim = s; best = i }
        }
        if (best < 0 || bestSim < threshold) {
            sums += e.copyOf()
            centroids += e
            return centroids.size - 1
        }
        val sum = sums[best]
        for (i in sum.indices) sum[i] += e[i]
        centroids[best] = Embeddings.normalize(sum)
        return best
    }
}

/** 평균 연결(average linkage) 응집형 군집. 회의 종료 후 화자 라벨을 전체 문맥으로 다시 정한다. */
object Agglomerative {
    /**
     * @param weights 항목별 길이(초). [minClusterSeconds] 미만의 작은 군집(잡음·겹친 발화·맞장구)은
     *                가장 가까운 큰 군집에 합친다. null이면 이 단계를 건너뛴다.
     * @param maxClusters 참석자 수를 알면 그 수 이하가 될 때까지 계속 합친다.
     * @return 입력 순서대로의 군집 번호(처음 등장 순서로 0,1,2…). 임베딩이 null인 항목은 -1(미상).
     *
     * 실측(실제 41분 회의, 339발화): 임계값 0.5에서 18군집 → 30초 이상 말한 군집은 4개, 나머지 14개는 1~14초 조각.
     */
    fun cluster(
        embeddings: List<FloatArray?>,
        threshold: Float = 0.5f,
        weights: List<Double>? = null,
        minClusterSeconds: Double = 15.0,
        maxClusters: Int? = null,
    ): IntArray {
        val idx = embeddings.indices.filter { embeddings[it] != null }
        val vs = idx.map { Embeddings.normalize(embeddings[it]!!) }
        val n = vs.size
        val sim = Array(n) { i -> FloatArray(n) { j -> Embeddings.cosine(vs[i], vs[j]) } }
        val clusters = (0 until n).map { mutableListOf(it) }.toMutableList()
        fun linkage(a: List<Int>, b: List<Int>): Float {
            var s = 0f
            for (i in a) for (j in b) s += sim[i][j]
            return s / (a.size * b.size)
        }
        fun bestPair(): Triple<Int, Int, Float>? {
            var bi = -1; var bj = -1; var best = -2f
            for (i in clusters.indices) for (j in i + 1 until clusters.size) {
                val l = linkage(clusters[i], clusters[j])
                if (l > best) { best = l; bi = i; bj = j }
            }
            return if (bi < 0) null else Triple(bi, bj, best)
        }
        while (clusters.size > 1) {
            val (bi, bj, best) = bestPair() ?: break
            if (best < threshold) break
            clusters[bi].addAll(clusters[bj]); clusters.removeAt(bj)
        }
        // 작은 군집 → 가장 가까운 큰 군집
        if (weights != null) {
            val w = idx.map { weights[it] }
            fun secs(c: List<Int>) = c.sumOf { w[it] }
            while (true) {
                val big = clusters.filter { secs(it) >= minClusterSeconds }
                val small = clusters.filter { secs(it) < minClusterSeconds }
                if (big.isEmpty() || small.isEmpty()) break
                val s0 = small.minBy { secs(it) }
                val target = big.maxBy { linkage(s0, it) }
                target.addAll(s0); clusters.remove(s0)
            }
        }
        if (maxClusters != null) {
            while (clusters.size > maxClusters.coerceAtLeast(1)) {
                val (bi, bj, _) = bestPair() ?: break
                clusters[bi].addAll(clusters[bj]); clusters.removeAt(bj)
            }
        }
        val labelOf = IntArray(n)
        clusters.forEachIndexed { c, members -> members.forEach { labelOf[it] = c } }
        val remap = HashMap<Int, Int>()
        val out = IntArray(embeddings.size) { -1 }
        idx.forEachIndexed { k, original -> out[original] = remap.getOrPut(labelOf[k]) { remap.size } }
        return out
    }
}
