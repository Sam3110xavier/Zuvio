package com.nuvio.app.features.membership

import co.touchlab.kermit.Logger
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

private const val VerificationIntervalMs = 15L * 60L * 1_000L
private val RetryDelaysMs = listOf(1_000L, 2_000L, 4_000L)

object MemberAccessRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = Logger.withTag("MemberAccessRepository")
    private val refreshGeneration = MutableStateFlow(0L)
    val access: StateFlow<MemberAccess> = MutableStateFlow(MemberAccess.ZuvioSupporter).asStateFlow()
    private val _verifiedAccess = MutableStateFlow<MemberAccess?>(null)
    val verifiedAccess: StateFlow<MemberAccess?> = _verifiedAccess.asStateFlow()
    private var started = false
    private var verifiedUserId: String? = null
    private var verifiedAtMs = 0L

    fun ensureStarted() {
        ProfileBackgroundRepository.ensureLoaded()
        if (started) return
        started = true
        scope.launch {
            combine(AuthRepository.state, refreshGeneration) { auth, _ -> auth }
                .collectLatest(::loadAccess)
        }
        scope.launch {
            while (true) {
                delay(VerificationIntervalMs)
                refreshIfStale()
            }
        }
    }

    fun refresh() {
        ensureStarted()
        refreshGeneration.value += 1L
    }

    fun refreshIfStale() {
        ensureStarted()
        val auth = AuthRepository.state.value as? AuthState.Authenticated ?: return
        if (auth.isAnonymous) return
        val now = EpisodeReleaseDatePlatform.nowEpochMs()
        if (verifiedUserId != auth.userId || now - verifiedAtMs >= VerificationIntervalMs) refresh()
    }

    fun clearLocalState() {
        resetVerification()
        MemberAssetStorage.clearAccess()
        ProfileBackgroundRepository.invalidate()
    }

    private fun resetVerification() {
        _verifiedAccess.value = null
        verifiedUserId = null
        verifiedAtMs = 0L
    }

    private suspend fun loadAccess(auth: AuthState) {
        if (auth == AuthState.Loading) return
        val account = auth as? AuthState.Authenticated
        if (account == null || account.isAnonymous) {
            resetVerification()
            return
        }
        if (verifiedUserId != account.userId) resetVerification()
        val remote = fetchWithRetry() ?: return
        if (AuthRepository.state.value != account) return
        verifiedUserId = account.userId
        verifiedAtMs = EpisodeReleaseDatePlatform.nowEpochMs()
        _verifiedAccess.value = remote
    }

    private suspend fun fetchWithRetry(): MemberAccess? {
        repeat(RetryDelaysMs.size + 1) { attempt ->
            try {
                return MemberAccessRemoteDataSource.getMemberAccess()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (attempt == RetryDelaysMs.size) {
                    log.w(error) { "Unable to verify supporter access; retaining last verified access" }
                    return null
                }
                delay(RetryDelaysMs[attempt])
            }
        }
        return null
    }
}
