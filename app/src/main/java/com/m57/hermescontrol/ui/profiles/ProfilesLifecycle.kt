package com.m57.hermescontrol.ui.profiles

import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.CreateProfileRequest
import com.m57.hermescontrol.data.model.ProfileDescribeAutoRequest
import com.m57.hermescontrol.data.model.RenameProfileRequest
import com.m57.hermescontrol.data.model.UpdateProfileDescriptionRequest
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiCall
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Profile lifecycle operations (clone / describe / rename / delete / auto-describe)
 * extracted from [ProfilesViewModel] to keep the ViewModel body within the
 * detekt LargeClass threshold. Behaviour is unchanged; these are plain extensions.
 */

internal fun ProfilesViewModel.cloneProfile(
    sourceProfileName: String,
    newProfileName: String,
) {
    viewModelScope.launch {
        lifecycleState.update { it.copy(isLoading = true) }
        val result =
            withContext(ioDispatcher) {
                safeApiCall {
                    ApiClient.hermesApi.createProfile(
                        CreateProfileRequest(
                            name = newProfileName,
                            clone_from = sourceProfileName,
                        ),
                    )
                }
            }
        when (result) {
            is NetworkResult.Success -> {
                lifecycleState.update {
                    it.copy(
                        toastRes = R.string.profiles_toast_cloned,
                        toastArgs = listOf(sourceProfileName, newProfileName),
                    )
                }
                loadProfiles(forceRefresh = true)
            }

            is NetworkResult.Failure -> {
                lifecycleState.update {
                    it.copy(
                        isLoading = false,
                        toastRes = R.string.profiles_toast_clone_failed,
                        toastArgs = listOf(sourceProfileName, result.error.message),
                    )
                }
            }
        }
    }
}

internal fun ProfilesViewModel.updateProfileDescription(
    profileName: String,
    description: String,
) {
    viewModelScope.launch {
        lifecycleState.update { it.copy(isLoading = true) }
        val result =
            withContext(ioDispatcher) {
                safeApiCall {
                    ApiClient.hermesApi.updateProfileDescription(
                        profileName,
                        UpdateProfileDescriptionRequest(description),
                    )
                }
            }
        when (result) {
            is NetworkResult.Success -> {
                lifecycleState.update {
                    it.copy(
                        toastRes = R.string.profiles_toast_description_updated,
                        toastArgs = listOf(profileName),
                    )
                }
                loadProfiles(forceRefresh = true)
            }

            is NetworkResult.Failure -> {
                lifecycleState.update {
                    it.copy(
                        isLoading = false,
                        toastRes = R.string.profiles_toast_description_update_failed,
                        toastArgs = listOf(profileName, result.error.message),
                    )
                }
            }
        }
    }
}

internal fun ProfilesViewModel.renameProfile(
    oldName: String,
    newName: String,
) {
    if (oldName == newName) return
    viewModelScope.launch {
        lifecycleState.update { it.copy(isLoading = true) }
        val result =
            withContext(ioDispatcher) {
                safeApiCall {
                    ApiClient.hermesApi.renameProfile(
                        oldName,
                        RenameProfileRequest(newName),
                    )
                }
            }
        when (result) {
            is NetworkResult.Success -> {
                AgentDisplayName.rename(AuthManager.dataScopeFlow.value?.connectionProfileId, oldName, newName)
                lifecycleState.update {
                    it.copy(
                        toastRes = R.string.profiles_toast_renamed,
                        toastArgs = listOf(oldName, newName),
                    )
                }
                loadProfiles(forceRefresh = true)
            }

            is NetworkResult.Failure -> {
                lifecycleState.update {
                    it.copy(
                        isLoading = false,
                        toastRes = R.string.profiles_toast_rename_failed,
                        toastArgs = listOf(oldName, result.error.message),
                    )
                }
            }
        }
    }
}

internal fun ProfilesViewModel.deleteProfile(name: String) {
    viewModelScope.launch {
        lifecycleState.update { it.copy(isLoading = true) }
        val result =
            withContext(ioDispatcher) {
                safeApiCall { ApiClient.hermesApi.deleteProfile(name) }
            }
        when (result) {
            is NetworkResult.Success -> {
                AgentDisplayName.set(AuthManager.dataScopeFlow.value?.connectionProfileId, name, null)
                lifecycleState.update {
                    it.copy(
                        toastRes = R.string.profiles_toast_deleted,
                        toastArgs = listOf(name),
                    )
                }
                loadProfiles(forceRefresh = true)
            }

            is NetworkResult.Failure -> {
                lifecycleState.update {
                    it.copy(
                        isLoading = false,
                        toastRes = R.string.profiles_toast_delete_failed,
                        toastArgs = listOf(name, result.error.message),
                    )
                }
            }
        }
    }
}

internal fun ProfilesViewModel.autoDescribeProfile(name: String) {
    lifecycleState.update { it.copy(isAutoDescribing = true) }
    viewModelScope.launch {
        val result =
            withContext(ioDispatcher) {
                safeApiCall {
                    ApiClient.hermesApi.describeProfileAuto(
                        name,
                        ProfileDescribeAutoRequest(overwrite = true),
                    )
                }
            }
        when (result) {
            is NetworkResult.Success -> {
                val body = result.data
                if (body.ok) {
                    lifecycleState.update {
                        it.copy(
                            isAutoDescribing = false,
                            toastRes = R.string.profiles_toast_auto_described,
                            toastArgs = listOf(name),
                        )
                    }
                    loadProfiles(forceRefresh = true)
                } else {
                    // Backend returns generation failures as ok:false + reason,
                    // NOT an HTTP error — surface the reason to the user.
                    val reason = body.reason
                    lifecycleState.update {
                        it.copy(
                            isAutoDescribing = false,
                            toastRes =
                                if (reason != null) {
                                    R.string.profiles_toast_auto_describe_reason
                                } else {
                                    R.string.profiles_toast_auto_describe_no_reason
                                },
                            toastArgs = if (reason != null) listOf(name, reason) else listOf(name),
                        )
                    }
                }
            }

            is NetworkResult.Failure -> {
                lifecycleState.update {
                    it.copy(
                        isAutoDescribing = false,
                        toastRes = R.string.profiles_toast_auto_describe_failed,
                        toastArgs = listOf(name, result.error.message),
                    )
                }
            }
        }
    }
}
