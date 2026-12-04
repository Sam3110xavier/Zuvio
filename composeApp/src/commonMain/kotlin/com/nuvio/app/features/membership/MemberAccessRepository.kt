package com.nuvio.app.features.membership

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object MemberAccessRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = Logger.withTag("MemberAccessRepository")
    private val json = Json { ignoreUnknownKeys = true }
    private val refreshGeneration = MutableStateFlow(0L)
    private val _access = MutableStateFlow(MemberAccess.None)
    val access: StateFlow<MemberAccess> = _access.asStateFlow()
    private val _verifiedAccess = MutableStateFlow<MemberAccess?>(null)
    val verifiedAccess: StateFlow<MemberAccess?> = _verifiedAccess.asStateFlow()
    private var started = false
    private var verifiedUserId: String? = null
    private var verifiedAtMs = 0L
    val access: StateFlow<MemberAccess> = MutableStateFlow(MemberAccess.ZuvioSupporter).asStateFlow()

    fun ensureStarted() {
        ProfileBackgroundRepository.ensureLoaded()
    }

    fun refresh() = ensureStarted()

    fun refreshIfStale() = ensureStarted()

    fun clearLocalState() {
        _access.value = MemberAccess.None
        _verifiedAccess.value = null
        verifiedUserId = null
        verifiedAtMs = 0L
        MemberAssetStorage.clearAccess()
        ProfileBackgroundRepository.invalidate()
    }

    private suspend fun loadAccess(auth: AuthState) {
        when (auth) {
            AuthState.Loading -> return
            AuthState.Unauthenticated -> {
                _access.value = MemberAccess.None
                return
            }
            is AuthState.Authenticated -> {
                if (auth.isAnonymous) {
                    _access.value = MemberAccess.None
                    return
                }
            }
        }
        val account = auth as AuthState.Authenticated
        val cached = loadCached(account.userId)
        _access.value = cached ?: MemberAccess.None
        warmMemberAssets(_access.value)
        val remote = fetchWithRetry() ?: return
        val effective = saveRemote(account.userId, remote)
        _access.value = effective
        _verifiedAccess.value = effective
        warmMemberAssets(effective)
        verifiedUserId = account.userId
        verifiedAtMs = EpisodeReleaseDatePlatform.nowEpochMs()
    }

    private suspend fun fetchWithRetry(): MemberAccess? {
        repeat(RetryDelaysMs.size + 1) { attempt ->
            try {
                return MemberAccessRemoteDataSource.getMemberAccess()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (attempt == RetryDelaysMs.size) {
                    log.w(error) { "Unable to verify supporter access; retaining cached access" }
                    return null
                }
                delay(RetryDelaysMs[attempt])
            }
        }
        return null
    }

    private fun loadCached(userId: String): MemberAccess? {
        val stored = loadStoredAccess() ?: return null
        if (stored.userId != userId) return null
        return stored.toMemberAccess()
    }

    private fun hydrateCachedAccess() {
        val cached = loadStoredAccess()?.toMemberAccess() ?: return
        _access.value = cached
        warmMemberAssets(cached)
    }

    private fun loadStoredAccess(): StoredMemberAccess? {
        val payload = MemberAssetStorage.loadAccessPayload() ?: return null
        return runCatching { json.decodeFromString<StoredMemberAccess>(payload) }.getOrNull()
    }

    private fun StoredMemberAccess.toMemberAccess(): MemberAccess {
        val tier = this.tier?.let { name -> MemberTier.entries.firstOrNull { it.name == name } }
            ?: return MemberAccess.None
        val decodedEntitlements = this.entitlements
            .mapNotNull { name -> CosmeticEntitlement.entries.firstOrNull { it.name == name } }
            .toSet()
        return MemberAccess(
            tier = tier,
            entitlements = CosmeticEntitlements(decodedEntitlements),
        )
    }

    private fun warmMemberAssets(access: MemberAccess) {
        if (access.entitlements.includes(CosmeticEntitlement.PROFILE_BACKGROUNDS)) {
            ProfileBackgroundRepository.ensureLoaded()
        }
    }

    private fun saveRemote(userId: String, remote: MemberAccess): MemberAccess {
        MemberAssetStorage.saveAccessPayload(
            json.encodeToString(
                StoredMemberAccess(
                    userId = userId,
                    tier = remote.tier?.name,
                    entitlements = remote.entitlements.names(),
                ),
            ),
        )
        return remote
    }
        MemberAssetStorage.clearAccess()
        ProfileBackgroundRepository.invalidate()
    }
}
