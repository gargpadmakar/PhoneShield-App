package com.padmakar.phonesehield.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.domain.model.SecurityPreferences
import com.padmakar.phonesehield.domain.model.SecuritySummary
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AppShellState(
    val preferences: SecurityPreferences = SecurityPreferences(),
    val summary: SecuritySummary = SecuritySummary(),
    val isBiometricUnlocked: Boolean = false,
    val isPreferencesLoaded: Boolean = false,
)

@HiltViewModel
class MainViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    securityRepository: SecurityRepository,
) : ViewModel() {

    private val isBiometricUnlocked = MutableStateFlow(false)

    val shellState: StateFlow<AppShellState> = combine(
        preferencesRepository.observePreferences(),
        securityRepository.observeSecuritySummary(),
        isBiometricUnlocked,
    ) { prefs, summary, unlocked ->
        AppShellState(
            preferences = prefs,
            summary = summary,
            isBiometricUnlocked = !prefs.biometricLockEnabled || unlocked,
            isPreferencesLoaded = true,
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
}
