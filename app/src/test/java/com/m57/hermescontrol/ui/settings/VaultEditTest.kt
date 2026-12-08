package com.m57.hermescontrol.ui.settings

import com.m57.hermescontrol.data.model.VaultItem
import com.m57.hermescontrol.data.model.VaultSource
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.VaultGateway
import com.m57.hermescontrol.data.ws.contract.VaultUpdateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** #1147: a one-field edit must leave every other stored field untouched, including secrets. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalSerializationApi::class)
class VaultEditTest {
    private val dispatcher = StandardTestDispatcher()
    private val gateway = FakeVaultGateway()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun labelOnlyEditOmitsEveryOtherField() {
        val item = loginItem()
        val built = buildVaultUpdate(item, vaultEditDraft(item).copy(label = "GitHub work"))
        val ready = built as VaultEditBuild.Ready
        assertEquals("vault_1", ready.params.id)
        assertEquals("GitHub work", ready.params.label)
        assertNull(ready.params.origin)
        assertNull(ready.params.secret)
        assertNull(ready.params.profile)
        assertTrue(ready.secrets.isEmpty())

        val stored = storedLogin(otp = "JBSWY3DPEHPK3PXP")
        val merged = applyUpdate(stored, ready.params)
        assertEquals("GitHub work", merged.label)
        assertEquals(stored.origin, merged.origin)
        assertEquals(stored.identifier, merged.identifier)
        assertEquals(stored.identifierType, merged.identifierType)
        assertEquals(stored.secret, merged.secret)
    }

    @Test
    fun passwordOnlyEditKeepsOtpAndMetadata() {
        val item = loginItem(hasOtp = true)
        val built =
            buildVaultUpdate(
                item,
                vaultEditDraft(item).copy(password = "rotated-secret"),
            ) as VaultEditBuild.Ready
        assertNull(readyLabel(built))
        assertNull(built.params.origin)
        assertEquals(setOf("password"), built.params.secret?.keys)
        assertEquals(
            "rotated-secret",
            built.params.secret
                ?.get("password")
                ?.jsonPrimitive
                ?.content,
        )
        assertFalse(
            built.params.secret
                .toString()
                .contains("otp"),
        )

        val stored = storedLogin(otp = "JBSWY3DPEHPK3PXP")
        val merged = applyUpdate(stored, built.params)
        assertEquals("rotated-secret", merged.secret["password"])
        assertEquals("JBSWY3DPEHPK3PXP", merged.secret["otp_secret"])
        assertEquals(stored.label, merged.label)
        assertEquals(stored.origin, merged.origin)
        assertEquals(stored.identifier, merged.identifier)
        assertEquals(stored.identifierType, merged.identifierType)
    }

    @Test
    fun blankPasswordAndBlankOtpAreOmittedSoTheSavedValuesStay() {
        val item = loginItem(hasOtp = true)
        val built =
            buildVaultUpdate(
                item,
                vaultEditDraft(item).copy(label = "Renamed", password = "", otpSecret = "   "),
            ) as VaultEditBuild.Ready
        assertNull(built.params.secret)
        val stored = storedLogin(otp = "JBSWY3DPEHPK3PXP")
        val merged = applyUpdate(stored, built.params)
        assertEquals("saved-password", merged.secret["password"])
        assertEquals("JBSWY3DPEHPK3PXP", merged.secret["otp_secret"])
        assertEquals("Renamed", merged.label)
    }

    @Test
    fun addressLineEditDoesNotClearTheOtherLine() {
        val item = addressItem()
        val built =
            buildVaultUpdate(
                item,
                vaultEditDraft(item).copy(line1 = "9 New St", line2 = ""),
            ) as VaultEditBuild.Ready
        assertEquals(setOf("address_line1"), built.params.secret?.keys)
        val stored =
            StoredVault(
                id = item.id,
                label = item.label,
                origin = item.origin,
                identifier = null,
                identifierType = null,
                secret = mapOf("address_line1" to "1 Old St", "address_line2" to "Apt 2", "city" to "Salt"),
            )
        val merged = applyUpdate(stored, built.params)
        assertEquals("9 New St", merged.secret["address_line1"])
        assertEquals("Apt 2", merged.secret["address_line2"])
        assertEquals("Salt", merged.secret["city"])
    }

    @Test
    fun wireEncodingOmitsNullFieldsAndKeepsSecretKeys() {
        val json =
            Json {
                encodeDefaults = false
                namingStrategy = JsonNamingStrategy.SnakeCase
            }
        val params =
            VaultUpdateParams(
                id = "vault_1",
                secret =
                    JsonObject(
                        mapOf("otp_secret" to JsonPrimitive("SEEDVALUE")),
                    ),
            )
        val encoded = json.encodeToJsonElement(VaultUpdateParams.serializer(), params).jsonObject
        assertEquals(setOf("id", "secret"), encoded.keys)
        assertEquals(
            "SEEDVALUE",
            encoded
                .getValue("secret")
                .jsonObject
                .getValue("otp_secret")
                .jsonPrimitive.content,
        )
        assertFalse(encoded.toString().contains("label"))
        assertFalse(encoded.toString().contains("origin"))
        assertFalse(encoded.toString().contains("profile"))
    }

    @Test
    fun externalItemsAreNotEditable() {
        val external = loginItem().copy(backend = "bitwarden")
        assertFalse(vaultItemEditable(external, updateSupported = true))
        assertTrue(buildVaultUpdate(external, vaultEditDraft(external)) is VaultEditBuild.Invalid)
    }

    @Test
    fun openingTheVaultDoesNotCallUpdate() {
        gateway.items = listOf(loginItem(), loginItem().copy(id = "ext", backend = "1password"))
        val vm = SettingsVaultViewModel(gateway, dispatcher)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, gateway.updateCalls)
        assertEquals(2, vm.uiState.value.items.size)
        assertTrue(vm.uiState.value.updateSupported)
        assertNull(vm.uiState.value.editDraft)
    }

    @Test
    fun viewModelLabelEditSendsOnlyTheChangedField() {
        val item = loginItem()
        gateway.items = listOf(item)
        val vm = SettingsVaultViewModel(gateway, dispatcher)
        dispatcher.scheduler.advanceUntilIdle()
        vm.beginEdit(item)
        vm.updateEditDraft(
            vm.uiState.value.editDraft!!
                .copy(label = "Renamed"),
        )
        vm.saveEdit()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, gateway.updateCalls)
        val sent = gateway.updates.single()
        assertEquals("vault_1", sent.id)
        assertEquals("Renamed", sent.label)
        assertNull(sent.origin)
        assertNull(sent.secret)
        assertNull(vm.uiState.value.editDraft)
        assertEquals(VaultNotice.Saved, vm.uiState.value.notice)
    }

    @Test
    fun unknownMethodKeepsThePageOpenAndStopsOfferingEdit() {
        val item = loginItem()
        gateway.items = listOf(item)
        gateway.updateError = HermesWsClient.HermesRpcException("Method not found", code = -32601)
        val vm = SettingsVaultViewModel(gateway, dispatcher)
        dispatcher.scheduler.advanceUntilIdle()
        vm.beginEdit(item)
        vm.updateEditDraft(
            vm.uiState.value.editDraft!!
                .copy(label = "Renamed"),
        )
        vm.saveEdit()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(listOf(item), vm.uiState.value.items)
        assertEquals(
            VaultEditError.Unsupported,
            vm.uiState.value.editDraft
                ?.error,
        )
        assertFalse(vm.uiState.value.updateSupported)
        assertFalse(vaultItemEditable(item, vm.uiState.value.updateSupported))
        vm.saveEdit()
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, gateway.updateCalls)
    }

    @Test
    fun errorTextDoesNotKeepTheSecretTheClientSent() {
        val item = loginItem()
        gateway.items = listOf(item)
        gateway.updateError = HermesWsClient.HermesRpcException("rejected rotated-secret value")
        val vm = SettingsVaultViewModel(gateway, dispatcher)
        dispatcher.scheduler.advanceUntilIdle()
        vm.beginEdit(item)
        vm.updateEditDraft(
            vm.uiState.value.editDraft!!
                .copy(password = "rotated-secret"),
        )
        vm.saveEdit()
        dispatcher.scheduler.advanceUntilIdle()
        val failed =
            vm.uiState.value.editDraft
                ?.error as VaultEditError.Failed
        assertEquals("rejected [redacted] value", failed.safeMessage)
        assertFalse(failed.safeMessage!!.contains("rotated-secret"))
    }

    @Test
    fun externalEditIsRefusedWithoutACall() {
        val external = loginItem().copy(id = "bw", backend = "bitwarden")
        gateway.items = listOf(external)
        val vm = SettingsVaultViewModel(gateway, dispatcher)
        dispatcher.scheduler.advanceUntilIdle()
        vm.beginEdit(external)
        assertNull(vm.uiState.value.editDraft)
        assertEquals(VaultNotice.ReadOnly, vm.uiState.value.notice)
        assertEquals(0, gateway.updateCalls)
    }

    private fun readyLabel(built: VaultEditBuild.Ready): String? = built.params.label

    private fun loginItem(hasOtp: Boolean = false) =
        VaultItem(
            id = "vault_1",
            backend = "local",
            kind = "login",
            label = "GitHub",
            origin = "https://github.com",
            identifierType = "email",
            identifier = "m57@example.com",
            hasOtp = hasOtp,
        )

    private fun addressItem() =
        VaultItem(
            id = "vault_addr",
            backend = "local",
            kind = "address",
            label = "Home",
            origin = null,
        )

    private fun storedLogin(otp: String? = null) =
        StoredVault(
            id = "vault_1",
            label = "GitHub",
            origin = "https://github.com",
            identifier = "m57@example.com",
            identifierType = "email",
            secret =
                buildMap {
                    put("password", "saved-password")
                    if (otp != null) put("otp_secret", otp)
                },
        )

    /** Same merge `VaultStore.update_item` does: a missing key keeps the stored value. */
    private fun applyUpdate(
        stored: StoredVault,
        params: VaultUpdateParams,
    ): StoredVault {
        val secret = stored.secret.toMutableMap()
        params.secret?.forEach { (key, value) ->
            val text = value.jsonPrimitive.content
            if (text.isEmpty()) {
                if (key == "identifier" || key == "password") secret[key] = "" else secret.remove(key)
            } else {
                secret[key] = text
            }
        }
        return stored.copy(
            label = params.label ?: stored.label,
            origin = params.origin ?: stored.origin,
            identifier = secret["identifier"] ?: stored.identifier,
            identifierType = secret["identifier_type"] ?: stored.identifierType,
            secret = secret - "identifier" - "identifier_type",
        )
    }

    private data class StoredVault(
        val id: String,
        val label: String,
        val origin: String?,
        val identifier: String?,
        val identifierType: String?,
        val secret: Map<String, String>,
    )

    private class FakeVaultGateway : VaultGateway {
        var items: List<VaultItem> = emptyList()
        val updates = mutableListOf<VaultUpdateParams>()
        var updateError: Exception? = null
        var updateCalls = 0

        override suspend fun getSources(): List<VaultSource> = emptyList()

        override suspend fun setSourceEnabled(
            name: String,
            enabled: Boolean,
        ): Boolean = enabled

        override suspend fun unlockSource(
            name: String,
            password: String,
        ): Boolean = true

        override suspend fun lockSource(name: String?): Boolean = true

        override suspend fun listItems(): List<VaultItem> = items

        override suspend fun updateItem(params: VaultUpdateParams): String {
            updateCalls += 1
            updates += params
            updateError?.let { throw it }
            return params.id.orEmpty()
        }
    }
}
