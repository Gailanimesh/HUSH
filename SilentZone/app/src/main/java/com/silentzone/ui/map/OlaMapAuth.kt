package com.silentzone.ui.map

import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.Dispatcher
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.maplibre.android.module.http.HttpRequestUtil

/**
 * Ola's style.json and tilejsons point at tiles, sprites and glyphs without the key, and Ola
 * answers those with 401 (checked live). MapLibre's HTTP client therefore adds `api_key` to every
 * https request for api.olamaps.io that lacks one. Rewritten URLs are never logged.
 */
object OlaMapAuth {
    private const val OLA_HOST = "api.olamaps.io"
    private const val KEY_PARAM = "api_key"
    private val installed = AtomicBoolean(false)

    /** Installs the key-adding client once; does nothing without a key. */
    fun install(key: String) {
        if (key.isBlank() || !installed.compareAndSet(false, true)) return
        // Style URLs carry the key; keep MapLibre from printing request URLs when a load fails.
        HttpRequestUtil.setPrintRequestUrlOnFailure(false)
        val client = OkHttpClient.Builder()
            // Same per-host limit as MapLibre's own client; tiles all come from one host.
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 20 })
            .addInterceptor { chain ->
                val request = chain.request()
                val url = request.url.toString()
                val keyed = withOlaKey(url, key)
                val response = chain.proceed(if (keyed == url) request else request.newBuilder().url(keyed).build())
                val cached = withTileJsonCaching(request.url, response.headers)
                if (cached == response.headers) response else response.newBuilder().headers(cached).build()
            }
            .build()
        HttpRequestUtil.setOkHttpClient(client)
    }

    /** [url] with `api_key=[key]` appended when it is an https Ola URL without a key; else unchanged. */
    internal fun withOlaKey(url: String, key: String): String {
        if (key.isBlank()) return url
        val parsed = url.toHttpUrlOrNull() ?: return url
        if (!parsed.isHttps || parsed.host != OLA_HOST || parsed.queryParameter(KEY_PARAM) != null) return url
        return parsed.newBuilder().addQueryParameter(KEY_PARAM, key).build().toString()
    }

    /**
     * Ola serves its TileJSON (the `.json` files under `/tiles/vector/v1/data/`) already expired (`max-age=0, no-cache`,
     * `Expires` equal to `Date`), so MapLibre treats the source as stale on arrival and refetches it
     * every ~2 s while the map is open. For that resource only, [headers] gets `Cache-Control:
     * max-age=3600` with `Expires` and `Pragma` removed; `ETag` and the rest are kept. Everything else
     * (style.json, tiles, sprites, glyphs, other hosts) is returned unchanged.
     */
    internal fun withTileJsonCaching(url: HttpUrl, headers: Headers): Headers {
        val path = url.encodedPath
        if (!url.isHttps || url.host != OLA_HOST ||
            !path.startsWith("/tiles/vector/v1/data/") || !path.endsWith(".json")
        ) return headers
        return headers.newBuilder()
            .removeAll("Cache-Control")
            .removeAll("Expires")
            .removeAll("Pragma")
            .add("Cache-Control", "max-age=3600")
            .build()
    }
}
