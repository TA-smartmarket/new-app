// PENJELASAN FILE: Denah simulasi 9 × 6 meter, mengikuti denah app-SM.
package com.smartmarket.kiosk.data.data_demo

import com.smartmarket.kiosk.data.model_data.Destination
import com.smartmarket.kiosk.data.model_data.Edge
import com.smartmarket.kiosk.data.model_data.MapGraph
import com.smartmarket.kiosk.data.model_data.Node
import com.smartmarket.kiosk.data.model_data.Shelf

object DataPetaDemo {
    // Koordinat denah dalam sentimeter; sumbu Y pada layar mengarah ke bawah.
    val nodes = listOf(
        Node("1", 90f, 480f, "Entrance"), Node("2", 330f, 480f, "Potato chips"),
        Node("3", 570f, 480f, "Biscuits"), Node("4", 810f, 480f, "Cashier"),
        Node("5", 90f, 300f, "Junction 1"), Node("6", 330f, 300f, "Junction 2"),
        Node("7", 570f, 300f, "Junction 3"), Node("8", 810f, 300f, "Junction 4"),
        Node("9", 90f, 120f, "Instant food"), Node("10", 330f, 120f, "Dairy products"),
        Node("11", 569.3317f, 120f, "Bakery products"), Node("12", 810f, 120f, "Aisle point 12"),
    )

    // Hubungan titik dan jarak mengikuti graph.json; bobot memakai sentimeter.
    val edges = listOf(
        Edge("1", "2", 240), Edge("1", "5", 180), Edge("2", "3", 240),
        Edge("2", "6", 180), Edge("3", "4", 240), Edge("3", "7", 180),
        Edge("4", "8", 180), Edge("5", "9", 180), Edge("6", "10", 180),
        Edge("7", "11", 180), Edge("8", "12", 180), Edge("9", "10", 240),
        Edge("10", "11", 239), Edge("11", "12", 241),
    )

    // Tiga rak mengikuti ukuran, posisi, dan rotasi denah app-SM.
    val shelves = listOf(
        Shelf("rak1", "Shelf 1", 635f, 150f, 735f, 450f),
        Shelf("rak2", "Shelf 2", 165f, 140f, 265f, 440f),
        Shelf("rak3", "Shelf 3", 400f, 150f, 500f, 450f),
    )
    // Lokasi produk hanya pemetaan contoh untuk menjaga alur produk tetap bisa dicoba.
    val destinations = listOf(
        Destination("d_makanan", "Instant food", "9", "rak2"),
        Destination("d_minuman", "Beverages", "10", "rak3"),
        Destination("d_snack", "Snack", "2", "rak2"),
        Destination("d_beras", "Rice & essentials", "11", "rak1"),
        Destination("d_kasir", "Cashier", "4", null),
    )
    val graph = MapGraph(nodes, edges, shelves, destinations, startNodeId = "1")
}
