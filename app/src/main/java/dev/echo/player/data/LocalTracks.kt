package dev.echo.player.data

import java.security.MessageDigest

/**
 * Tracks that are files on this device rather than YouTube videos. They are told apart by their
 * id, so everything that asks YouTube about a track, or sends tracks to the account, knows to
 * leave them out: another device doesn't have the file.
 */
object LocalTracks {
    private const val PREFIX = "file-"
    private const val HEX = 24

    /** YouTube's ids are 11 characters long, so the two can't be mixed up. */
    fun isLocal(id: String): Boolean = id.length == PREFIX.length + HEX && id.startsWith(PREFIX)

    /** The id of the file known by [key] (its place on the device): the same at every scan. */
    fun id(key: String): String = PREFIX + MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
        .joinToString("") { "%02x".format(it) }.take(HEX)

    /** What to call a file: its tags, or else its name, usually "Artist - Title" or "01. Title". */
    fun name(fileName: String, title: String?, artist: String?): Pair<String, String> {
        val tagged = title?.trim().orEmpty()
        val by = artist?.trim().orEmpty().takeUnless { it.equals("<unknown>", ignoreCase = true) }.orEmpty()
        if (tagged.isNotEmpty() && by.isNotEmpty()) return tagged to by
        val bare = fileName.substringBeforeLast('.').replace('_', ' ').replace(number, "").trim().ifEmpty { fileName }
        // Android gives the file's own name for a title when there's no tag.
        val text = if (tagged.isEmpty() || tagged == fileName.substringBeforeLast('.')) bare else tagged
        if (by.isNotEmpty()) return text to by
        val parts = text.split(dash, limit = 2)
        return if (parts.size == 2 && parts.all { it.isNotBlank() }) parts[1].trim() to parts[0].trim() else text to ""
    }

    private val number = Regex("^\\d{1,3}\\s*[.)-]\\s+")
    private val dash = Regex("\\s+[-\u2013\u2014]\\s+")
}

/** The library as the account may have it: without files that are only on this device. */
fun LibraryDoc.withoutLocal(): LibraryDoc {
    fun local(id: String) = LocalTracks.isLocal(id)
    return copy(
        favorites = favorites.filterNot { local(it.id) },
        playlists = playlists.map { p -> if (p.tracks.any { local(it.id) }) p.copy(tracks = p.tracks.filterNot { local(it.id) }) else p },
        marks = marks.copy(
            favoriteAddedAt = marks.favoriteAddedAt.filterKeys { !local(it) },
            removedFavorites = marks.removedFavorites.filterKeys { !local(it) },
        ),
    )
}

/** This library, merged with the account's, with the files of [mine] back where they were in it. */
fun LibraryDoc.withLocalOf(mine: LibraryDoc): LibraryDoc {
    fun local(id: String) = LocalTracks.isLocal(id)
    val before = mine.playlists.associateBy { it.id }
    return copy(
        favorites = weave(favorites, mine.favorites),
        playlists = playlists.map { p -> before[p.id]?.let { p.copy(tracks = weave(p.tracks, it.tracks)) } ?: p },
        marks = marks.copy(
            favoriteAddedAt = marks.favoriteAddedAt + mine.marks.favoriteAddedAt.filterKeys(::local),
            removedFavorites = marks.removedFavorites + mine.marks.removedFavorites.filterKeys(::local),
        ),
    )
}

/** [list] with the files of [old] put after the same tracks they followed there. */
private fun weave(list: List<Track>, old: List<Track>): List<Track> {
    if (old.none { LocalTracks.isLocal(it.id) }) return list
    val out = list.toMutableList()
    for ((i, track) in old.withIndex()) {
        if (!LocalTracks.isLocal(track.id)) continue
        val after = (i - 1 downTo 0).firstNotNullOfOrNull { j -> out.indexOfFirst { it.id == old[j].id }.takeIf { it >= 0 } }
        out.add((after ?: -1) + 1, track)
    }
    return out
}

/**
 * Music like a given track, for the wave and the mixes. For a file on this device, that's music
 * like the same song on YouTube; an empty list if it isn't found there.
 */
class MixesOfAnyTrack(
    private val local: (id: String) -> Track?,
    private val search: (String) -> List<Track> = { YouTube.search(it).tracks },
    private val mix: (String) -> List<Track> = YouTube::mix,
) : (String) -> List<Track> {
    private val found = java.util.concurrent.ConcurrentHashMap<String, String>()

    override fun invoke(id: String): List<Track> {
        if (!LocalTracks.isLocal(id)) return mix(id)
        val same = found[id] ?: run {
            val track = local(id) ?: return emptyList()
            val match = search("${track.artist} ${track.title}".trim()).firstOrNull { isSame(track, it) } ?: return emptyList()
            match.id.also { found[id] = it }
        }
        return mix(same)
    }

    private fun isSame(file: Track, video: Track): Boolean {
        val a = words(file.title)
        val b = words(video.title)
        if (a.isEmpty() || b.isEmpty() || !(b.containsAll(a) || a.containsAll(b))) return false
        val by = words(file.artist)
        return by.isEmpty() || by.any { it in words(video.artist) || it in b }
    }

    private fun words(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toSet()
}
