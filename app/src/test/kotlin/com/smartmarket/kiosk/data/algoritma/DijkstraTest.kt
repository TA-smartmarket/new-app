// PENJELASAN FILE: Tes otomatis untuk memeriksa berbagai kasus pencarian rute Dijkstra pada peta.
package com.smartmarket.kiosk.data.algoritma

import com.smartmarket.kiosk.data.data_demo.DataPetaDemo
import com.smartmarket.kiosk.data.model_data.Edge
import com.smartmarket.kiosk.data.model_data.MapGraph
import com.smartmarket.kiosk.data.model_data.Node
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DijkstraTest {

    // Graf kecil khusus tes algoritma; tidak bergantung pada bentuk denah toko.
    private val demoGraph = MapGraph(
        nodes = listOf(
            Node("start", 0f, 0f, "Awal"), Node("n1", 1f, 0f, "1"),
            Node("n2", 2f, 0f, "2"), Node("n5", 3f, 0f, "5"),
            Node("n8", 4f, 0f, "8"), Node("exit", 5f, 0f, "Kasir"),
        ),
        edges = listOf(
            Edge("start", "n2", 170), Edge("n2", "n1", 200),
            Edge("n2", "n5", 200), Edge("n5", "n8", 200), Edge("n8", "exit", 200),
        ),
        shelves = emptyList(), destinations = emptyList(), startNodeId = "start",
    )

    // Rute sederhana.
    @Test
    fun `simple route from start to n2 has weight 170`() {
        val result = Dijkstra.shortestPath(demoGraph, "start", "n2")
        assertTrue(result is PathResult.Success)
        val route = (result as PathResult.Success).route
        assertEquals(listOf("start", "n2"), route.nodeIds)
        assertEquals(170, route.totalWeight)
    }

    // Rute alternatif dan bobot total terendah.
    @Test
    fun `route to kasir takes lowest weight along main corridor`() {
        // start->n2(170)->n5(200)->n8(200)->exit(200) = 770
        val result = Dijkstra.shortestPath(demoGraph, "start", "exit")
        assertTrue(result is PathResult.Success)
        val route = (result as PathResult.Success).route
        assertEquals(listOf("start", "n2", "n5", "n8", "exit"), route.nodeIds)
        assertEquals(770, route.totalWeight)
    }

    @Test
    fun `route to top rack prefers the shorter spur`() {
        // start->n2(170)->n1(200) = 370, lebih pendek daripada memutar lewat jalur lain.
        val result = Dijkstra.shortestPath(demoGraph, "start", "n1")
        assertTrue(result is PathResult.Success)
        val route = (result as PathResult.Success).route
        assertEquals(370, route.totalWeight)
        assertEquals("n1", route.nodeIds.last())
    }

    // Titik awal sama dengan tujuan.
    @Test
    fun `start equals target yields single node zero weight`() {
        val result = Dijkstra.shortestPath(demoGraph, "start", "start")
        assertTrue(result is PathResult.Success)
        val route = (result as PathResult.Success).route
        assertEquals(listOf("start"), route.nodeIds)
        assertEquals(0, route.totalWeight)
    }

    // Tujuan tidak dapat dicapai.
    @Test
    fun `disconnected graph returns unreachable`() {
        val graph = MapGraph(
            nodes = listOf(Node("a", 0f, 0f, "A"), Node("b", 1f, 1f, "B"), Node("c", 2f, 2f, "C")),
            edges = listOf(Edge("a", "b", 1)),
            shelves = emptyList(),
            destinations = emptyList(),
            startNodeId = "a",
        )
        val result = Dijkstra.shortestPath(graph, "a", "c")
        assertTrue(result is PathResult.Unreachable)
    }

    // ID titik tidak valid.
    @Test
    fun `invalid start node returns invalidNode`() {
        val result = Dijkstra.shortestPath(demoGraph, "nope", "exit")
        assertTrue(result is PathResult.InvalidNode)
    }

    @Test
    fun `invalid target node returns invalidNode`() {
        val result = Dijkstra.shortestPath(demoGraph, "start", "nope")
        assertTrue(result is PathResult.InvalidNode)
    }

    // Graf kosong.
    @Test
    fun `empty graph returns emptyGraph`() {
        val graph = MapGraph(
            nodes = emptyList(),
            edges = emptyList(),
            shelves = emptyList(),
            destinations = emptyList(),
            startNodeId = "start",
        )
        val result = Dijkstra.shortestPath(graph, "start", "exit")
        assertTrue(result is PathResult.EmptyGraph)
    }

    // Bobot sisi negatif ditolak.
    @Test(expected = IllegalArgumentException::class)
    fun `negative edge weight is rejected`() {
        val graph = MapGraph(
            nodes = listOf(Node("a", 0f, 0f, "A"), Node("b", 1f, 1f, "B")),
            edges = listOf(Edge("a", "b", -1)),
            shelves = emptyList(),
            destinations = emptyList(),
            startNodeId = "a",
        )
        Dijkstra.shortestPath(graph, "a", "b")
    }

    // Kelengkapan graf demo.
    @Test
    fun `every destination in demo map has a reachable route`() {
        val graph = DataPetaDemo.graph
        for (dest in graph.destinations) {
            val result = Dijkstra.shortestPath(graph, graph.startNodeId, dest.nodeId)
            assertTrue("destination ${dest.id} should be reachable", result is PathResult.Success)
        }
    }
}
