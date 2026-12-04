package com.nuvio.app.features.membership

import com.nuvio.app.features.profiles.NuvioProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProfileBackgroundTest {
    private val noEntitlements = CosmeticEntitlements.None
    private val backgroundEntitlements = CosmeticEntitlements(
        setOf(CosmeticEntitlement.PROFILE_BACKGROUNDS),
    )

    @Test
    fun customBackgroundResolvesWithoutSupporterEntitlement() {
        val profile = NuvioProfile(
            profileBackgroundUrl = "https://example.com/background.png",
        )
        assertEquals(
            ProfileBackgroundSelection.Custom("https://example.com/background.png"),
            resolveProfileBackground(profile, noEntitlements),
        )
    }

    @Test
    fun catalogBackgroundDoesNotResolveWithoutSupporterEntitlement() {
        val profile = NuvioProfile(profileBackgroundId = "aurora")
        assertNull(resolveProfileBackground(profile, noEntitlements))
    }

    @Test
    fun catalogBackgroundResolvesWithSupporterEntitlement() {
        val profile = NuvioProfile(profileBackgroundId = "aurora")
        assertEquals(
            ProfileBackgroundSelection.Catalog("aurora"),
            resolveProfileBackground(profile, backgroundEntitlements),
        )
    }

    @Test
    fun customBackgroundTakesPriorityOverCatalogBackground() {
        val profile = NuvioProfile(
            profileBackgroundId = "aurora",
            profileBackgroundUrl = "https://example.com/background.png",
        )
        assertEquals(
            ProfileBackgroundSelection.Custom("https://example.com/background.png"),
            resolveProfileBackground(profile, noEntitlements),
        )
    }

    @Test
    fun blankCustomBackgroundFallsBackToEntitledCatalogBackground() {
        val profile = NuvioProfile(
            profileBackgroundId = "aurora",
            profileBackgroundUrl = "  ",
        )
        assertEquals(
            ProfileBackgroundSelection.Catalog("aurora"),
            resolveProfileBackground(profile, backgroundEntitlements),
        )
    }

    @Test
    fun customBackgroundUrlIsTrimmed() {
        val profile = NuvioProfile(
            profileBackgroundUrl = "  https://example.com/background.png  ",
        )
        assertEquals(
            ProfileBackgroundSelection.Custom("https://example.com/background.png"),
            resolveProfileBackground(profile, noEntitlements),
        )
    }

    @Test
    fun noBackgroundSelectionReturnsNull() {
        assertNull(resolveProfileBackground(NuvioProfile(), noEntitlements))
    }
}
