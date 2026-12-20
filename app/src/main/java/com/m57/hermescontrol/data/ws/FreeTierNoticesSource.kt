package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.model.FreeTierNotice
import com.m57.hermescontrol.data.model.FreeTierNoticePlacement
import com.m57.hermescontrol.data.model.FreeTierStatusResult
import com.m57.hermescontrol.data.model.validActiveNotices
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.ws.contract.FreeTierStatusParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SilentHermesRpcCaller
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonElement

/**
 * Fetches and holds backend-authored `free_tier.status.notices` (v1.0.8 #167739).
 *
 * Dormant by default: local / self-hosted gateways without `free_tier.status` (`-32601`)
 * leave both placements empty with zero UX noise.
 */
class FreeTierNoticesSource(
    private val caller: TypedRpcCaller = SilentHermesRpcCaller,
) {
    private val _notices = MutableStateFlow<List<FreeTierNotice>>(emptyList())
    val notices: StateFlow<List<FreeTierNotice>> = _notices.asStateFlow()

    private val _dismissedIds = MutableStateFlow<Set<String>>(emptySet())
    val dismissedIds: StateFlow<Set<String>> = _dismissedIds.asStateFlow()

    @Volatile
    private var unsupported = false

    fun reset() {
        unsupported = false
        _notices.value = emptyList()
        _dismissedIds.value = emptySet()
    }

    fun dismiss(noticeId: String) {
        _dismissedIds.update { it + noticeId }
    }

    suspend fun refresh() {
        if (unsupported) return
        try {
            val raw: JsonElement = caller.call(RpcMethods.FREE_TIER_STATUS, FreeTierStatusParams())
            val status = OkHttpProvider.json.decodeFromJsonElement(FreeTierStatusResult.serializer(), raw)
            _notices.value = status.notices.orEmpty().validActiveNotices()
        } catch (e: CancellationException) {
            throw e
        } catch (e: HermesWsClient.HermesRpcException) {
            if (e.code == JSON_RPC_METHOD_NOT_FOUND) {
                unsupported = true
                _notices.value = emptyList()
            }
        } catch (_: Exception) {
            // Non-critical notice feed: never fail chat load on parse/network error.
        }
    }

    fun activeLimitCard(
        all: List<FreeTierNotice> = _notices.value,
        dismissed: Set<String> = _dismissedIds.value,
    ): FreeTierNotice? =
        all.firstOrNull {
            it.placement == FreeTierNoticePlacement.LIMIT_CARD &&
                (it.dismissible != true || it.id !in dismissed)
        }

    fun activeTrayNotice(
        all: List<FreeTierNotice> = _notices.value,
        dismissed: Set<String> = _dismissedIds.value,
    ): FreeTierNotice? =
        all.firstOrNull {
            it.placement == FreeTierNoticePlacement.TRAY &&
                (it.dismissible != true || it.id !in dismissed)
        }

    companion object {
        private const val JSON_RPC_METHOD_NOT_FOUND = -32601
    }
}
