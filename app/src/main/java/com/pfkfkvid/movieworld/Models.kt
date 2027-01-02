package com.pfkfkvid.movieworld

data class DownloadOption(
    val quality: String,
    val resolution: String,
    val sizeLabel: String,
    val url: String?,
    val episodeLabel: String? = null
)

enum class MediaType(val api: String) { MOVIE("movie"), TV("tv") }

enum class TypeFilter(val label: String) { ALL("All"), MOVIES("Movies"), DRAMAS("Drama Serials") }

enum class LangFilter(val label: String, val code: String) { ENGLISH("English", "en"), URDU("Urdu", "ur") }

data class Movie(
    val id: Int,
    val title: String,
    val overview: String,
    val poster: String,
    val year: String,
    val rating: Double = 0.0,
    val isLegalSample: Boolean = false,
    val licenseNote: String? = null,
    val downloadOptions: List<DownloadOption> = emptyList(),
    val mediaType: MediaType = MediaType.MOVIE,
    val language: String = "en",
    val copyUrl: String? = null
) {
    val key: String
        get() = "${mediaType.api}_$id"

    val hasDownloadableFile: Boolean
        get() = downloadOptions.any { !it.url.isNullOrBlank() }
}

enum class HomeTab(val label: String) {
    TRENDING("Trending"),
    POPULAR("Popular"),
    LEGAL("Free Movies"),
    DRAMAS("Dramas")
}

sealed interface FetchResult {
    data class Success(val movies: List<Movie>, val suggestion: String? = null) : FetchResult
    data object MissingToken : FetchResult
    data object InvalidToken : FetchResult
    data class HttpError(val code: Int, val message: String) : FetchResult
    data class NetworkError(val message: String) : FetchResult
}

/**
 * Verified Creative Commons / open-license films hosted by W3C and Internet Archive.
 * Used to demonstrate real Android DownloadManager downloads legally.
 */
object LegalMoviesCatalog {
    val movies: List<Movie> = listOf(
        Movie(
            id = -1001,
            title = "Sintel",
            overview = "A lonely young woman searches across treacherous lands for a baby dragon she befriended. Open movie by Blender Foundation (CC BY 3.0).",
            poster = "https://media.w3.org/2010/05/sintel/poster.png",
            year = "2010",
            rating = 7.5,
            isLegalSample = true,
            licenseNote = "Creative Commons CC BY 3.0 • Blender Foundation",
            downloadOptions = listOf(
                DownloadOption(
                    quality = "480p",
                    resolution = "480p Trailer",
                    sizeLabel = "4.2 MB",
                    url = "https://media.w3.org/2010/05/sintel/trailer.mp4"
                ),
                DownloadOption(
                    quality = "720p",
                    resolution = "720p Trailer",
                    sizeLabel = "13.9 MB",
                    url = "https://media.w3.org/2010/05/sintel/trailer_hd.mp4"
                ),
                DownloadOption(
                    quality = "1080p",
                    resolution = "Full Film MP4",
                    sizeLabel = "100.5 MB",
                    url = "https://archive.org/download/Sintel/sintel-2048-surround_512kb.mp4"
                )
            )
        ),
        Movie(
            id = -1002,
            title = "Big Buck Bunny",
            overview = "A giant, gentle rabbit faces off against three mischievous rodents in this beloved open-source animated short by Blender Foundation (CC BY 3.0).",
            poster = "https://media.w3.org/2010/05/bunny/poster.png",
            year = "2008",
            rating = 6.5,
            isLegalSample = true,
            licenseNote = "Creative Commons CC BY 3.0 • Blender Foundation",
            downloadOptions = listOf(
                DownloadOption(
                    quality = "480p",
                    resolution = "480p Trailer",
                    sizeLabel = "10.5 MB",
                    url = "https://media.w3.org/2010/05/bunny/trailer.mp4"
                ),
                DownloadOption(
                    quality = "720p",
                    resolution = "720p Full Film",
                    sizeLabel = "59.0 MB",
                    url = "https://archive.org/download/BigBuckBunny_124/Content/big_buck_bunny_720p_surround.mp4"
                ),
                DownloadOption(
                    quality = "1080p",
                    resolution = "1080p Full Film",
                    sizeLabel = "237.7 MB",
                    url = "https://media.w3.org/2010/05/bunny/movie.mp4"
                )
            )
        ),
        Movie(
            id = -1003,
            title = "Elephants Dream",
            overview = "Two friends journey inside a surreal, colossal mechanical world in the world's first open-source animated film by Blender Foundation (CC BY 2.5).",
            poster = "https://archive.org/services/img/ElephantsDream",
            year = "2006",
            rating = 6.0,
            isLegalSample = true,
            licenseNote = "Creative Commons CC BY 2.5 • Blender Foundation",
            downloadOptions = listOf(
                DownloadOption(
                    quality = "480p",
                    resolution = "480p Full Film",
                    sizeLabel = "44.9 MB",
                    url = "https://archive.org/download/ElephantsDream/ed_1024_512kb.mp4"
                ),
                DownloadOption(
                    quality = "720p",
                    resolution = "720p Full Film",
                    sizeLabel = "45.1 MB",
                    url = "https://archive.org/download/ElephantsDream/ed_hd_512kb.mp4"
                ),
                DownloadOption(
                    quality = "1080p",
                    resolution = "1080p",
                    sizeLabel = "Unavailable",
                    url = null
                )
            )
        )
    )

    fun findMatch(id: Int, title: String, year: String): Movie? {
        val normalized = title.trim().lowercase()
        return movies.firstOrNull { it.id == id || (it.title.lowercase() == normalized && it.year == year) }
    }
}

fun languageLabel(code: String): String = when (code) {
    "ur" -> "Urdu (Urdu Language)"
    "dual" -> "Urdu + English (Dual Audio)"
    "en" -> "English"
    "none" -> "No dialogue"
    else -> "Language not set"
}
