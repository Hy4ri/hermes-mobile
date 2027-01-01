package com.m57.hermescontrol.assistant.panel

import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.ProfilesResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.ProfileAvatarAssets
import com.m57.hermescontrol.data.ws.contract.HermesRpcCaller
import com.m57.hermescontrol.data.ws.contract.ProfilesGetAssetParams
import com.m57.hermescontrol.data.ws.contract.ProfilesListParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.notification.savedGatewayCredentials
import com.m57.hermescontrol.profilelock.ProfileLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.decodeFromJsonElement

private const val OTHER_GATEWAY_TIMEOUT_MS = 8_000L
private const val PROFILES_PATH = "api/profiles"

internal fun selectedPanelAgent(): PanelAgentRef? = AuthManager.currentDataScope()?.agentRef()

internal fun lockedPanelAgent(): PanelAgentRef? =
    ProfileLock.state.value.target?.let {
        PanelAgentRef(it.connectionProfileId ?: AuthManager.DEFAULT_PROFILE_ID, it.profileName)
    }

/** The agent the panel opens first. */
internal fun initialPanelAgent(): PanelAgentRef? {
    if (ProfileLock.isLocked) return lockedPanelAgent()
    val saved = AuthManager.getConnectionProfiles().mapTo(HashSet()) { it.id }
    return AuthManager.getAssistantPanelAgent()?.takeIf { it.connectionProfileId in saved } ?: selectedPanelAgent()
}

/** Checks that need no network and no credentials beyond "is one stored". */
internal fun panelAgentRefusal(agent: PanelAgentRef): PanelProblem? =
    when {
        !ProfileLock.allowsActiveProfile(agent.profileName) || !allowsConnection(agent.connectionProfileId) -> {
            PanelProblem.PROFILE_LOCKED
        }

        AuthManager.getConnectionProfiles().none { it.id == agent.connectionProfileId } -> {
            PanelProblem.AGENT_MISSING
        }

        AuthManager.getProfileToken(agent.connectionProfileId).isNullOrBlank() -> {
            PanelProblem.SIGNED_OUT
        }

        else -> {
            null
        }
    }

// A lock made on the unnamed default connection stores null for it.
private fun allowsConnection(id: String): Boolean =
    ProfileLock.allowsConnection(id) || (id == AuthManager.DEFAULT_PROFILE_ID && ProfileLock.allowsConnection(null))

/**
 * Moves the whole app to [agent]. The coordinator wipes the open chat before it dials, so nothing of the previous
 * agent is left when the new connection is ready.
 */
internal suspend fun switchToPanelAgent(
    agent: PanelAgentRef,
    mayDial: () -> Boolean,
): Boolean =
    ProfileSwitchCoordinator.switchAgent(agent.connectionProfileId, agent.profileName, mayDial) &&
        selectedPanelAgent() == agent

/** The selected gateway's agents with their Bot Chats. Only the socket's roster carries those. */
internal suspend fun loadPanelRoster(): List<ProfileInfo> {
    val element = HermesWsClient.call(RpcMethods.PROFILES_LIST, ProfilesListParams, suppressErrorEvent = true)
    val profiles = OkHttpProvider.json.decodeFromJsonElement<ProfilesResponse>(element).profiles
    return ProfileAvatarAssets.enrich(profiles) { name ->
        val asset =
            HermesRpcCaller.call(
                RpcMethods.PROFILES_GET_ASSET,
                ProfilesGetAssetParams(name = name, asset = "avatar"),
            )
        ProfileAvatarAssets.dataUrlOrNull(asset.found, asset.mime, asset.size, asset.data)
    }
}

/**
 * The agents of every saved gateway that is not selected, read with that gateway's own stored sign-in. A gateway
 * that is signed out, offline or behind an SSH tunnel still gets a row for its default agent.
 */
internal suspend fun loadOtherGatewayAgents(): List<PanelAgent> {
    if (ProfileLock.isLocked) return emptyList()
    val selected = selectedPanelAgent()?.connectionProfileId
    return coroutineScope {
        AuthManager
            .getConnectionProfiles()
            .filter { it.id != selected }
            .map { gateway ->
                async {
                    val signedIn = !AuthManager.getProfileToken(gateway.id).isNullOrBlank()
                    val roster = if (signedIn) readRoster(gateway) else null
                    if (roster.isNullOrEmpty()) {
                        listOf(describePanelAgent(PanelAgentRef(gateway.id, AuthManager.DEFAULT_PROFILE_ID)))
                    } else {
                        panelRows(gateway.id, roster)
                    }
                }
            }.awaitAll()
            .flatten()
    }
}

private suspend fun readRoster(gateway: ConnectionProfile): List<ProfileInfo>? =
    try {
        withTimeoutOrNull(OTHER_GATEWAY_TIMEOUT_MS) {
            val endpoint = ServerEndpoint.parseForBuild(gateway.baseUrl ?: return@withTimeoutOrNull null)
            val credentials =
                savedGatewayCredentials(gateway, endpoint, PROFILES_PATH) ?: return@withTimeoutOrNull null
            val scope =
                DataScope(
                    connectionProfileId = gateway.id,
                    baseUrl = endpoint.baseUrl.toString(),
                    activeProfileId = AuthManager.DEFAULT_PROFILE_ID,
                    inMemoryAuthGeneration = AuthManager.authGenerationFlow.value,
                )
            ApiClient
                .createScopedService(scope, credentials.token, credentials.cookies, OTHER_GATEWAY_TIMEOUT_MS)
                .getProfiles()
                .takeIf { it.isSuccessful }
                ?.body()
                ?.profiles
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

internal fun panelRows(
    gatewayId: String,
    roster: List<ProfileInfo>,
): List<PanelAgent> {
    val hidden = AuthManager.getHiddenProfiles().toSet()
    val selected = selectedPanelAgent()
    return roster
        .filter { PanelAgentRef(gatewayId, it.name) == selected || (it.name !in hidden && !it.isHidden) }
        .map { profile ->
            describePanelAgent(PanelAgentRef(gatewayId, profile.name), profile)
        }
}

internal fun describePanelAgent(
    ref: PanelAgentRef,
    profile: ProfileInfo? = null,
): PanelAgent {
    val gateways = AuthManager.getConnectionProfiles()
    return PanelAgent(
        ref = ref,
        name = panelAgentName(ref, profile),
        gatewayName = gateways.firstOrNull { it.id == ref.connectionProfileId }?.name.takeIf { gateways.size > 1 },
        avatar = profile?.displayAvatarMeta?.copy(shape = "circle"),
        signedIn = !AuthManager.getProfileToken(ref.connectionProfileId).isNullOrBlank(),
    )
}

/**
 * The name the user gave the agent on this phone, else its Bots screen title, else the drawer's name for it. A
 * display name copied from the machine is skipped, because it names the computer and not the agent.
 */
private fun panelAgentName(
    ref: PanelAgentRef,
    profile: ProfileInfo?,
): String =
    AgentDisplayName.custom(ref.connectionProfileId, ref.profileName)
        ?: profile?.botMeta()?.title?.takeIf { it.isNotBlank() }
        ?: profile?.display_name?.takeIf { it.isNotBlank() && profile.display_name_from_machine != true }
        ?: AgentDisplayName.resolve(ref.connectionProfileId, ref.profileName)
