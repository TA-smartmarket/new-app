// PENJELASAN FILE: Menjelaskan bentuk data peta seperti titik, jalur, rak, tujuan, dan rute.
package com.smartmarket.kiosk.data.model_data

/** Model graf navigasi; denah demo memakai sentimeter dan tampilan memetakannya ke kanvas. */
data class Node(
    val id: String,
    val x: Float,
    val y: Float,
    val label: String,
)

/** Hubungan dua arah berbobot antara dua titik. Bobot harus tidak negatif. */
data class Edge(
    val from: String,
    val to: String,
    val weight: Int,
)

/** Rak berbentuk persegi panjang pada denah, memakai koordinat logis. */
data class Shelf(
    val id: String,
    val label: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/** Tujuan yang dapat dipilih dan terkait dengan titik graf serta, bila ada, rak. */
data class Destination(
    val id: String,
    val label: String,
    val nodeId: String,
    val shelfId: String? = null,
)

/** Denah demo yang tidak diubah setelah dibuat; denah didefinisikan sebagai data. */
data class MapGraph(
    val nodes: List<Node>,
    val edges: List<Edge>,
    val shelves: List<Shelf>,
    val destinations: List<Destination>,
    val startNodeId: String,
) {
    val nodeById: Map<String, Node> = nodes.associateBy { it.id }
    val destinationById: Map<String, Destination> = destinations.associateBy { it.id }
    val shelfById: Map<String, Shelf> = shelves.associateBy { it.id }
}

/** Hasil jalur terpendek. */
data class Route(
    val nodeIds: List<String>,
    val totalWeight: Int,
) {
    val isEmpty: Boolean get() = nodeIds.isEmpty()
}
