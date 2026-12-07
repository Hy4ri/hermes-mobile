package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.model.SubagentListItem
import com.m57.hermescontrol.data.model.SubagentTailResponse
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SessionIdParams
import com.m57.hermescontrol.data.ws.contract.SubagentTailParams
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentRepositoryTest {
    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun listSubagentsPreservesSuppressedErrorsAndDecodesResult() {
        val captured = slot<SessionIdParams>()
        mockkObject(HermesWsClient)
        coEvery { HermesWsClient.call(RpcMethods.SUBAGENT_LIST, capture(captured), any(), true) } returns
            buildJsonObject { put("subagents", kotlinx.serialization.json.buildJsonArray { }) }

        val response = runBlocking { SubagentRepository.listSubagents("s1") }

        assertEquals(SessionIdParams("s1"), captured.captured)
        assertNotNull(response)
        assertTrue(response?.subagents?.isEmpty() == true)
    }

    @Test
    fun tailSubagentSendsExactlySessionIdAndSubagentId() {
        // #1379: the contract forbids extra keys (max_bytes) and requires session_id.
        val captured = slot<SubagentTailParams>()
        mockkObject(HermesWsClient)
        coEvery { HermesWsClient.call(RpcMethods.SUBAGENT_TAIL, capture(captured), any(), true) } returns
            buildJsonObject { put("subagent_id", "sub-1") }

        runBlocking { SubagentRepository.tailSubagent("s1", "sub-1") }

        assertEquals(SubagentTailParams("s1", "sub-1"), captured.captured)
    }

    @Test
    fun tailSubagentSkipsTheCallWhenAnIdIsBlank() {
        mockkObject(HermesWsClient)
        runBlocking {
            assertNull(SubagentRepository.tailSubagent("", "sub-1"))
            assertNull(SubagentRepository.tailSubagent("s1", " "))
        }
        coVerify(exactly = 0) { HermesWsClient.call(RpcMethods.SUBAGENT_TAIL, any(), any(), any()) }
    }

    @Test
    fun testSubagentTailResponse_decoding_gatewayTextVariant() {
        val map =
            mapOf(
                "subagent_id" to "sub-001",
                "available" to true,
                "text" to "Streaming subagent output line 1\nLine 2\n",
                "truncated" to true,
            )

        val response = SubagentRepository.decode<SubagentTailResponse>(map)
        assertNotNull(response)
        assertEquals("sub-001", response?.subagentId)
        assertEquals(true, response?.available)
        assertEquals("Streaming subagent output line 1\nLine 2\n", response?.content())
        assertTrue(response?.truncated == true)
    }

    @Test
    fun testSubagentTailResponse_decoding_contractTailVariant() {
        val map =
            mapOf(
                "subagent_id" to "sub-002",
                "tail" to "Contract tail output snippet",
                "bytes_read" to 4096L,
            )

        val response = SubagentRepository.decode<SubagentTailResponse>(map)
        assertNotNull(response)
        assertEquals("sub-002", response?.subagentId)
        assertEquals("Contract tail output snippet", response?.content())
        assertEquals(4096L, response?.bytesRead)
        assertFalse(response?.truncated == true)
    }

    @Test
    fun testDecode_handlesNullResult() {
        val response = SubagentRepository.decode<SubagentListItem>(null)
        assertNull(response)
    }
}
