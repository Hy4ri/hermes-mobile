package com.m57.hermescontrol.ui.settings.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.applock.PrivateExposedDropdownMenu
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.settings.VAULT_IDENTIFIER_TYPES
import com.m57.hermescontrol.ui.settings.VaultEditDraft
import com.m57.hermescontrol.ui.settings.VaultEditError
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VaultEditDialog(
    draft: VaultEditDraft,
    saving: Boolean,
    onDraftChange: (VaultEditDraft) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.vault_edit_title)) },
        text = {
            Column(
                modifier =
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.vault_edit_desc),
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = vaultKindLabel(draft.kind),
                    onValueChange = {},
                    readOnly = true,
                    enabled = false,
                    label = { Text(stringResource(R.string.vault_edit_kind)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = draft.label,
                    onValueChange = { onDraftChange(draft.copy(label = it)) },
                    label = { Text(stringResource(R.string.vault_edit_label)) },
                    modifier = Modifier.fillMaxWidth().testTag("vault_edit_label"),
                    singleLine = true,
                    enabled = !saving,
                )
                OutlinedTextField(
                    value = draft.origin,
                    onValueChange = { onDraftChange(draft.copy(origin = it)) },
                    label = { Text(stringResource(R.string.vault_edit_origin)) },
                    placeholder = { Text(stringResource(R.string.vault_edit_origin_hint)) },
                    modifier = Modifier.fillMaxWidth().testTag("vault_edit_origin"),
                    singleLine = true,
                    enabled = !saving,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                when (draft.kind) {
                    "login" -> LoginEditFields(draft, saving, onDraftChange)
                    "payment" -> PaymentEditFields(draft, saving, onDraftChange)
                    "address" -> AddressEditFields(draft, saving, onDraftChange)
                }
                draft.error?.let { error ->
                    Text(
                        text = vaultEditErrorText(error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("vault_edit_error"),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                enabled = !saving,
                modifier = Modifier.testTag("vault_edit_save"),
            ) {
                Text(stringResource(R.string.vault_edit_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun vaultKindLabel(kind: String): String =
    when (kind) {
        "payment" -> stringResource(R.string.vault_kind_payment)
        "address" -> stringResource(R.string.vault_kind_address)
        else -> stringResource(R.string.vault_kind_login)
    }

@Composable
private fun vaultEditErrorText(error: VaultEditError): String =
    when (error) {
        VaultEditError.LabelRequired -> stringResource(R.string.vault_edit_label_required)
        VaultEditError.OriginRequired -> stringResource(R.string.vault_edit_origin_required)
        VaultEditError.OriginInvalid -> stringResource(R.string.vault_edit_origin_invalid)
        VaultEditError.IdentifierRequired -> stringResource(R.string.vault_edit_identifier_required)
        VaultEditError.ReadOnly -> stringResource(R.string.vault_edit_readonly)
        VaultEditError.Unsupported -> stringResource(R.string.vault_edit_unsupported)
        is VaultEditError.Failed -> error.safeMessage ?: stringResource(R.string.vault_edit_failed)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoginEditFields(
    draft: VaultEditDraft,
    saving: Boolean,
    onDraftChange: (VaultEditDraft) -> Unit,
) {
    var typeExpanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = typeExpanded,
        onExpandedChange = { if (!saving) typeExpanded = it },
    ) {
        OutlinedTextField(
            value = identifierTypeLabel(draft.identifierType),
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.vault_edit_identifier_type)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeExpanded) },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            singleLine = true,
            enabled = !saving,
        )
        PrivateExposedDropdownMenu(
            expanded = typeExpanded,
            onDismissRequest = { typeExpanded = false },
        ) {
            VAULT_IDENTIFIER_TYPES.forEach { type ->
                DropdownMenuItem(
                    text = { Text(identifierTypeLabel(type)) },
                    onClick = {
                        onDraftChange(draft.copy(identifierType = type))
                        typeExpanded = false
                    },
                )
            }
        }
    }
    OutlinedTextField(
        value = draft.identifier,
        onValueChange = { onDraftChange(draft.copy(identifier = it)) },
        label = { Text(stringResource(R.string.vault_edit_identifier)) },
        modifier = Modifier.fillMaxWidth().testTag("vault_edit_identifier"),
        singleLine = true,
        enabled = !saving,
    )
    SecretField(
        value = draft.password,
        onValueChange = { onDraftChange(draft.copy(password = it)) },
        label = stringResource(R.string.vault_edit_password),
        tag = "vault_edit_password",
        enabled = !saving,
        keyboardType = KeyboardType.Password,
    )
    SecretField(
        value = draft.otpSecret,
        onValueChange = { onDraftChange(draft.copy(otpSecret = it)) },
        label = stringResource(R.string.vault_edit_otp),
        tag = "vault_edit_otp",
        enabled = !saving,
        keyboardType = KeyboardType.Password,
    )
}

@Composable
private fun PaymentEditFields(
    draft: VaultEditDraft,
    saving: Boolean,
    onDraftChange: (VaultEditDraft) -> Unit,
) {
    SecretField(
        value = draft.cardNumber,
        onValueChange = { onDraftChange(draft.copy(cardNumber = it)) },
        label = stringResource(R.string.vault_edit_card_number),
        tag = "vault_edit_card_number",
        enabled = !saving,
        keyboardType = KeyboardType.Number,
    )
    SecretField(
        value = draft.cardName,
        onValueChange = { onDraftChange(draft.copy(cardName = it)) },
        label = stringResource(R.string.vault_edit_card_name),
        tag = "vault_edit_card_name",
        enabled = !saving,
        masked = false,
    )
    SecretField(
        value = draft.expMonth,
        onValueChange = { onDraftChange(draft.copy(expMonth = it)) },
        label = stringResource(R.string.vault_edit_exp_month),
        tag = "vault_edit_exp_month",
        enabled = !saving,
        keyboardType = KeyboardType.Number,
    )
    SecretField(
        value = draft.expYear,
        onValueChange = { onDraftChange(draft.copy(expYear = it)) },
        label = stringResource(R.string.vault_edit_exp_year),
        tag = "vault_edit_exp_year",
        enabled = !saving,
        keyboardType = KeyboardType.Number,
    )
    SecretField(
        value = draft.cvc,
        onValueChange = { onDraftChange(draft.copy(cvc = it)) },
        label = stringResource(R.string.vault_edit_cvc),
        tag = "vault_edit_cvc",
        enabled = !saving,
        keyboardType = KeyboardType.NumberPassword,
    )
    SecretField(
        value = draft.billingPostal,
        onValueChange = { onDraftChange(draft.copy(billingPostal = it)) },
        label = stringResource(R.string.vault_edit_postal),
        tag = "vault_edit_postal",
        enabled = !saving,
    )
}

@Composable
private fun AddressEditFields(
    draft: VaultEditDraft,
    saving: Boolean,
    onDraftChange: (VaultEditDraft) -> Unit,
) {
    SecretField(
        value = draft.line1,
        onValueChange = { onDraftChange(draft.copy(line1 = it)) },
        label = stringResource(R.string.vault_edit_line1),
        tag = "vault_edit_line1",
        enabled = !saving,
        masked = false,
    )
    SecretField(
        value = draft.line2,
        onValueChange = { onDraftChange(draft.copy(line2 = it)) },
        label = stringResource(R.string.vault_edit_line2),
        tag = "vault_edit_line2",
        enabled = !saving,
        masked = false,
    )
    SecretField(
        value = draft.city,
        onValueChange = { onDraftChange(draft.copy(city = it)) },
        label = stringResource(R.string.vault_edit_city),
        tag = "vault_edit_city",
        enabled = !saving,
        masked = false,
    )
    SecretField(
        value = draft.state,
        onValueChange = { onDraftChange(draft.copy(state = it)) },
        label = stringResource(R.string.vault_edit_state),
        tag = "vault_edit_state",
        enabled = !saving,
        masked = false,
    )
    SecretField(
        value = draft.postalCode,
        onValueChange = { onDraftChange(draft.copy(postalCode = it)) },
        label = stringResource(R.string.vault_edit_postal),
        tag = "vault_edit_postal",
        enabled = !saving,
        masked = false,
    )
    SecretField(
        value = draft.country,
        onValueChange = { onDraftChange(draft.copy(country = it)) },
        label = stringResource(R.string.vault_edit_country),
        tag = "vault_edit_country",
        enabled = !saving,
        masked = false,
    )
}

@Composable
private fun SecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    tag: String,
    enabled: Boolean,
    keyboardType: KeyboardType = KeyboardType.Text,
    masked: Boolean = true,
) {
    var visible by remember { mutableStateOf(!masked) }
    // Masked/value-based TextField compatibility boundary; keep VisualTransformation.
    @Suppress("DEPRECATION")
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(stringResource(R.string.vault_edit_keep_secret)) },
        modifier = Modifier.fillMaxWidth().testTag(tag),
        singleLine = true,
        enabled = enabled,
        visualTransformation =
            if (!masked || visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = keyboardType),
        trailingIcon =
            if (!masked) {
                null
            } else {
                {
                    IconButton(onClick = { visible = !visible }) {
                        Icon(
                            imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription =
                                stringResource(
                                    if (visible) {
                                        R.string.auth_add_gateway_hide_password
                                    } else {
                                        R.string.auth_add_gateway_show_password
                                    },
                                ),
                        )
                    }
                }
            },
    )
}

@Composable
private fun identifierTypeLabel(type: String): String =
    when (type) {
        "phone" -> stringResource(R.string.vault_identifier_phone)
        "username" -> stringResource(R.string.vault_identifier_username)
        else -> stringResource(R.string.vault_identifier_email)
    }

@Preview(name = "Vault edit", widthDp = 360, heightDp = 760)
@Composable
private fun VaultEditDialogPreview() {
    HermesControlTheme {
        VaultEditDialog(
            draft =
                VaultEditDraft(
                    itemId = "vault_1",
                    kind = "login",
                    label = "GitHub",
                    origin = "https://github.com",
                    identifierType = "email",
                    identifier = "m57@example.com",
                    initialLabel = "GitHub",
                    initialOrigin = "https://github.com",
                    initialIdentifierType = "email",
                    initialIdentifier = "m57@example.com",
                ),
            saving = false,
            onDraftChange = {},
            onSave = {},
            onDismiss = {},
        )
    }
}
