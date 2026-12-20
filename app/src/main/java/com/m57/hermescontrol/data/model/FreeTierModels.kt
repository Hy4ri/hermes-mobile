package com.m57.hermescontrol.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URI

/** Surface a backend-authored free-tier notice belongs on (`free_tier.status`, v1.0.8 #167739). */
@Serializable
enum class FreeTierNoticePlacement {
    @SerialName("limit_card")
    LIMIT_CARD,

    @SerialName("tray")
    TRAY,
}

/** Visual tone for a free-tier notice pill/card. */
@Serializable
enum class FreeTierNoticeTone {
    @SerialName("neutral")
    NEUTRAL,

    @SerialName("warning")
    WARNING,

    @SerialName("danger")
    DANGER,

    @SerialName("success")
    SUCCESS,
}

@Serializable
data class FreeTierNotice(
    val id: String,
    val placement: FreeTierNoticePlacement,
    val title: String,
    val body: String? = null,
    @SerialName("compact_title") val compactTitle: String? = null,
    @SerialName("compact_body") val compactBody: String? = null,
    val badge: String? = null,
    val tone: FreeTierNoticeTone? = null,
    @SerialName("cta_label") val ctaLabel: String? = null,
    @SerialName("cta_url") val ctaUrl: String? = null,
    @SerialName("secondary_cta_label") val secondaryCtaLabel: String? = null,
    @SerialName("secondary_cta_url") val secondaryCtaUrl: String? = null,
    val dismissible: Boolean? = null,
    @SerialName("expires_at") val expiresAt: Long? = null,
) {
    /** Safe primary CTA URL restricted strictly to the Nous Portal origin. */
    val safeCtaUrl: String? get() = sanitizePortalUrl(ctaUrl)

    /** Safe secondary CTA URL restricted strictly to the Nous Portal origin. */
    val safeSecondaryCtaUrl: String? get() = sanitizePortalUrl(secondaryCtaUrl)

    companion object {
        private const val PORTAL_HOST = "portal.nousresearch.com"

        /**
         * Drops any CTA URL outside `https://portal.nousresearch.com`, matching upstream
         * Desktop's `free-tier-notices.ts` origin policy.
         */
        fun sanitizePortalUrl(raw: String?): String? {
            val trimmed = raw?.trim()?.takeIf(String::isNotEmpty) ?: return null
            return try {
                val uri = URI(trimmed)
                val scheme = uri.scheme?.lowercase()
                val host = uri.host?.lowercase()
                val port = uri.port
                if (scheme == "https" && host == PORTAL_HOST && (port == -1 || port == 443) && uri.userInfo == null) {
                    uri.toASCIIString()
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}

@Serializable
data class FreeTierStatusResult(
    @SerialName("has_guest") val hasGuest: Boolean = false,
    val enabled: Boolean = false,
    val available: Boolean = false,
    @SerialName("notice_pending") val noticePending: Boolean = false,
    val model: String = "",
    val label: String = "",
    val notices: List<FreeTierNotice>? = null,
)

/**
 * Filters malformed/expired notices and strips off-origin CTA links.
 * `nowEpochMs` is injected for deterministic unit tests.
 */
fun List<FreeTierNotice>.validActiveNotices(nowEpochMs: Long = System.currentTimeMillis()): List<FreeTierNotice> =
    mapNotNull { notice ->
        val id = notice.id.trim()
        val title = notice.title.trim()
        if (id.isEmpty() || title.isEmpty()) return@mapNotNull null
        val expiresMs = notice.expiresAt?.let { if (it < 10_000_000_000L) it * 1000L else it }
        if (expiresMs != null && expiresMs <= nowEpochMs) return@mapNotNull null
        notice.copy(
            id = id,
            title = title,
            body = notice.body?.trim()?.takeIf(String::isNotEmpty),
            compactTitle = notice.compactTitle?.trim()?.takeIf(String::isNotEmpty),
            compactBody = notice.compactBody?.trim()?.takeIf(String::isNotEmpty),
            badge = notice.badge?.trim()?.takeIf(String::isNotEmpty),
            ctaUrl = FreeTierNotice.sanitizePortalUrl(notice.ctaUrl),
            secondaryCtaUrl = FreeTierNotice.sanitizePortalUrl(notice.secondaryCtaUrl),
        )
    }
