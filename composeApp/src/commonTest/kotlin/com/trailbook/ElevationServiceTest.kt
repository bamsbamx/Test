package com.trailbook

import com.trailbook.core.elevation.ElevationService
import com.trailbook.core.geo.GeoPoint
import com.trailbook.core.net.HttpResponse
import com.trailbook.core.net.HttpTransport
import com.trailbook.helpers.FakeTransport
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class ElevationServiceTest {

    private fun points(count: Int): List<GeoPoint> =
        (0 until count).map { GeoPoint(47.0 + it * 0.001, 8.0 + it * 0.001) }

    private fun elevationTransport(): FakeTransport = FakeTransport { request ->
        val count = request.url.substringAfter("latitude=").split("|").size
        val values = (0 until count).joinToString(",") { "100.5" }
        HttpResponse(200, """{"elevation":[$values]}""".encodeToByteArray())
    }

    @Test
    fun singlePointRequest() = runTest {
        val transport = elevationTransport()
        val service = ElevationService(transport)
        assertEquals(100.5, service.elevationAt(GeoPoint(47.0, 8.0)))
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun largeRequestsAreChunkedWithoutTruncation() = runTest {
        val transport = elevationTransport()
        val service = ElevationService(transport)
        val input = points(120)
        val result = service.elevationFor(input)
        assertEquals(120, result.size)
        assertTrue(result.all { it == 100.5 })
        assertEquals(3, transport.requests.size)
        val lastQuery = transport.requests.last().url.substringAfter("latitude=")
        assertTrue(lastQuery.contains("${input.last().latitude},${input.last().longitude}"))
        for (request in transport.requests) {
            assertTrue(request.url.length < 1200, "URL too long: ${request.url.length}")
        }
    }

    @Test
    fun emptyInputMakesNoRequests() = runTest {
        val transport = elevationTransport()
        val service = ElevationService(transport)
        assertEquals(emptyList(), service.elevationFor(emptyList()))
        assertEquals(0, transport.requests.size)
    }

    @Test
    fun httpErrorThrows() = runTest {
        val service = ElevationService(FakeTransport.json(400, """{"error":true}"""))
        try {
            service.elevationFor(points(1))
            fail("Expected HttpException")
        } catch (e: HttpTransport.HttpException) {
            assertEquals(400, e.status)
        }
    }

    @Test
    fun missingElevationsYieldNulls() = runTest {
        val service = ElevationService(FakeTransport.json(200, """{"elevation":[]}"""))
        val result = service.elevationFor(points(3))
        assertEquals(3, result.size)
        assertTrue(result.all { it == null })
    }
}
