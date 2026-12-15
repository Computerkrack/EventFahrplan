package nerd.tuxmobil.fahrplan.congress.sync

import com.google.common.truth.Truth.assertThat
import info.metadude.android.eventfahrplan.database.models.Favorite
import org.junit.jupiter.api.Test

class FavoriteMergeTest {

    @Test
    fun newerUpdateWinsIndependentlyForEachSessionIncludingUnfavorite() {
        val merged = mergeFavorites(
            local = listOf(
                Favorite("session-a", isFavorite = true, updatedAt = 30),
                Favorite("session-b", isFavorite = false, updatedAt = 50),
            ),
            remote = listOf(
                Favorite("session-a", isFavorite = false, updatedAt = 40),
                Favorite("session-b", isFavorite = true, updatedAt = 20),
            ),
        )

        assertThat(merged).containsExactly(
            Favorite("session-a", isFavorite = false, updatedAt = 40),
            Favorite("session-b", isFavorite = false, updatedAt = 50),
        ).inOrder()
    }

    @Test
    fun equalTimestampHasDeterministicUnfavoriteTieBreak() {
        assertThat(
            mergeFavorites(
                local = listOf(Favorite("session-a", isFavorite = true, updatedAt = 40)),
                remote = listOf(Favorite("session-a", isFavorite = false, updatedAt = 40)),
            ),
        ).containsExactly(Favorite("session-a", isFavorite = false, updatedAt = 40))
    }
}
