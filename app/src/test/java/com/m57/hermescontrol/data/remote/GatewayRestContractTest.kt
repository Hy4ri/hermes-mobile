package com.m57.hermescontrol.data.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import java.io.File
import java.lang.reflect.Method

/**
 * Full-app HTTP/REST contract checks against the vendored `rest-routes.json` snapshot
 * extracted from `NousResearch/hermes-agent` (`scripts/sync-gateway-contract.sh`).
 *
 * Covers every Retrofit endpoint in [HermesApiService] and [KanbanApiService] (Sessions, Kanban,
 * Cron, Skills, MCP, Channels, Keys, Analytics, Settings, Memory, Model, Profiles, Files, Audio)
 * plus every raw `endpoint.resolve("api/..." | "auth/...")` caller in widgets, notifications,
 * shortcuts, and auth flows.
 */
class GatewayRestContractTest {
    private data class BackendRoute(
        val method: String,
        val path: String,
        val normalizedPath: String,
        val source: String,
    )

    private val backendRoutes: List<BackendRoute> by lazy {
        val stream =
            requireNotNull(
                GatewayRestContractTest::class.java.getResourceAsStream("/gateway-contract/rest-routes.json"),
            ) {
                "gateway-contract/rest-routes.json missing from test resources"
            }
        val root = Json.parseToJsonElement(stream.bufferedReader().use { it.readText() }).jsonObject
        root["routes"]!!.jsonArray.map { el ->
            val obj = el.jsonObject
            BackendRoute(
                method = obj["method"]!!.jsonPrimitive.content.uppercase(),
                path = obj["path"]!!.jsonPrimitive.content,
                normalizedPath = obj["normalized_path"]!!.jsonPrimitive.content,
                source = obj["source"]!!.jsonPrimitive.content,
            )
        }
    }

    private val backendRouteIndex: Set<Pair<String, String>> by lazy {
        backendRoutes.map { it.method to it.normalizedPath }.toSet()
    }

    private val backendPathsOnly: Set<String> by lazy {
        backendRoutes.map { it.normalizedPath }.toSet()
    }

    @Test
    fun restRoutesSnapshotIsValidAndPopulated() {
        assertTrue("Expected >= 100 backend REST routes, got ${backendRoutes.size}", backendRoutes.size >= 100)
        assertTrue(
            "Expected GET /api/status in rest-routes.json",
            ("GET" to "/api/status") in backendRouteIndex,
        )
        assertTrue(
            "Expected POST /auth/password-login in rest-routes.json",
            ("POST" to "/auth/password-login") in backendRouteIndex,
        )
        assertTrue(
            "Expected Kanban plugin routes in rest-routes.json",
            backendPathsOnly.any { it.startsWith("/api/plugins/kanban/") },
        )
    }

    @Test
    fun everyRetrofitEndpointMatchesBackendRestRoutes() {
        val services = listOf(HermesApiService::class.java, KanbanApiService::class.java)
        val missing = mutableListOf<String>()
        val pathParamProblems = mutableListOf<String>()
        val seenTracked = mutableSetOf<String>()
        var checkedCount = 0

        for (service in services) {
            for (method in service.declaredMethods.sortedBy { it.name }) {
                val (httpMethod, rawPath) = extractRetrofitRoute(method) ?: continue
                checkedCount++

                val pathWithoutQuery = rawPath.substringBefore('?')
                val normalized = normalizePath(pathWithoutQuery)

                // Verify @Path annotations match placeholders in the Retrofit URL template.
                val placeholders = PLACEHOLDER_RE.findAll(pathWithoutQuery).map { it.groupValues[1] }.toSet()
                val pathAnnotations =
                    method.parameterAnnotations
                        .flatMap { it.toList() }
                        .filterIsInstance<Path>()
                        .map { it.value }
                        .toSet()
                val missingAnnotation = placeholders - pathAnnotations
                val unusedAnnotation = pathAnnotations - placeholders
                if (missingAnnotation.isNotEmpty() || unusedAnnotation.isNotEmpty()) {
                    pathParamProblems +=
                        "${service.simpleName}.${method.name} ($httpMethod $rawPath): " +
                        "missing @Path=$missingAnnotation unused @Path=$unusedAnnotation"
                }

                // Skip external/third-party plugins not shipped inside NousResearch/hermes-agent.
                if (EXTERNAL_PLUGIN_PREFIXES.any { normalized.startsWith(it) }) continue

                val routeKey = "$httpMethod $normalized"
                if ((httpMethod to normalized) !in backendRouteIndex) {
                    if (routeKey in TRACKED_RETROFIT_GAPS) {
                        seenTracked += routeKey
                    } else {
                        val samePathMethods =
                            backendRoutes
                                .filter { it.normalizedPath == normalized }
                                .map { it.method }
                                .distinct()
                                .sorted()
                        val hint =
                            if (samePathMethods.isNotEmpty()) {
                                " (path exists for $samePathMethods, not $httpMethod)"
                            } else {
                                ""
                            }
                        missing += "${service.simpleName}.${method.name}: $httpMethod $rawPath -> $normalized$hint"
                    }
                }
            }
        }

        val stale = (TRACKED_RETROFIT_GAPS.keys - seenTracked).sorted()
        assertTrue("Expected >= 200 Retrofit endpoints, checked only $checkedCount", checkedCount >= 200)
        val failures =
            buildList {
                if (pathParamProblems.isNotEmpty()) {
                    add("Retrofit @Path mismatches (${pathParamProblems.size}):")
                    addAll(pathParamProblems.map { "  - $it" })
                }
                if (missing.isNotEmpty()) {
                    add("Retrofit endpoints missing from backend rest-routes.json (${missing.size}):")
                    addAll(missing.map { "  - $it" })
                }
                if (stale.isNotEmpty()) {
                    add("Stale TRACKED_RETROFIT_GAPS entries (fixed; remove them):")
                    addAll(stale.map { "  - $it (${TRACKED_RETROFIT_GAPS[it]})" })
                }
            }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun everyRawHttpEndpointResolvePathMatchesBackendRestRoutes() {
        val root = mainSourceRoot()
        val missing = mutableListOf<String>()
        val seenTracked = mutableSetOf<String>()
        var checked = 0

        root
            .walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.path }
            .forEach { file ->
                val rel = file.relativeTo(root).path
                val text = file.readText()
                ENDPOINT_RESOLVE_RE.findAll(text).forEach { match ->
                    val raw = match.groupValues[1]
                    val pathWithoutQuery = raw.substringBefore('?')
                    val normalized = normalizePath(pathWithoutQuery)
                    if (!normalized.startsWith("/api/") && !normalized.startsWith("/auth/")) return@forEach
                    if (normalized in NON_HTTP_ROUTES) return@forEach
                    if (EXTERNAL_PLUGIN_PREFIXES.any { normalized.startsWith(it) }) return@forEach
                    checked++
                    if (normalized !in backendPathsOnly) {
                        if (normalized in TRACKED_RAW_HTTP_GAPS) {
                            seenTracked += normalized
                        } else {
                            val line = text.substring(0, match.range.first).count { it == '\n' } + 1
                            missing += "$rel:$line: endpoint.resolve(\"$raw\") -> $normalized not in rest-routes.json"
                        }
                    }
                }
            }

        val stale = (TRACKED_RAW_HTTP_GAPS.keys - seenTracked).sorted()
        stale.forEach { path ->
            missing += "Stale TRACKED_RAW_HTTP_GAPS entry '$path' (${TRACKED_RAW_HTTP_GAPS[path]}): remove it"
        }

        assertTrue("Expected to discover raw endpoint.resolve(...) calls", checked > 0)
        assertTrue(
            "Raw HTTP paths missing from backend rest-routes.json (${missing.size}):\n" +
                missing.joinToString("\n"),
            missing.isEmpty(),
        )
    }

    private fun extractRetrofitRoute(method: Method): Pair<String, String>? {
        method.getAnnotation(GET::class.java)?.let { return "GET" to it.value }
        method.getAnnotation(POST::class.java)?.let { return "POST" to it.value }
        method.getAnnotation(PUT::class.java)?.let { return "PUT" to it.value }
        method.getAnnotation(PATCH::class.java)?.let { return "PATCH" to it.value }
        method.getAnnotation(DELETE::class.java)?.let { return "DELETE" to it.value }
        method.getAnnotation(HTTP::class.java)?.let { return it.method.uppercase() to it.path }
        return null
    }

    private fun normalizePath(path: String): String {
        val trimmed = "/" + path.trim().trimStart('/')
        val collapsed = trimmed.replace(MULTI_SLASH_RE, "/")
        val noTrailing = if (collapsed.length > 1 && collapsed.endsWith("/")) collapsed.dropLast(1) else collapsed
        return PLACEHOLDER_RE.replace(noTrailing, "{}")
    }

    private fun mainSourceRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        val direct = File(cwd, "src/main/java")
        if (direct.isDirectory) return direct
        val nested = File(cwd, "app/src/main/java")
        if (nested.isDirectory) return nested
        error("Could not locate app/src/main/java from user.dir=${cwd.absolutePath}")
    }

    private companion object {
        val PLACEHOLDER_RE = Regex("""\{([^}:]+)(?::[^}]+)?\}""")
        val MULTI_SLASH_RE = Regex("""/{2,}""")
        val ENDPOINT_RESOLVE_RE = Regex("""endpoint\.resolve\(\s*"([^"$]+)"\s*\)""")

        val NON_HTTP_ROUTES = setOf("/api/ws")

        /** Third-party / separate-repo plugins not shipped inside NousResearch/hermes-agent. */
        val EXTERNAL_PLUGIN_PREFIXES =
            setOf(
                "/api/plugins/hermes-mobile-app-connector/",
            )

        /**
         * Open, issue-tracked Retrofit route gaps. Any entry that stops failing breaks CI
         * so it must be removed as soon as the issue is fixed.
         */
        val TRACKED_RETROFIT_GAPS =
            mapOf(
                "GET /api/sessions/activity" to
                    "#2057: SessionActivityWidget calls nonexistent backend route",
                "GET /api/analytics/usage/lifetime" to
                    "#2057: AnalyticsWidgetLifecycle calls nonexistent backend route",
            )

        /**
         * Open, issue-tracked raw HTTP path gaps. Any entry that stops failing breaks CI
         * so it must be removed as soon as the issue is fixed.
         */
        val TRACKED_RAW_HTTP_GAPS =
            mapOf(
                "/api/sessions/activity" to
                    "#2057: SessionActivityWidget endpoint.resolve(\"api/sessions/activity\")",
            )
    }
}
