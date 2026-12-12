// PENJELASAN FILE: Menghitung jalur terpendek dari titik awal ke tujuan pada graf peta. Graf adalah kumpulan titik dan jalur penghubungnya.
package com.smartmarket.kiosk.data.algoritma

import com.smartmarket.kiosk.data.model_data.MapGraph
import com.smartmarket.kiosk.data.model_data.Route

/** Hasil pencarian jalur terpendek. Jenis hasil dibatasi agar setiap kemungkinan ditangani tanpa meneruskan kesalahan ke tampilan. */
sealed interface PathResult {
    data class Success(val route: Route) : PathResult

    /** Titik tujuan ada, tetapi tidak dapat dicapai dari titik awal. */
    data object Unreachable : PathResult

    /** ID titik awal atau tujuan tidak ada dalam graf. */
    data object InvalidNode : PathResult

    /** Graf tidak memiliki titik atau titik awal/tujuan tidak tersedia. */
    data object EmptyGraph : PathResult
}

/** Algoritma Dijkstra untuk jalur terpendek pada graf dua arah dengan bobot tidak negatif. Ditulis dalam Kotlin tanpa ketergantungan Android agar dapat diuji langsung. */
object Dijkstra {

    /** Menghasilkan jalur terpendek dari [startId] ke [targetId]. Bobot negatif ditolak melalui [IllegalArgumentException] karena tidak cocok untuk Dijkstra; graf demo tidak memilikinya. Jika awal sama dengan tujuan, hasilnya satu titik dengan bobot nol. */
    // Mencari jalur dengan total bobot terkecil dari titik awal ke tujuan.
    fun shortestPath(graph: MapGraph, startId: String, targetId: String): PathResult {
        if (graph.nodes.isEmpty()) return PathResult.EmptyGraph

        val nodeIds = graph.nodeById.keys
        if (startId !in nodeIds || targetId !in nodeIds) return PathResult.InvalidNode

        // Buat daftar titik yang saling terhubung sekali.
        val adjacency = HashMap<String, MutableList<Pair<String, Int>>>()
        for (edge in graph.edges) {
            require(edge.weight >= 0) { "Edge weight must be non-negative" }
            adjacency.getOrPut(edge.from) { mutableListOf() }.add(edge.to to edge.weight)
            adjacency.getOrPut(edge.to) { mutableListOf() }.add(edge.from to edge.weight)
        }

        val dist = HashMap<String, Int>()
        val prev = HashMap<String, String>()
        val settled = HashSet<String>()

        for (id in nodeIds) dist[id] = Int.MAX_VALUE
        dist[startId] = 0

        // Pilih nilai minimum dengan cara O(V^2); graf demo kecil sehingga cara ini ringan.
        while (settled.size < nodeIds.size) {
            var current: String? = null
            var best = Int.MAX_VALUE
            for ((id, d) in dist) {
                if (id !in settled && d < best) {
                    best = d
                    current = id
                }
            }
            val u = current ?: break
            if (best == Int.MAX_VALUE) break // titik yang tersisa tidak dapat dicapai
            settled.add(u)
            if (u == targetId) break

            for ((v, w) in adjacency[u].orEmpty()) {
                if (v in settled) continue
                val candidate = if (best == Int.MAX_VALUE) Int.MAX_VALUE else best + w
                if (candidate < dist.getValue(v)) {
                    dist[v] = candidate
                    prev[v] = u
                }
            }
        }

        val finalDist = dist[targetId] ?: Int.MAX_VALUE
        if (finalDist == Int.MAX_VALUE) return PathResult.Unreachable

        // Susun kembali rute dengan menelusuri titik dari belakang.
        val path = ArrayDeque<String>()
        var cursor: String? = targetId
        while (cursor != null) {
            path.addFirst(cursor)
            cursor = if (cursor == startId) null else prev[cursor]
        }

        return PathResult.Success(Route(nodeIds = path.toList(), totalWeight = finalDist))
    }
}
