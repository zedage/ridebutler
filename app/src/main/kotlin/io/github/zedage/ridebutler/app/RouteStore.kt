package io.github.zedage.ridebutler.app

import io.github.zedage.ridebutler.core.Gpx
import io.github.zedage.ridebutler.core.GpxException
import io.github.zedage.ridebutler.core.Track
import java.io.File
import java.io.IOException
import java.util.Properties

/** One track of a GPX file that is open in the app. [name] is null if neither the file nor the track has one. */
class OpenRoute(val dir: File, val name: String?, val track: Track) {
    val id: String get() = dir.name
}

/** Copies of the opened GPX files, in `files/routes`. The files of the rider are never changed. */
class RouteStore(private val filesDir: File) {
    private val dir = File(filesDir, "routes")

    /** In the order they were opened. [known] ones are not read again, so that their tracks stay the same objects. */
    fun load(known: List<OpenRoute>): List<OpenRoute> = dir.listFiles().orEmpty().sortedBy { it.name }.mapNotNull { d ->
        known.find { it.id == d.name } ?: read(d)
    }

    private fun read(dir: File): OpenRoute? {
        // Written last, so without it the copy is not complete
        val file = File(dir, INFO).takeIf { it.isFile } ?: return null
        return try {
            val info = Properties().apply { file.reader().use(::load) }
            val tracks = File(dir, GPX).inputStream().use(Gpx::read)
            val track = tracks[(info.getProperty("track")?.toIntOrNull() ?: 0).coerceIn(tracks.indices)]
            val name = info.getProperty("name")
            OpenRoute(dir, if (tracks.size > 1) track.name ?: name else name ?: track.name, track)
        } catch (_: GpxException) {
            null
        } catch (_: IOException) {
            null
        }
    }

    /** Keeps a copied file. The same track of a file with the same name is replaced. Returns the ID. */
    fun add(gpx: File, name: String?, track: Int): String {
        val old = if (name == null) null else dir.listFiles().orEmpty().find { d ->
            val info = Properties().apply { File(d, INFO).takeIf { it.isFile }?.reader()?.use(::load) }
            info.getProperty("name") == name && info.getProperty("track") == track.toString()
        }
        val target = File(dir, System.currentTimeMillis().toString())
        if (!target.mkdirs() || !gpx.renameTo(File(target, GPX))) throw IOException("Cannot keep the route")
        val info = Properties().apply { setProperty("track", track.toString()) }
        if (name != null) info.setProperty("name", name)
        File(target, INFO).writer().use { info.store(it, null) }
        old?.deleteRecursively()
        return target.name
    }

    fun delete(route: OpenRoute) {
        File(route.dir, INFO).delete()
        route.dir.deleteRecursively()
    }

    /** The only route of the versions before 0.9. Returns its ID, null if there is none. */
    fun takeOver(track: Int): String? = File(filesDir, "route.gpx").takeIf { it.isFile }?.let { add(it, null, track) }

    private companion object {
        const val GPX = "route.gpx"
        const val INFO = "route.properties"
    }
}
