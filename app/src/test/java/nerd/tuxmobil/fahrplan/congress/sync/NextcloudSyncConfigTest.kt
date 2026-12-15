package nerd.tuxmobil.fahrplan.congress.sync

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class NextcloudSyncConfigTest {

    @Test
    fun acceptsHttpsNextcloudInstanceUrlWithInstallationPath() {
        NextcloudSyncConfig(
            serverUrl = "https://cloud.example.org/nextcloud",
            username = "participant",
            appPassword = "app-password",
            enabled = true,
        ).validate()
    }

    @Test
    fun rejectsNonHttpsServerUrl() {
        val exception = assertThrows(IllegalArgumentException::class.java) {
            NextcloudSyncConfig(
                serverUrl = "http://cloud.example.org",
                username = "participant",
                appPassword = "app-password",
                enabled = true,
            ).validate()
        }

        assertThat(exception).hasMessageThat().contains("HTTPS")
    }
}
