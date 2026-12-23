package com.solwhalelabs.phonescanner.pro

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object ProEntitlementFactory {
    fun create(context: Context): ProEntitlementManager {
        return OfflineProEntitlementManager(context.applicationContext)
    }
}

/**
 * Pure local entitlement provider for the 'offline' build flavor.
 * Carries ZERO Google Play Billing or network dependencies.
 */
class OfflineProEntitlementManager(
    context: Context
) : ProEntitlementManager {

    private val prefs = ProPreferences(context)

    private val _state = MutableStateFlow(buildState())
    override val state: StateFlow<ProEntitlementState> = _state.asStateFlow()

    override fun initialize() {
        _state.value = buildState()
    }

    override fun purchaseMonthly(activity: Activity) {
        _state.value = buildState(
            overrideMessage = "This offline APK excludes Play Billing. Install NullSpy from Google Play to unlock Pro ($4.99/mo or $19.99 Lifetime)."
        )
    }

    override fun purchaseLifetime(activity: Activity) {
        _state.value = buildState(
            overrideMessage = "This offline APK excludes Play Billing. Install NullSpy from Google Play to unlock Pro ($4.99/mo or $19.99 Lifetime)."
        )
    }

    override fun restorePurchases() {
        _state.value = buildState(
            overrideMessage = "Offline APK build has no Play Store link. Local entitlement status refreshed."
        )
    }

    override fun release() {
        // No external billing client to release.
    }

    private fun buildState(overrideMessage: String? = null): ProEntitlementState {
        val unlocked = prefs.isProUnlocked
        val defaultMessage = if (unlocked) {
            "NullSpy Pro active on this device."
        } else {
            "Offline build (zero Play Billing). Unlock Pro via the Google Play build ($4.99/mo or $19.99 Lifetime)."
        }
        return ProEntitlementState(
            isProUnlocked = unlocked,
            activeProductId = prefs.activeProductId,
            statusMessage = overrideMessage ?: defaultMessage,
            billingAvailable = false,
            plans = ProEntitlementManager.DEFAULT_PLANS
        )
    }
}
