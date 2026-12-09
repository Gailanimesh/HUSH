package com.silentzone.places

import com.silentzone.data.places.HttpClient
import com.silentzone.data.places.HttpResponse
import com.silentzone.data.places.PlacesException
import com.silentzone.data.places.PlacesRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PlacesProvidersTest {

    private val http = object : HttpClient {
        override suspend fun get(url: String, headers: Map<String, String>): HttpResponse = error("unused")
        override suspend fun postForm(
            url: String,
            form: Map<String, String>,
            headers: Map<String, String>
        ): HttpResponse = error("unused")
    }

    /**
     * Records every URL and fails it as offline, so no response body is ever parsed (org.json is a
     * stub here) and no backoff clock is read (SystemClock is a stub too).
     */
    private class Recorder : HttpClient {
        val urls = mutableListOf<String>()
        override suspend fun get(url: String, headers: Map<String, String>): HttpResponse {
            urls += url
            throw PlacesException(PlacesException.Kind.OFFLINE)
        }
        override suspend fun postForm(
            url: String,
            form: Map<String, String>,
            headers: Map<String, String>
        ): HttpResponse {
            urls += url
            throw PlacesException(PlacesException.Kind.OFFLINE)
        }
    }

    @Test
    fun olaKeyMakesOlaPrimaryWithOsmFallback() {
        val (primary, fallback) = PlacesRepository.providersFor(
            "some-key", olaHttp = http, overpassHttp = http, photonHttp = http
        )
        assertEquals("ola", primary.id)
        assertEquals("osm", fallback?.id)
    }

    @Test
    fun blankKeyUsesOsmOnly() {
        for (key in listOf("", "   ")) {
            val (primary, fallback) = PlacesRepository.providersFor(
                key, olaHttp = http, overpassHttp = http, photonHttp = http
            )
            assertEquals("osm", primary.id)
            assertNull(fallback)
        }
    }

    @Test
    fun photonCallsGoThroughThePhotonClient() = runTest {
        for (key in listOf("", "some-key")) {
            val overpass = Recorder()
            val photon = Recorder()
            val (primary, fallback) = PlacesRepository.providersFor(
                key, olaHttp = http, overpassHttp = overpass, photonHttp = photon
            )
            val osm = fallback ?: primary
            try {
                osm.suggest("st mary", null)
                fail("expected PlacesException")
            } catch (e: PlacesException) {
                // the recorder's failure
            }
            assertEquals(1, photon.urls.size)
            assertTrue(photon.urls.single(), photon.urls.single().startsWith("https://photon.komoot.io/"))
            assertTrue(overpass.urls.isEmpty())
        }
    }
}
