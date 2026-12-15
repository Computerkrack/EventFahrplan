package nerd.tuxmobil.fahrplan.congress.sync

import android.content.Context
import info.metadude.android.eventfahrplan.database.models.Favorite
import info.metadude.android.eventfahrplan.database.repositories.FavoritesDatabaseRepository
import nerd.tuxmobil.fahrplan.congress.repositories.AppRepository
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.TimeUnit

internal class NextcloudFavoritesSynchronizer(
    private val context: Context,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
) {

    fun testConnection(config: NextcloudSyncConfig) {
        val credentials = config.validateAndCreateCredentials()
        val request = Request.Builder()
            .url(credentials.userFolderUrl)
            .header("Authorization", credentials.authorization)
            .header("Depth", "0")
            .method("PROPFIND", "".toRequestBody())
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code != 207 && !response.isSuccessful) {
                throw IOException("Nextcloud connection failed (HTTP ${response.code}).")
            }
        }
    }

    fun sync(config: NextcloudSyncConfig) {
        require(config.enabled) { "Enable Nextcloud sync in settings first." }
        val credentials = config.validateAndCreateCredentials()
        createSyncCollectionIfNeeded(credentials)

        repeat(MAX_CONFLICT_RETRIES) {
            val remote = readRemote(credentials)
            val local = FavoritesDatabaseRepository.get(context).query()
            val merged = mergeFavorites(local, remote.favorites)

            if (remote.favorites.associateBy(Favorite::sessionId) ==
                merged.associateBy(Favorite::sessionId)
            ) {
                applyLocalFavorites(merged)
                return
            }

            if (merged.isEmpty() && remote.etag == null) return

            val requestBody = encodeDocument(merged).toRequestBody(JSON_MEDIA_TYPE)
            val requestBuilder = Request.Builder()
                .url(credentials.favoritesUrl)
                .header("Authorization", credentials.authorization)
                .put(requestBody)
            if (remote.etag == null) {
                requestBuilder.header("If-None-Match", "*")
            } else {
                requestBuilder.header("If-Match", remote.etag)
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                when {
                    response.code == HTTP_PRECONDITION_FAILED -> return@repeat
                    response.isSuccessful -> {
                        applyLocalFavorites(merged)
                        return
                    }
                    else -> throw IOException("Nextcloud sync failed (HTTP ${response.code}).")
                }
            }
        }

        throw IOException("Nextcloud sync could not merge concurrent updates. Please retry.")
    }

    private fun createSyncCollectionIfNeeded(credentials: WebDavCredentials) {
        val request = Request.Builder()
            .url(credentials.collectionUrl)
            .header("Authorization", credentials.authorization)
            .method("MKCOL", null)
            .build()
        client.newCall(request).execute().use { response ->
            if (response.isSuccessful || response.code == HTTP_METHOD_NOT_ALLOWED) return
            throw IOException("Could not create the Nextcloud sync folder (HTTP ${response.code}).")
        }
    }

    private fun readRemote(credentials: WebDavCredentials): RemoteDocument {
        val request = Request.Builder()
            .url(credentials.favoritesUrl)
            .header("Authorization", credentials.authorization)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == HTTP_NOT_FOUND) return RemoteDocument(emptyList(), null)
            if (!response.isSuccessful) {
                throw IOException("Could not read the Nextcloud sync file (HTTP ${response.code}).")
            }
            val body = response.body?.string()
                ?: throw IOException("Nextcloud returned an empty sync file.")
            val etag = response.header("ETag")
                ?: throw IOException("Nextcloud did not provide an ETag for safe sync.")
            return RemoteDocument(decodeDocument(body), etag)
        }
    }

    private fun applyLocalFavorites(favorites: List<Favorite>) {
        AppRepository.applySyncedFavorites(favorites)
        val current = FavoritesDatabaseRepository.get(context).query()
        if (mergeFavorites(current, favorites) != favorites) {
            FavoriteSyncScheduler.scheduleAfterFavoriteChange(context)
        }
    }

    private fun encodeDocument(favorites: List<Favorite>): String {
        val entries = JSONArray()
        favorites.sortedBy(Favorite::sessionId).forEach { favorite ->
            entries.put(
                JSONObject()
                    .put(SESSION_ID_KEY, favorite.sessionId)
                    .put(IS_FAVORITE_KEY, favorite.isFavorite)
                    .put(UPDATED_AT_KEY, favorite.updatedAt),
            )
        }
        return JSONObject()
            .put(VERSION_KEY, DOCUMENT_VERSION)
            .put(FAVORITES_KEY, entries)
            .toString()
    }

    private fun decodeDocument(json: String): List<Favorite> {
        val document = JSONObject(json)
        require(document.getInt(VERSION_KEY) == DOCUMENT_VERSION) {
            "Unsupported Nextcloud favorites file version."
        }
        val entries = document.getJSONArray(FAVORITES_KEY)
        return buildList(entries.length()) {
            for (index in 0 until entries.length()) {
                val item = entries.getJSONObject(index)
                add(
                    Favorite(
                        sessionId = item.getString(SESSION_ID_KEY),
                        isFavorite = item.getBoolean(IS_FAVORITE_KEY),
                        updatedAt = item.getLong(UPDATED_AT_KEY),
                    ),
                )
            }
        }
    }

    private data class RemoteDocument(
        val favorites: List<Favorite>,
        val etag: String?,
    )

    private data class WebDavCredentials(
        val authorization: String,
        val userFolderUrl: HttpUrl,
        val collectionUrl: HttpUrl,
        val favoritesUrl: HttpUrl,
    )

    private fun NextcloudSyncConfig.validateAndCreateCredentials(): WebDavCredentials {
        validate()
        val server = serverUrl.trimEnd('/').toHttpUrlOrNull()
            ?: error("Validated Nextcloud URL became invalid.")
        val userFolder = server.newBuilder()
            .addPathSegments("remote.php/dav/files")
            .addPathSegment(username)
            .build()
        val collection = userFolder.newBuilder()
            .addPathSegment(SYNC_FOLDER_NAME)
            .build()
        val favorites = collection.newBuilder()
            .addPathSegment(SYNC_FILE_NAME)
            .build()
        return WebDavCredentials(
            authorization = Credentials.basic(username, appPassword, UTF_8),
            userFolderUrl = userFolder,
            collectionUrl = collection,
            favoritesUrl = favorites,
        )
    }

    private companion object {
        const val DOCUMENT_VERSION = 1
        const val VERSION_KEY = "version"
        const val FAVORITES_KEY = "favorites"
        const val SESSION_ID_KEY = "sessionId"
        const val IS_FAVORITE_KEY = "isFavorite"
        const val UPDATED_AT_KEY = "updatedAt"
        const val SYNC_FOLDER_NAME = "EventFahrplan"
        const val SYNC_FILE_NAME = "favorites.json"
        const val MAX_CONFLICT_RETRIES = 4
        const val HTTP_NOT_FOUND = 404
        const val HTTP_METHOD_NOT_ALLOWED = 405
        const val HTTP_PRECONDITION_FAILED = 412
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

internal fun mergeFavorites(
    local: List<Favorite>,
    remote: List<Favorite>,
): List<Favorite> {
    return (local + remote)
        .groupBy(Favorite::sessionId)
        .map { (_, versions) ->
            versions.maxWith(
                compareBy<Favorite> { it.updatedAt }
                    .thenBy { if (it.isFavorite) 0 else 1 },
            )
        }
        .sortedBy(Favorite::sessionId)
}
