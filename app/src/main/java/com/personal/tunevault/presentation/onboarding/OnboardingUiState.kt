package com.personal.tunevault.presentation.onboarding

data class OnboardingUiState(
    val selectedRootUri: String? = null,
    val selectedRootName: String? = null,
    val isPersistingRoot: Boolean = false,
    val isFinishing: Boolean = false,
    val requiresNotificationPermission: Boolean = false,
    val notificationPermissionGranted: Boolean = false,
    val notificationPermissionSkipped: Boolean = false,
    val errorMessage: String? = null
) {
    val hasValidRoot: Boolean
        get() = !selectedRootUri.isNullOrBlank()

    val canFinish: Boolean
        get() = hasValidRoot && !isPersistingRoot && !isFinishing
}
