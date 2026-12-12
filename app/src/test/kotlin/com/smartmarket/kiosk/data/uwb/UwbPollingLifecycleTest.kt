package com.smartmarket.kiosk.data.uwb

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class UwbPollingLifecycleTest {
    @Test fun pauseCancelsSocketAndStartRestartsWithoutDuplicatePollers() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val cancelled = CompletableDeferred<Unit>()
            val client = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS)
                .eventListener(object : EventListener() {
                    override fun canceled(call: Call) { cancelled.complete(Unit) }
                }).build()
            val repository = KoneksiPosisiUwb(server.url("/").toString(), client = client)
            try {
                repository.start()
                repository.start()
                assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                assertEquals(1, server.requestCount)
                repository.pause()
                withTimeout(3_000) { cancelled.await() }
                assertNull(repository.state.value.error)
                repository.start()
                assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                assertEquals(2, server.requestCount)
            } finally {
                repository.stop()
                client.connectionPool.evictAll()
                client.dispatcher.executorService.shutdown()
            }
        }
    }

    @Test fun cancellingPollDoesNotPublishDisconnectedError() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val repository = KoneksiPosisiUwb(server.url("/").toString())
            val job = launch(kotlinx.coroutines.Dispatchers.IO) { repository.pollOnce() }
            try {
                assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
                job.cancelAndJoin()
                assertEquals(UwbState(), repository.state.value)
            } finally {
                job.cancelAndJoin()
                repository.stop()
            }
        }
    }
}
