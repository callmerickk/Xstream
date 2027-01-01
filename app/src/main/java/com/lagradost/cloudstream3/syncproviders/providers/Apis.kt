package com.lagradost.cloudstream3.syncproviders.providers

import com.lagradost.cloudstream3.syncproviders.SyncAPI

class SimklApi : SyncAPI() { override val name = "Simkl" }

/** Only the shapes of AniList's public answers that plugins read into. */
class AniListApi : SyncAPI() {
    override val name = "AniList"
    data class Title(val romaji: String? = null, val english: String? = null, val native: String? = null, val userPreferred: String? = null)
    data class CoverImage(val medium: String? = null, val large: String? = null, val extraLarge: String? = null, val color: String? = null)
    data class MediaTitle(val romaji: String? = null, val english: String? = null, val native: String? = null, val userPreferred: String? = null)
    data class MediaCoverImage(val extraLarge: String? = null, val large: String? = null, val medium: String? = null, val color: String? = null)
    data class LikePageInfo(val total: Int? = null, val currentPage: Int? = null, val lastPage: Int? = null, val perPage: Int? = null, val hasNextPage: Boolean? = null)
    data class SeasonNextAiringEpisode(val episode: Int? = null, val timeUntilAiring: Int? = null)
    data class RecommendedMedia(val id: Int? = null, val title: MediaTitle? = null, val coverImage: MediaCoverImage? = null)
    data class Recommendation(val mediaRecommendation: RecommendedMedia? = null)
    data class RecommendationEdge(val node: Recommendation? = null)
    data class RecommendationConnection(val edges: List<RecommendationEdge>? = null)
}
