package com.hd.emojibattery.ui.onboarding

import com.hd.emojibattery.ui.navigation.ScreenIds
import tpt.dev.monetization.common.premium.PremiumManager

object IapConfig {
    // Set to true to automatically show IAP after Intro and on returning launches.
    const val AUTO_OPEN_IAP_ENABLED = false

    fun screenAfterOnboarding(): String =
        if (AUTO_OPEN_IAP_ENABLED && !PremiumManager.INSTANCE.isSubscribed()) {
            ScreenIds.PAYWALL
        } else {
            ScreenIds.HOME
        }
}
