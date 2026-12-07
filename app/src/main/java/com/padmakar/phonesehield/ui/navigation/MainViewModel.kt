package com.padmakar.phonesehield.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.security.AlarmControlHandle
import com.padmakar.phonesehield.domain.model.SecurityPreferences
import com.padmakar.phonesehield.domain.model.SecuritySummary
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AppShellState(
    val preferences: SecurityPreferences = SecurityPreferences(),
    val summary: SecuritySummary = SecuritySummary(),
    val isBiometricUnlocked: Boolean = false,
    val isPreferencesLoaded: Boolean = false,
    val isAlarmActive: Boolean = false,
    val alarmReason: String? = null,
)

@HiltViewModel
class MainViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    securityRepository: SecurityRepository,
    private val alarmControlHandle: AlarmControlHandle = NoOpAlarmControlHandle,
) : ViewModel() {

    private val isBiometricUnlocked = MutableStateFlow(false)

    val shellState: StateFlow<AppShellState> = combine(
        preferencesRepository.observePreferences(),
        securityRepository.observeSecuritySummary(),
        isBiometricUnlocked,
        alarmControlHandle.isAlarmActive,
        alarmControlHandle.activeReason,
    ) { prefs, summary, unlocked, alarmActive, alarmReason ->
        AppShellState(
            preferences = prefs,
            summary = summary,
            isBiometricUnlocked = !prefs.biometricLockEnabled || unlocked,
            isPreferencesLoaded = true,
            isAlarmActive = alarmActive,
            alarmReason = alarmReason,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppShellState(),
    )

    fun onBiometricAuthenticated() {
        isBiometricUnlocked.value = true
    }

    fun onAppBackgroundedIfLocked() {
        if (shellState.value.preferences.biometricLockEnabled) {
            isBiometricUnlocked.value = false
        }
    }

    fun setWalkthroughCompleted(completed: Boolean = true) {
        viewModelScope.launch {
            preferencesRepository.setHasCompletedWalkthrough(completed)
        }
    }

    fun stopActiveAlarm() {
        alarmControlHandle.stopAlarm()
    }

    private object NoOpAlarmControlHandle : AlarmControlHandle {
        private val active = MutableStateFlow(false).asStateFlow()
        private val reason = MutableStateFlow<String?>(null).asStateFlow()
        override val isAlarmActive: StateFlow<Boolean> = active
        override val activeReason: StateFlow<String?> = reason
        override fun stopAlarm() = Unit
    }
}
