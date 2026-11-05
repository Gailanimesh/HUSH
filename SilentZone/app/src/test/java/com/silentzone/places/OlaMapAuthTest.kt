package com.silentzone.places

import com.silentzone.ui.map.OlaMapAuth.withOlaKey
import org.junit.Assert.assertEquals
import org.junit.Test

class OlaMapAuthTest {

    @Test
    fun appendsKeyWithQuestionMarkOrAmpersand() {
        assertEquals(
            "https://api.olamaps.io/tiles/vector/v1/data/planet.json?api_key=K",
            withOlaKey("https://api.olamaps.io/tiles/vector/v1/data/planet.json", "K")
        )
        assertEquals(
            "https://api.olamaps.io/tiles/raster/v1/mosaicjson/tiles/WebMercatorQuad/14/11723/7596@1x.png" +
                "?buffer=1&rescale=20%2C115&url=%2Ftmp%2Fmosaic.json&api_key=K",
            withOlaKey(
                "https://api.olamaps.io/tiles/raster/v1/mosaicjson/tiles/WebMercatorQuad/14/11723/7596@1x.png" +
                    "?buffer=1&rescale=20%2C115&url=%2Ftmp%2Fmosaic.json",
                "K"
            )
        )
        assertEquals(
            "https://api.olamaps.io/tiles/vector/v1/fonts/Noto%20Sans%20Regular/0-255.pbf?api_key=K",
            withOlaKey("https://api.olamaps.io/tiles/vector/v1/fonts/Noto%20Sans%20Regular/0-255.pbf", "K")
        )
    }

    @Test
    fun leavesOtherHostsAndKeyedUrlsUnchanged() {
        listOf(
            "https://tiles.openfreemap.org/styles/liberty",
            "https://api.olamaps.io.example.com/tiles/x.pbf",
            "https://example.com/?next=https://api.olamaps.io/x",
            // Never attach the key to a cleartext request.
            "http://api.olamaps.io/tiles/vector/v1/data/planet.json",
            "https://api.olamaps.io/tiles/vector/v1/styles/default-light-standard/style.json?api_key=OTHER",
            "not a url"
        ).forEach { assertEquals(it, withOlaKey(it, "K")) }
    }

    @Test
    fun blankKeyChangesNothing() {
        val url = "https://api.olamaps.io/tiles/vector/v1/data/planet.json"
        assertEquals(url, withOlaKey(url, ""))
        assertEquals(url, withOlaKey(url, "  "))
    }
}
