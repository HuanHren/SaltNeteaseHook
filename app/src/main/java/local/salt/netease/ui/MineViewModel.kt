package local.salt.netease.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.data.ErrorMapper
import local.salt.netease.ui.model.MineUiState
import local.salt.netease.ui.model.QrLoginUiState

class MineViewModel(
    private val repository: BridgeRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow(MineUiState())
    val state: StateFlow<MineUiState> = mutableState.asStateFlow()
    private var qrJob: Job? = null
    private var reportRequest = 0L
    private var accountRequest = 0L
    private var vipRequest = 0L

    init {
        val settings = repository.uiSettings()
        mutableState.value = mutableState.value.copy(
            playbackReportingEnabled = repository.playbackReportingEnabled(),
            glassEnabled = settings.glassEnabled,
            reduceMotion = settings.reduceMotion,
            darkTheme = settings.darkTheme,
            quality = settings.quality,
        )
        refreshDiagnostics()
        viewModelScope.launch {
            var previousSession = repository.accountSessions.value
            repository.account.combine(repository.accountSessions) { account, session -> account to session }
                .collect { (account, session) ->
                val changed = mutableState.value.account?.userId != account?.userId || previousSession != session
                previousSession = session
                if (changed) { reportRequest++; accountRequest++; vipRequest++ }
                mutableState.value = mutableState.value.copy(
                    account = account,
                    accountLevel = if (changed) null else mutableState.value.accountLevel,
                    vipDetails = if (changed) null else mutableState.value.vipDetails,
                    vipLoading = if (changed) false else mutableState.value.vipLoading,
                    vipError = if (changed) null else mutableState.value.vipError,
                    accountLoading = if (changed) false else mutableState.value.accountLoading,
                    report = if (changed) null else mutableState.value.report,
                    reportLoading = if (changed) false else mutableState.value.reportLoading,
                    reportError = if (changed) null else mutableState.value.reportError,
                    playbackReportingEnabled = repository.playbackReportingEnabled(),
                )
            }
        }
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(
                cacheBytes = runCatching { repository.cacheUsage() }.getOrDefault(0L),
            )
            val hadAccount = mutableState.value.account != null
            val result = runCatching { repository.refreshAccount() }
            if (hadAccount) {
                mutableState.value = mutableState.value.copy(
                    accountError = result.exceptionOrNull()?.let(ErrorMapper::message),
                )
            }
        }
    }

    fun refreshSession() {
        val user = mutableState.value.account?.userId ?: return
        if (mutableState.value.accountLoading) return
        val request = ++accountRequest
        mutableState.value = mutableState.value.copy(accountLoading = true, accountError = null)
        viewModelScope.launch {
            val result = runCatching { repository.renewAccount(); repository.accountLevel() }
            if (request != accountRequest || repository.account.value?.userId != user) return@launch
            mutableState.value = mutableState.value.copy(accountLoading = false,
                accountLevel = result.getOrNull(), accountError = result.exceptionOrNull()?.let(ErrorMapper::message))
        }
    }

    fun loadVipDetails() {
        val user = repository.account.value?.userId ?: return
        val session = repository.accountSessions.value
        val request = ++vipRequest
        mutableState.value = mutableState.value.copy(vipLoading = true, vipDetails = null, vipError = null)
        viewModelScope.launch {
            val result = runCatching { repository.vipDetails() }
            if (request != vipRequest || repository.account.value?.userId != user || repository.accountSessions.value != session) return@launch
            mutableState.value = mutableState.value.copy(vipLoading = false,
                vipDetails = result.getOrNull(), vipError = result.exceptionOrNull()?.let(ErrorMapper::message))
        }
    }

    fun loadListeningReport(period: local.salt.netease.ncmapi.model.ListeningPeriod) {
        val user = repository.account.value?.userId ?: return
        val session = repository.accountSessions.value
        val request = ++reportRequest
        mutableState.value = mutableState.value.copy(reportLoading = true, report = null, reportError = null)
        viewModelScope.launch {
            val result = runCatching { repository.listeningReport(period) }
            if (request != reportRequest || repository.account.value?.userId != user || repository.accountSessions.value != session) return@launch
            mutableState.value = mutableState.value.copy(reportLoading = false,
                report = result.getOrNull(), reportError = result.exceptionOrNull()?.let(ErrorMapper::message))
        }
    }

    fun refreshDiagnostics() {
        val diagnostics = repository.hostDiagnostics()
        mutableState.value = mutableState.value.copy(
            hostInstalled = diagnostics.installed,
            hostVersion = diagnostics.version,
            hostCompatible = diagnostics.compatible,
            queueCapability = diagnostics.queue,
            playbackCapability = diagnostics.playback,
        )
    }

    fun loginCookie(raw: String) {
        if (mutableState.value.accountLoading) return
        stopQrLogin()
        mutableState.value = mutableState.value.copy(accountLoading = true, accountError = null)
        viewModelScope.launch {
            val result = runCatching { repository.loginWithCookie(raw) }
            mutableState.value = mutableState.value.copy(
                account = result.getOrNull() ?: mutableState.value.account,
                accountLoading = false,
                accountError = result.exceptionOrNull()?.let(ErrorMapper::accountLoginMessage),
            )
        }
    }

    fun startQrLogin() {
        if (mutableState.value.accountLoading) return
        qrJob?.cancel()
        mutableState.value = mutableState.value.copy(
            accountError = null,
            qrLogin = QrLoginUiState(status = "正在生成二维码…", waiting = true)
        )
        qrJob = viewModelScope.launch {
            try {
                var state = repository.createQrChallenge()
                ensureActive()
                mutableState.value = mutableState.value.copy(qrLogin = state)
                while (state.waiting) {
                    state = repository.pollQrChallenge(state)
                    ensureActive()
                    mutableState.value = mutableState.value.copy(qrLogin = state)
                    if (state.waiting) delay(2_000)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                ensureActive()
                mutableState.value = mutableState.value.copy(
                    qrLogin = QrLoginUiState(error = ErrorMapper.qrMessage(error))
                )
            }
        }
    }

    fun stopQrLogin() {
        qrJob?.cancel()
        mutableState.value = mutableState.value.copy(qrLogin = QrLoginUiState())
    }

    fun logout() {
        accountRequest++; reportRequest++; vipRequest++
        qrJob?.cancel()
        viewModelScope.launch {
            val result = runCatching { repository.logout() }
            mutableState.value = mutableState.value.copy(
                qrLogin = QrLoginUiState(),
                playbackReportingEnabled = false,
                accountLoading = false, accountLevel = null, vipDetails = null, vipLoading = false, vipError = null, report = null, reportLoading = false, reportError = null,
                accountError = result.exceptionOrNull()?.let(ErrorMapper::message)
            )
        }
    }

    fun setQuality(level: String) {
        val previous = mutableState.value.quality
        mutableState.value = mutableState.value.copy(quality = level)
        viewModelScope.launch {
            val result = runCatching {
                repository.setQuality(level)
                repository.writeUiSettings(repository.uiSettings().copy(quality = level))
            }
            if (result.isFailure) {
                mutableState.value = mutableState.value.copy(
                    quality = previous,
                    diagnostics = listOf("音质设置失败：${ErrorMapper.message(result.exceptionOrNull()!!)}"),
                )
            }
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            val result = runCatching { repository.clearCache() }
            val usage = runCatching { repository.cacheUsage() }.getOrDefault(0L)
            mutableState.value = mutableState.value.copy(
                cacheBytes = usage,
                diagnostics = listOf(
                    result.exceptionOrNull()?.let { "缓存清理失败：${ErrorMapper.message(it)}" }
                        ?: "已清理 ${formatBytes(result.getOrDefault(0L))} 缓存",
                ),
            )
        }
    }

    fun setGlassEnabled(enabled: Boolean) {
        mutableState.value = mutableState.value.copy(glassEnabled = enabled)
        repository.writeUiSettings(repository.uiSettings().copy(glassEnabled = enabled))
    }

    fun setReduceMotion(enabled: Boolean) {
        mutableState.value = mutableState.value.copy(reduceMotion = enabled)
        repository.writeUiSettings(repository.uiSettings().copy(reduceMotion = enabled))
    }

    fun setPlaybackReporting(enabled: Boolean) {
        mutableState.value = mutableState.value.copy(playbackReportingEnabled = enabled)
        repository.setPlaybackReporting(enabled)
    }

    fun setDarkTheme(value: Boolean?) {
        mutableState.value = mutableState.value.copy(darkTheme = value)
        repository.writeUiSettings(repository.uiSettings().copy(darkTheme = value))
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> "%.1f MiB".format(bytes / 1024.0 / 1024.0)
        bytes >= 1024 -> "%.1f KiB".format(bytes / 1024.0)
        else -> "$bytes B"
    }
}
