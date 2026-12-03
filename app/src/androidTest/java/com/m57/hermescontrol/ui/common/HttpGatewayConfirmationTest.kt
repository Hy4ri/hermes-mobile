package com.m57.hermescontrol.ui.common

import android.security.NetworkSecurityPolicy
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.R
import com.m57.hermescontrol.theme.HermesControlTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HttpGatewayConfirmationTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun androidNetworkPolicyAllowsDirectLanHttp() {
        assertTrue(NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("192.168.1.10"))
    }

    @Test
    fun cancelDoesNotConnectAndChangingGatewayRequiresNewApproval() {
        assumeTrue("Run with -PplayDistribution=true", BuildConfig.PLAY_DISTRIBUTION)
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        var url by mutableStateOf("http://192.168.1.10:9119")
        var connections = 0
        compose.setContent {
            HermesControlTheme {
                val confirm = rememberHttpGatewayConfirmation(url)
                ExpressiveButton(onClick = { confirm { connections++ } }) {
                    Text("Connect")
                }
            }
        }

        val connect = compose.onNodeWithText("Connect")
        val title = compose.onNodeWithText(app.getString(R.string.connect_http_confirm_title))
        val allow = compose.onNodeWithText(app.getString(R.string.connect_http_confirm_action))
        connect.performClick()
        title.assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.action_cancel)).performClick()
        compose.runOnIdle { assertEquals(0, connections) }

        connect.performClick()
        allow.performClick()
        compose.runOnIdle { assertEquals(1, connections) }

        compose.runOnIdle { url = "http://192.168.1.11:9119" }
        connect.performClick()
        title.assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, connections) }
    }
}
