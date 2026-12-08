package com.m57.hermescontrol.ui.settings

import com.m57.hermescontrol.data.model.VaultItem
import com.m57.hermescontrol.data.ws.contract.VaultUpdateParams
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Local-vault edit policy for `vault.update` (#1147).
 *
 * The gateway keeps any field left out. Secrets are never read back, so a blank secret field
 * is omitted rather than sent empty: an empty password is rejected, and an empty optional
 * field (otp, address line 2, ...) would delete the saved one. Kind is fixed at creation.
 * External password-manager items are read-only.
 */
internal const val VAULT_LOCAL_BACKEND = "local"

internal val VAULT_IDENTIFIER_TYPES = listOf("email", "phone", "username")

sealed interface VaultNotice {
    data object Saved : VaultNotice

    data object ReadOnly : VaultNotice
}

sealed interface VaultEditError {
    data object LabelRequired : VaultEditError

    data object OriginRequired : VaultEditError

    data object OriginInvalid : VaultEditError

    data object IdentifierRequired : VaultEditError

    data object ReadOnly : VaultEditError

    data object Unsupported : VaultEditError

    data class Failed(
        val safeMessage: String?,
    ) : VaultEditError
}

data class VaultEditDraft(
    val itemId: String,
    val kind: String,
    val label: String,
    val origin: String,
    val identifierType: String,
    val identifier: String,
    val initialLabel: String,
    val initialOrigin: String,
    val initialIdentifierType: String,
    val initialIdentifier: String,
    val password: String = "",
    val otpSecret: String = "",
    val cardNumber: String = "",
    val cardName: String = "",
    val expMonth: String = "",
    val expYear: String = "",
    val cvc: String = "",
    val billingPostal: String = "",
    val line1: String = "",
    val line2: String = "",
    val city: String = "",
    val state: String = "",
    val postalCode: String = "",
    val country: String = "",
    val error: VaultEditError? = null,
)

internal fun vaultItemEditable(
    item: VaultItem,
    updateSupported: Boolean,
): Boolean = updateSupported && item.backend == VAULT_LOCAL_BACKEND && item.id.isNotBlank()

internal fun vaultEditDraft(item: VaultItem): VaultEditDraft {
    val identifierType =
        item.identifierType?.takeIf { it in VAULT_IDENTIFIER_TYPES } ?: VAULT_IDENTIFIER_TYPES.first()
    return VaultEditDraft(
        itemId = item.id,
        kind = item.kind,
        label = item.label,
        origin = item.origin.orEmpty(),
        identifierType = identifierType,
        identifier = item.identifier.orEmpty(),
        initialLabel = item.label,
        initialOrigin = item.origin.orEmpty(),
        initialIdentifierType = identifierType,
        initialIdentifier = item.identifier.orEmpty(),
    )
}

internal sealed interface VaultEditBuild {
    data class Ready(
        val params: VaultUpdateParams,
        val secrets: List<String>,
    ) : VaultEditBuild

    data class Invalid(
        val error: VaultEditError,
    ) : VaultEditBuild
}

internal fun buildVaultUpdate(
    item: VaultItem,
    draft: VaultEditDraft,
): VaultEditBuild {
    if (!vaultItemEditable(item, updateSupported = true) || item.id != draft.itemId) {
        return VaultEditBuild.Invalid(VaultEditError.ReadOnly)
    }
    val label = draft.label.trim()
    if (label.isEmpty()) return VaultEditBuild.Invalid(VaultEditError.LabelRequired)
    val origin = draft.origin.trim()
    if (item.kind == "login") {
        if (origin.isEmpty()) return VaultEditBuild.Invalid(VaultEditError.OriginRequired)
        if (!isVaultOrigin(origin)) return VaultEditBuild.Invalid(VaultEditError.OriginInvalid)
        if (draft.identifier.trim().isEmpty()) {
            return VaultEditBuild.Invalid(VaultEditError.IdentifierRequired)
        }
        if (draft.identifierType !in VAULT_IDENTIFIER_TYPES) {
            return VaultEditBuild.Invalid(VaultEditError.IdentifierRequired)
        }
    } else if (origin.isNotEmpty() && !isVaultOrigin(origin)) {
        return VaultEditBuild.Invalid(VaultEditError.OriginInvalid)
    }

    val secret = linkedMapOf<String, String>()
    when (item.kind) {
        "login" -> {
            val identifier = draft.identifier.trim()
            if (identifier != draft.initialIdentifier) secret["identifier"] = identifier
            if (draft.identifierType != draft.initialIdentifierType) {
                secret["identifier_type"] = draft.identifierType
            }
            draft.password.takeIf { it.isNotEmpty() }?.let { secret["password"] = it }
            draft.otpSecret
                .trim()
                .takeIf { it.isNotEmpty() }
                ?.let { secret["otp_secret"] = it }
        }

        "payment" -> {
            putIfTyped(secret, "card_number", draft.cardNumber.replace("\\s+".toRegex(), ""))
            putIfTyped(secret, "cardholder_name", draft.cardName.trim())
            putIfTyped(secret, "exp_month", draft.expMonth.trim())
            putIfTyped(secret, "exp_year", draft.expYear.trim())
            draft.cvc.takeIf { it.isNotEmpty() }?.let { secret["cvc"] = it }
            putIfTyped(secret, "billing_postal_code", draft.billingPostal.trim())
        }

        "address" -> {
            putIfTyped(secret, "address_line1", draft.line1.trim())
            putIfTyped(secret, "address_line2", draft.line2.trim())
            putIfTyped(secret, "city", draft.city.trim())
            putIfTyped(secret, "state", draft.state.trim())
            putIfTyped(secret, "postal_code", draft.postalCode.trim())
            putIfTyped(secret, "country", draft.country.trim())
        }
    }

    val params =
        VaultUpdateParams(
            id = item.id,
            label = label.takeIf { it != draft.initialLabel },
            origin = origin.takeIf { it.isNotEmpty() && it != draft.initialOrigin },
            secret = secret.takeIf { it.isNotEmpty() }?.toJsonObject(),
        )
    return VaultEditBuild.Ready(
        params = params,
        secrets = secret.values.filter { it.isNotEmpty() },
    )
}

internal fun isVaultOrigin(value: String): Boolean {
    val schemeSep = value.indexOf("://")
    if (schemeSep <= 0) return false
    val host =
        value
            .substring(schemeSep + 3)
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
    return host.isNotBlank() && !host.startsWith(':') && !host.endsWith(':')
}

/** Drop secret values the client just sent before any error text reaches the UI or a log. */
internal fun scrubVaultSecrets(
    text: String?,
    secrets: Collection<String>,
): String? {
    val source = text?.takeIf { it.isNotBlank() } ?: return null
    val needles = secrets.filter { it.isNotEmpty() }.distinct().sortedByDescending { it.length }
    if (needles.isEmpty()) return source
    var out = source
    for (secret in needles) {
        out = out.replace(secret, "[redacted]")
    }
    if (needles.any { it in out }) return null
    return out
}

private fun putIfTyped(
    secret: MutableMap<String, String>,
    key: String,
    value: String,
) {
    if (value.isNotEmpty()) secret[key] = value
}

private fun Map<String, String>.toJsonObject(): JsonObject =
    JsonObject(mapValues { (_, value) -> JsonPrimitive(value) })
