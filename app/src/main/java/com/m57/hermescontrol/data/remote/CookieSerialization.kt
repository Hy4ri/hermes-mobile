package com.m57.hermescontrol.data.remote

import okhttp3.Cookie
import okhttp3.HttpUrl

/**
 * Wire format for a persisted [Cookie].
 *
 * OkHttp's [Cookie] is not itself serializable, so we project its immutable
 * fields into this flat holder. `sameSite` is nullable in newer OkHttp
 * versions — default to null on decode so older payloads still load.
 */
@kotlinx.serialization.Serializable
data class CookieHolder(
    val name: String,
    val value: String,
    val expiresAt: Long,
    val domain: String,
    val path: String,
    val secure: Boolean,
    val httpOnly: Boolean,
    val hostOnly: Boolean,
    val sameSite: String? = null,
)

/** Project a [Cookie] into its serializable form. */
fun Cookie.serialize(): CookieHolder =
    CookieHolder(
        name = name,
        value = value,
        expiresAt = expiresAt,
        domain = domain,
        path = path,
        secure = secure,
        httpOnly = httpOnly,
        hostOnly = hostOnly,
        sameSite = sameSite,
    )

/** Rebuild a [Cookie] from a [CookieHolder]. */
fun CookieHolder.toCookie(): Cookie? =
    runCatching {
        Cookie
            .Builder()
            .name(name)
            .value(value)
            .expiresAt(expiresAt)
            .apply { if (hostOnly) hostOnlyDomain(domain) else domain(domain) }
            .path(path)
            .also { if (secure) it.secure() }
            .also { if (httpOnly) it.httpOnly() }
            .also { if (sameSite != null) it.sameSite(sameSite) }
            .build()
    }.getOrNull()

/**
 * Wrap a raw `hermes_session_at` value (the pre-#470 single-string session
 * cookie) in the jar's wildcard bucket. OkHttp requires a domain even for
 * migrated cookies; the jar only sends this wildcard session to trusted hosts.
 */
fun wrapSessionCookie(rawValue: String): Cookie? {
    val value = rawValue.trim()
    if (value.isEmpty()) return null
    return runCatching {
        Cookie
            .Builder()
            .name(SESSION_COOKIE_NAME)
            .value(value)
            .domain(PersistentCookieJar.WILDCARD_HOST)
            // Far-future expiry (10 years) — session lifetime is owned by the
            // dashboard, not by client-side cookie expiry.
            .expiresAt(System.currentTimeMillis() + 10L * 365 * 24 * 60 * 60 * 1000)
            .path("/")
            .httpOnly()
            .build()
    }.getOrNull()
}

const val SESSION_COOKIE_NAME = "hermes_session_at"

/**
 * All names the dashboard may use for its session cookie, strictest variant
 * first. Over HTTPS the server emits a [`__Host-`](https://developer.mozilla.org/en-US/docs/Web/HTTP/Cookies#cookie_prefixes)
 * (root-facing HTTPS) or `__Secure-` (HTTPS reverse-proxy with a path prefix)
 * prefixed cookie; the bare name is the legacy HTTP form. Ordering matches the
 * server's own fallback precedence so the most-constrained variant wins.
 */
val SESSION_COOKIE_NAMES: List<String> =
    listOf(
        "__Host-$SESSION_COOKIE_NAME",
        "__Secure-$SESSION_COOKIE_NAME",
        SESSION_COOKIE_NAME,
    )

const val SESSION_PROVIDER_COOKIE_NAME = "hermes_session_provider"

const val WEBAPP_SIGNIN_COOKIE_NAME = "hermes_webapp_signin"

private val COOKIE_NAME_PREFIXES = listOf("__Host-", "__Secure-", "")
private val GATEWAY_COOKIE_SUFFIX = Regex("^_[0-9a-f]{16}$")

/**
 * Prefix rank (`0` = `__Host-`, `1` = `__Secure-`, `2` = bare) when [name] is [bareBase] or its
 * Gateway Webapp suffixed form (`<bareBase>_<16 lowercase hex>`), else `null`.
 */
internal fun cookiePrefixRank(
    name: String,
    bareBase: String,
): Int? {
    for ((rank, prefix) in COOKIE_NAME_PREFIXES.withIndex()) {
        if (!name.startsWith(prefix)) continue
        val remainder = name.removePrefix(prefix)
        if (remainder == bareBase) return rank
        if (remainder.startsWith(bareBase) && GATEWAY_COOKIE_SUFFIX.matches(remainder.removePrefix(bareBase))) {
            return rank
        }
    }
    return null
}

/** True when [name] is any recognized dashboard session-cookie name (including Webapp gateway suffixes). */
fun isSessionCookieName(name: String): Boolean = cookiePrefixRank(name, SESSION_COOKIE_NAME) != null

/** True when [cookie] is the dashboard session cookie. */
fun isSessionCookie(cookie: Cookie): Boolean = isSessionCookieName(cookie.name)

/** True when [name] is a Gateway Webapp sign-in binding cookie (`hermes_webapp_signin[_<16hex>]`). */
fun isWebappSigninCookieName(name: String): Boolean = cookiePrefixRank(name, WEBAPP_SIGNIN_COOKIE_NAME) != null

/**
 * True when [name] is a dashboard auth cookie required on read-only scoped requests
 * (`hermes_session_at` or `hermes_webapp_signin`, with optional HTTPS prefix and Webapp gateway
 * suffix). Refresh tokens (`hermes_session_rt`) are excluded so read-only jars never trigger RT
 * rotation whose rotated cookie would be discarded.
 */
fun isGatewayAuthCookieName(name: String): Boolean = isSessionCookieName(name) || isWebappSigninCookieName(name)

/** True when [cookie] is a dashboard session or Webapp sign-in binding cookie. */
fun isGatewayAuthCookie(cookie: Cookie): Boolean = isGatewayAuthCookieName(cookie.name)

/** Parse a raw `Set-Cookie` header value (sans the `hermes_session_at=` key). */
fun Cookie.Companion.parseRaw(
    url: HttpUrl,
    header: String,
): Cookie? = Cookie.parse(url, header)
