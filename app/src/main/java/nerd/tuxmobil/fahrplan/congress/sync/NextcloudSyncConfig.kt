package nerd.tuxmobil.fahrplan.congress.sync

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class NextcloudSyncConfig(
    val serverUrl: String,
    val username: String,
    val appPassword: String,
    val enabled: Boolean,
) {
    internal fun validate() {
        require(serverUrl.isNotBlank()) { "Enter your Nextcloud server URL." }
        require(username.isNotBlank()) { "Enter your Nextcloud username." }
        require(appPassword.isNotBlank()) { "Enter your Nextcloud app password." }
        val server = serverUrl.trimEnd('/').toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Enter a valid Nextcloud server URL.")
        require(server.isHttps) { "Nextcloud sync requires an HTTPS server URL." }
        require(
            server.encodedUsername.isEmpty() &&
                server.encodedPassword.isEmpty() &&
                server.encodedQuery == null &&
                server.encodedFragment == null,
        ) { "Enter the Nextcloud server address without login details or query parameters." }
    }
}
