package com.lagradost.cloudstream3.syncproviders

import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.syncproviders.providers.AniListApi
import com.lagradost.cloudstream3.syncproviders.providers.SimklApi
import com.lagradost.cloudstream3.utils.UiText

// Our own empty stand-ins: Xstream has no CloudStream accounts, so a plugin always finds "not signed in" and no lists.

enum class SyncIdName { Anilist, MyAnimeList, Kitsu, Trakt, Imdb, Simkl, LocalList }

open class AuthUser(val name: String? = null, val id: Int = 0, val profilePicture: String? = null)

abstract class SyncAPI {
    open val name: String = ""
    open val idPrefix: String = ""
    data class LibraryList(val name: UiText, val items: List<SearchResponse>)
    data class LibraryMetadata(val allLibraryLists: List<LibraryList>)
}

class SyncRepo(private val api: SyncAPI?) {
    fun authUser(): AuthUser? = null
    suspend fun library(): Result<SyncAPI.LibraryMetadata?> = Result.success(null)
}

class AccountManager {
    companion object {
        val simklApi = SimklApi()
        val aniListApi = AniListApi()
    }
}
