package com.m57.hermescontrol.data.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class McpServerParsingTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `servers decode tools as null, list, or filter object`() {
        val body =
            """{"servers":[
              {"name":"a","enabled":true,"tools":null},
              {"name":"b","enabled":true,"tools":["x","y"]},
              {"name":"c","enabled":true,"tools":{"exclude":["docs","*_radar*"]}},
              {"name":"d","enabled":true,"tools":{"include":["one","two","three"]}}
            ]}"""
        val servers = json.decodeFromString<McpServersResponse>(body).servers
        assertEquals(listOf<Int?>(null, 2, null, 3), servers.map { it.toolCount })
    }
}
