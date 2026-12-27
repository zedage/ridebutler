package io.github.zedage.routecompanion.app

import io.github.zedage.routecompanion.core.MapTiles
import java.io.File
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * Hands the tiles of all regions to MapLibre as one map. With one source per region, everything that
 * neighbours share would be drawn again for each of them, up to seven times when zoomed out.
 *
 * MapLibre asks for tiles by HTTP only. The requests end here and never reach the network,
 * for which the app has no permission.
 */
object MapSource {
    private class Current(val files: List<File>, val url: String, val tiles: MapTiles)

    @Volatile
    private var current: Current? = null

    val client = OkHttpClient.Builder()
        .dispatcher(Dispatcher().apply { maxRequests = THREADS; maxRequestsPerHost = THREADS })
        .addInterceptor(::answer)
        .build()

    /** Address of the tiles in these files. Other files have another address, so that nothing old is shown. */
    @Synchronized
    fun open(files: List<File>): String {
        current?.takeIf { it.files == files }?.let { return it.url }
        val old = current
        val url = "http://map.invalid/${System.nanoTime()}"
        current = Current(files, url, MapTiles(files))
        old?.tiles?.close()
        return url
    }

    private fun answer(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        val at = url.pathSegments.drop(1).mapNotNull { it.toIntOrNull() }
        val map = current?.takeIf { url.toString().startsWith("${it.url}/") }
        val tile = try {
            if (map != null && at.size == 3) map.tiles.tile(at[0], at[1], at[2]) else null
        } catch (_: Exception) {
            null // Damaged file: a gap in the map. OkHttp would end the app for anything but an IOException.
        }
        return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(if (tile == null) 204 else 200).message("OK").body((tile ?: ByteArray(0)).toResponseBody()).build()
    }

    private const val THREADS = 6
}
