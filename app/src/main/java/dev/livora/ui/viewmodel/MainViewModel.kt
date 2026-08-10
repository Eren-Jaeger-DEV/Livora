package dev.livora.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.livora.core.probe.DeviceProfile
import dev.livora.core.probe.DeviceProfileStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class MainUiState(
    val isProbeRunning: Boolean = true,
    val deviceProfile: DeviceProfile? = null,
    val probeError: String? = null
)

class MainViewModel(private val profileStore: DeviceProfileStore) : ViewModel() {

    val uiState: StateFlow<MainUiState> = profileStore.profile
        .map { profile ->
            when {
                profile != null -> MainUiState(
                    isProbeRunning = false,
                    deviceProfile = profile
                )
                else -> MainUiState(isProbeRunning = true)
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = MainUiState(isProbeRunning = true)
        )
}

class MainViewModelFactory(
    private val profileStore: DeviceProfileStore
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return MainViewModel(profileStore) as T
    }
}
