package com.silentzone.places

import com.silentzone.data.places.HttpClient
import com.silentzone.data.places.HttpResponse
import com.silentzone.data.places.PlacesRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun olaKeyMakesOlaPrimaryWithOsmFallback() {
        val (primary, fallback) = PlacesRepository.providersFor("some-key", olaHttp = http, osmHttp = http)
        assertEquals("ola", primary.id)
        assertEquals("osm", fallback?.id)
    }

    @Test
    fun blankKeyUsesOsmOnly() {
        for (key in listOf("", "   ")) {
            val (primary, fallback) = PlacesRepository.providersFor(key, olaHttp = http, osmHttp = http)
            assertEquals("osm", primary.id)
            assertNull(fallback)
        }
    }
}
