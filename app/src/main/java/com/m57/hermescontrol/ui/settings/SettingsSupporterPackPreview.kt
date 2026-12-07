package com.m57.hermescontrol.ui.settings

import android.content.res.Configuration
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.m57.hermescontrol.supporter.SUPPORTER_PACK_PRODUCT_ID
import com.m57.hermescontrol.supporter.SupporterAccess
import com.m57.hermescontrol.supporter.SupporterPackUiState
import com.m57.hermescontrol.supporter.SupporterProductOffer
import com.m57.hermescontrol.supporter.SupporterPurchaseStatus
import com.m57.hermescontrol.supporter.SupporterStoreAvailability
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference

private val previewOffer =
    SupporterProductOffer(
        productId = SUPPORTER_PACK_PRODUCT_ID,
        title = "Supporter Pack",
        description = "One-time Supporter Pack",
        formattedPrice = "$4.99",
        priceCurrencyCode = "USD",
        priceAmountMicros = 4_990_000L,
    )

@Preview(name = "Supporter Pack Available Light", showBackground = true, widthDp = 360, heightDp = 760)
@Composable
private fun SupporterPackAvailableLightPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            SupporterPackContent(
                state =
                    SupporterPackUiState(
                        access = SupporterAccess.NotOwned,
                        availability = SupporterStoreAvailability.Available(previewOffer),
                        purchaseStatus = SupporterPurchaseStatus.Idle,
                    ),
                onBuy = {},
                onRestore = {},
                onRetry = {},
                onOpenAppearance = {},
            )
        }
    }
}

@Preview(
    name = "Supporter Pack Available Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    widthDp = 360,
    heightDp = 760,
)
@Composable
private fun SupporterPackAvailableDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            SupporterPackContent(
                state =
                    SupporterPackUiState(
                        access = SupporterAccess.NotOwned,
                        availability = SupporterStoreAvailability.Available(previewOffer),
                        purchaseStatus = SupporterPurchaseStatus.Idle,
                    ),
                onBuy = {},
                onRestore = {},
                onRetry = {},
                onOpenAppearance = {},
            )
        }
    }
}

@Preview(
    name = "Supporter Pack Pending Narrow 150%",
    showBackground = true,
    widthDp = 320,
    heightDp = 780,
    fontScale = 1.5f,
)
@Composable
private fun SupporterPackPendingNarrowPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            SupporterPackContent(
                state =
                    SupporterPackUiState(
                        access = SupporterAccess.NotOwned,
                        availability = SupporterStoreAvailability.Available(previewOffer),
                        purchaseStatus = SupporterPurchaseStatus.Pending,
                    ),
                onBuy = {},
                onRestore = {},
                onRetry = {},
                onOpenAppearance = {},
            )
        }
    }
}

@Preview(
    name = "Supporter Pack Active Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    widthDp = 360,
    heightDp = 760,
)
@Composable
private fun SupporterPackActiveDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            SupporterPackContent(
                state =
                    SupporterPackUiState(
                        access = SupporterAccess.Granted,
                        availability = SupporterStoreAvailability.Available(previewOffer),
                        purchaseStatus = SupporterPurchaseStatus.Purchased,
                        orderId = "GPA.3381-1234-5678-90123",
                    ),
                onBuy = {},
                onRestore = {},
                onRetry = {},
                onOpenAppearance = {},
            )
        }
    }
}

@Preview(name = "Supporter Pack Revoked Light", showBackground = true, widthDp = 360, heightDp = 760)
@Composable
private fun SupporterPackRevokedLightPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            SupporterPackContent(
                state =
                    SupporterPackUiState(
                        access = SupporterAccess.NotOwned,
                        availability = SupporterStoreAvailability.Available(previewOffer),
                        purchaseStatus = SupporterPurchaseStatus.Revoked,
                    ),
                onBuy = {},
                onRestore = {},
                onRetry = {},
                onOpenAppearance = {},
            )
        }
    }
}
