package com.solwhalelabs.phonescanner.pro

import android.app.Activity
import kotlinx.coroutines.flow.StateFlow

data class ProPlan(
    val productId: String,
    val title: String,
    val priceLabel: String,
    val isSubscription: Boolean
)

data class ProEntitlementState(
    val isProUnlocked: Boolean,
    val activeProductId: String?,
    val statusMessage: String,
    val billingAvailable: Boolean,
    val plans: List<ProPlan>
)

interface ProEntitlementManager {
    val state: StateFlow<ProEntitlementState>

    fun initialize()
    fun purchaseMonthly(activity: Activity)
    fun purchaseLifetime(activity: Activity)
    fun restorePurchases()
    fun release()

    companion object {
        const val PRODUCT_ID_MONTHLY = "nullspy_pro_monthly"
        const val PRODUCT_ID_LIFETIME = "nullspy_pro_lifetime"

        val DEFAULT_PLANS = listOf(
            ProPlan(
                productId = PRODUCT_ID_MONTHLY,
                title = "NullSpy Pro Monthly",
                priceLabel = "$4.99 / month",
                isSubscription = true
            ),
            ProPlan(
                productId = PRODUCT_ID_LIFETIME,
                title = "NullSpy Pro Lifetime",
                priceLabel = "$19.99 one-time",
                isSubscription = false
            )
        )
    }
}
