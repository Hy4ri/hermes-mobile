package com.m57.hermescontrol.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.VaultItem
import com.m57.hermescontrol.data.model.VaultSource
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.VaultGateway
import com.m57.hermescontrol.data.ws.VaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsVaultUiState(
    val sources: List<VaultSource> = emptyList(),
    val items: List<VaultItem> = emptyList(),
    val isLoading: Boolean = false,
    val isActionInProgress: Boolean = false,
    val errorMessage: String? = null,
    val toastMessage: String? = null,
    val toastRes: Int = 0,
    val toastArgs: List<Any> = emptyList(),
    val notice: VaultNotice? = null,
    val unlockDialogSource: VaultSource? = null,
    val editDraft: VaultEditDraft? = null,
    /** False after this gateway answers that `vault.update` is unknown. Page load never probes it. */
    val updateSupported: Boolean = true,
)

class SettingsVaultViewModel(
    private val vaultRepo: VaultGateway = VaultRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _uiState = MutableStateFlow(SettingsVaultUiState())
    val uiState: StateFlow<SettingsVaultUiState> = _uiState.asStateFlow()

    init {
        loadVaultData()
    }

    fun loadVaultData() {
        viewModelScope.launch(ioDispatcher) {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val sources = vaultRepo.getSources()
                val items =
                    try {
                        vaultRepo.listItems()
                    } catch (_: Exception) {
                        emptyList()
                    }
                _uiState.update {
                    it.copy(
                        sources = sources,
                        items = items,
                        isLoading = false,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message ?: "Failed to load vault status",
                    )
                }
            }
        }
    }

    fun toggleSource(
        source: VaultSource,
        enabled: Boolean,
    ) {
        viewModelScope.launch(ioDispatcher) {
            _uiState.update { it.copy(isActionInProgress = true) }
            try {
                vaultRepo.setSourceEnabled(source.name, enabled)
                val sources = vaultRepo.getSources()
                _uiState.update { it.copy(sources = sources, isActionInProgress = false) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isActionInProgress = false,
                        toastRes = R.string.vault_update_failed,
                        toastArgs = listOf<Any>(source.displayName, e.message.orEmpty()),
                    )
                }
            }
        }
    }

    fun unlockSource(
        name: String,
        password: String,
    ) {
        viewModelScope.launch(ioDispatcher) {
            _uiState.update { it.copy(isActionInProgress = true, unlockDialogSource = null) }
            try {
                val success = vaultRepo.unlockSource(name, password)
                val sources = vaultRepo.getSources()
                val items =
                    try {
                        vaultRepo.listItems()
                    } catch (_: Exception) {
                        emptyList()
                    }
                _uiState.update {
                    it.copy(
                        sources = sources,
                        items = items,
                        isActionInProgress = false,
                        toastRes = if (success) R.string.vault_unlocked else R.string.vault_unlock_failed,
                        toastArgs = listOf<Any>(name),
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isActionInProgress = false,
                        toastRes = R.string.vault_unlock_error,
                        toastArgs = listOf<Any>(name, e.message.orEmpty()),
                    )
                }
            }
        }
    }

    fun lockSource(name: String? = null) {
        viewModelScope.launch(ioDispatcher) {
            _uiState.update { it.copy(isActionInProgress = true) }
            try {
                vaultRepo.lockSource(name)
                val sources = vaultRepo.getSources()
                val items =
                    try {
                        vaultRepo.listItems()
                    } catch (_: Exception) {
                        emptyList()
                    }
                _uiState.update {
                    it.copy(
                        sources = sources,
                        items = items,
                        isActionInProgress = false,
                        toastRes = if (name != null) R.string.vault_locked else R.string.vault_all_locked,
                        toastArgs = if (name != null) listOf<Any>(name) else emptyList(),
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isActionInProgress = false,
                        toastRes = R.string.vault_lock_error,
                        toastArgs = listOf<Any>(e.message.orEmpty()),
                    )
                }
            }
        }
    }

    fun showUnlockDialog(source: VaultSource) {
        _uiState.update { it.copy(unlockDialogSource = source) }
    }

    fun dismissUnlockDialog() {
        _uiState.update { it.copy(unlockDialogSource = null) }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null, toastRes = 0, toastArgs = emptyList()) }
    }

    fun clearNotice() {
        _uiState.update { it.copy(notice = null) }
    }

    fun beginEdit(item: VaultItem) {
        if (!vaultItemEditable(item, _uiState.value.updateSupported)) {
            _uiState.update { it.copy(notice = VaultNotice.ReadOnly) }
            return
        }
        _uiState.update { it.copy(editDraft = vaultEditDraft(item)) }
    }

    fun updateEditDraft(draft: VaultEditDraft) {
        _uiState.update { it.copy(editDraft = draft.copy(error = null)) }
    }

    fun dismissEdit() {
        if (_uiState.value.isActionInProgress) return
        _uiState.update { it.copy(editDraft = null) }
    }

    fun saveEdit() {
        val state = _uiState.value
        val draft = state.editDraft ?: return
        val item = state.items.firstOrNull { it.id == draft.itemId }
        if (item == null || !vaultItemEditable(item, state.updateSupported)) {
            _uiState.update {
                it.copy(editDraft = draft.copy(error = VaultEditError.ReadOnly), notice = VaultNotice.ReadOnly)
            }
            return
        }
        when (val built = buildVaultUpdate(item, draft)) {
            is VaultEditBuild.Invalid -> {
                _uiState.update { it.copy(editDraft = draft.copy(error = built.error)) }
            }

            is VaultEditBuild.Ready -> {
                if (built.params.label == null && built.params.origin == null && built.params.secret == null) {
                    _uiState.update { it.copy(editDraft = null) }
                    return
                }
                viewModelScope.launch(ioDispatcher) {
                    _uiState.update { it.copy(isActionInProgress = true, editDraft = draft.copy(error = null)) }
                    try {
                        vaultRepo.updateItem(built.params)
                        val items =
                            try {
                                vaultRepo.listItems()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                        _uiState.update {
                            it.copy(
                                items = items ?: it.items,
                                isActionInProgress = false,
                                editDraft = null,
                                notice = VaultNotice.Saved,
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val unsupported =
                            e is HermesWsClient.HermesRpcException && e.code == METHOD_NOT_FOUND
                        _uiState.update {
                            it.copy(
                                isActionInProgress = false,
                                updateSupported = if (unsupported) false else it.updateSupported,
                                editDraft =
                                    draft.copy(
                                        error =
                                            if (unsupported) {
                                                VaultEditError.Unsupported
                                            } else {
                                                VaultEditError.Failed(scrubVaultSecrets(e.message, built.secrets))
                                            },
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val METHOD_NOT_FOUND = -32601
    }
}
