package com.nuvio.app.features.membership

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object MemberAccessRepository {
    val access: StateFlow<MemberAccess> = MutableStateFlow(MemberAccess.ZuvioSupporter).asStateFlow()
    val verifiedAccess: StateFlow<MemberAccess?> = access

    fun ensureStarted() {
        ProfileBackgroundRepository.ensureLoaded()
    }

    fun refresh() = ensureStarted()

    fun refreshIfStale() = ensureStarted()

    fun clearLocalState() {
        MemberAssetStorage.clearAccess()
        ProfileBackgroundRepository.invalidate()
    }
}
