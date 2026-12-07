package com.m57.hermescontrol.supporter

import android.content.Context

/** Google Play distribution factory backed by Play Billing Library. */
internal fun createSupporterBillingGateway(context: Context): SupporterBillingGateway =
    PlayBillingSupporterGateway(context.applicationContext)
