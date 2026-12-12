// Memeriksa kontrak API posisi tanpa perangkat UWB atau jaringan eksternal.
package com.smartmarket.kiosk.data.uwb

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class UwbNavigationContractTest {
    private val map = """{"width_m":6.0,"height_m":9.0,"frame_id":"smart_market_map","origin_x_m":0,"origin_y_m":0}"""
    private fun position(timestamp: Long, frame: String = "smart_market_map", x: Double = 2.0) =
        """{"timestamp_ms":$timestamp,"frame_id":"$frame","valid":true,"quality":0.8,"position":{"x_m":$x,"y_m":3.0}}"""
    private fun json(body: String) = MockResponse().setResponseCode(200).setBody(body)

    @Test fun serverOnlineWithoutTagIsNotDisconnected() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(json(map))
            server.enqueue(MockResponse().setResponseCode(404))
            val repo = KoneksiPosisiUwb(server.url("/").toString())
            repo.pollOnce()
            assertTrue(repo.state.value.connected)
            assertFalse(repo.state.value.tagOnline)
            assertNull(repo.state.value.x)
            assertEquals(6f, repo.state.value.roomWidthM, 0f)
            assertEquals(9f, repo.state.value.roomHeightM, 0f)
            assertEquals("/api/v1/navigation/map", server.takeRequest().path)
            assertEquals("/api/v1/navigation/position", server.takeRequest().path)
        }
    }

    @Test fun repeatedTimestampBecomesStale() = runBlocking {
        MockWebServer().use { server ->
            repeat(2) { server.enqueue(json(map)); server.enqueue(json(position(42))) }
            var clock = 1000L
            val repo = KoneksiPosisiUwb(server.url("/").toString(), staleAfterMs = 3000)
            repo.elapsedRealtime = { clock }
            repo.pollOnce()
            assertTrue(repo.state.value.tagOnline)
            assertEquals(2f, repo.state.value.x!!, 0f)
            clock += 3001
            repo.pollOnce()
            assertFalse(repo.state.value.tagOnline)
            assertTrue(repo.state.value.stale)
            assertNull(repo.state.value.x)
        }
    }

    @Test fun mismatchedFrameAndOutOfBoundsPositionAreNotDisplayed() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(json(map)); server.enqueue(json(position(1, frame = "other-map")))
            server.enqueue(json(map)); server.enqueue(json(position(2, x = 7.0)))
            val repo = KoneksiPosisiUwb(server.url("/").toString())
            repo.elapsedRealtime = { 1000L }
            repeat(2) {
                repo.pollOnce()
                assertTrue(repo.state.value.connected)
                assertFalse(repo.state.value.tagOnline)
                assertNull(repo.state.value.x)
            }
        }
    }

    @Test fun positionServerFailureIsNotShownAsOnline() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(json(map)); server.enqueue(MockResponse().setResponseCode(503))
            val repo = KoneksiPosisiUwb(server.url("/").toString())
            repo.pollOnce()
            assertFalse(repo.state.value.connected)
            assertNull(repo.state.value.x)
        }
    }

    @Test fun pausingHidesPreviouslyLivePosition() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(json(map)); server.enqueue(json(position(43)))
            val repo = KoneksiPosisiUwb(server.url("/").toString())
            repo.elapsedRealtime = { 1000L }
            repo.pollOnce()
            assertTrue(repo.state.value.tagOnline)
            repo.pause()
            assertFalse(repo.state.value.connected)
            assertFalse(repo.state.value.tagOnline)
            assertTrue(repo.state.value.stale)
            assertNull(repo.state.value.x)
        }
    }

    @Test fun mapOriginIsPreservedAndUsedForBounds() = runBlocking {
        MockWebServer().use { server ->
            val shiftedMap = """{"width_m":6,"height_m":9,"frame_id":"smart_market_map","origin_x_m":10,"origin_y_m":20}"""
            val shiftedPosition = """{"timestamp_ms":44,"frame_id":"smart_market_map","valid":true,"position":{"x_m":12,"y_m":23}}"""
            server.enqueue(json(shiftedMap)); server.enqueue(json(shiftedPosition))
            val repo = KoneksiPosisiUwb(server.url("/").toString())
            repo.elapsedRealtime = { 1000L }
            repo.pollOnce()
            assertTrue(repo.state.value.tagOnline)
            assertEquals(10f, repo.state.value.roomOriginXM, 0f)
            assertEquals(20f, repo.state.value.roomOriginYM, 0f)
        }
    }

    @Test fun impossibleMapDimensionsAreRejected() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(json("""{"width_m":1e38,"height_m":9,"frame_id":"smart_market_map"}"""))
            server.enqueue(json(position(1)))
            val repo = KoneksiPosisiUwb(server.url("/").toString())
            repo.pollOnce()
            assertFalse(repo.state.value.connected)
            assertNull(repo.state.value.x)
        }
    }
}
