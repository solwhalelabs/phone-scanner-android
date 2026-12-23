package com.solwhalelabs.phonescanner.pro

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object ProEntitlementFactory {
    fun create(context: Context): ProEntitlementManager {
        return PlayBillingProEntitlementManager(context.applicationContext)
    }
}

/**
 * Google Play Billing v7 entitlement manager for the 'play' build flavor.
 * Core on-device scanning remains 100% offline with zero INTERNET permission.
 */
class PlayBillingProEntitlementManager(
    context: Context
) : ProEntitlementManager, PurchasesUpdatedListener {

    private val appContext = context.applicationContext
    private val prefs = ProPreferences(appContext)

    private var billingClient: BillingClient? = null
    private var monthlyDetails: ProductDetails? = null
    private var lifetimeDetails: ProductDetails? = null
    private var isConnected = false

    private val _state = MutableStateFlow(
        ProEntitlementState(
            isProUnlocked = prefs.isProUnlocked,
            activeProductId = prefs.activeProductId,
            statusMessage = if (prefs.isProUnlocked) {
                "NullSpy Pro active."
            } else {
                "Connect to Google Play to unlock NullSpy Pro."
            },
            billingAvailable = false,
            plans = ProEntitlementManager.DEFAULT_PLANS
        )
    )
    override val state: StateFlow<ProEntitlementState> = _state.asStateFlow()

    override fun initialize() {
        if (billingClient != null) {
            if (isConnected) {
                queryProducts()
                restorePurchases()
            }
            return
        }

        val client = try {
            BillingClient.newBuilder(appContext)
                .setListener(this)
                .enablePendingPurchases(
                    PendingPurchasesParams.newBuilder()
                        .enableOneTimeProducts()
                        .build()
                )
                .build()
        } catch (_: Exception) {
            updateState(
                billingAvailable = false,
                message = "Google Play Billing is unavailable on this device."
            )
            return
        }

        billingClient = client
        connectClient(client)
    }

    private fun connectClient(client: BillingClient) {
        try {
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) {
                    if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                        isConnected = true
                        updateState(
                            billingAvailable = true,
                            message = if (prefs.isProUnlocked) {
                                "NullSpy Pro active."
                            } else {
                                "Google Play Billing ready."
                            }
                        )
                        queryProducts()
                        restorePurchases()
                    } else {
                        isConnected = false
                        updateState(
                            billingAvailable = false,
                            message = "Google Play Billing unavailable (code ${billingResult.responseCode})."
                        )
                    }
                }

                override fun onBillingServiceDisconnected() {
                    isConnected = false
                    updateState(
                        billingAvailable = false,
                        message = "Google Play Billing disconnected. Tap Restore to retry."
                    )
                }
            })
        } catch (_: Exception) {
            isConnected = false
            updateState(
                billingAvailable = false,
                message = "Google Play Store not found on this device."
            )
        }
    }

    private fun queryProducts() {
        val client = billingClient ?: return
        if (!isConnected) return

        val subParams = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(ProEntitlementManager.PRODUCT_ID_MONTHLY)
                        .setProductType(BillingClient.ProductType.SUBS)
                        .build()
                )
            )
            .build()

        client.queryProductDetailsAsync(subParams) { result, detailsList ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                monthlyDetails = detailsList.firstOrNull {
                    it.productId == ProEntitlementManager.PRODUCT_ID_MONTHLY
                }
                refreshPlansState()
            }
        }

        val inAppParams = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(ProEntitlementManager.PRODUCT_ID_LIFETIME)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                )
            )
            .build()

        client.queryProductDetailsAsync(inAppParams) { result, detailsList ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                lifetimeDetails = detailsList.firstOrNull {
                    it.productId == ProEntitlementManager.PRODUCT_ID_LIFETIME
                }
                refreshPlansState()
            }
        }
    }

    override fun purchaseMonthly(activity: Activity) {
        val client = billingClient
        val details = monthlyDetails
        if (client == null || !isConnected) {
            updateState(message = "Google Play Store is not connected on this device.")
            return
        }
        if (details == null) {
            updateState(message = "Monthly plan (${ProEntitlementManager.PRODUCT_ID_MONTHLY}) is not active in Play Console yet.")
            return
        }
        val offerToken = details.subscriptionOfferDetails?.firstOrNull()?.offerToken
        if (offerToken.isNullOrBlank()) {
            updateState(message = "No active Play subscription offer found.")
            return
        }

        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offerToken)
            .build()

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()

        val result = client.launchBillingFlow(activity, flowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            updateState(message = "Could not start Google Play checkout (code ${result.responseCode}).")
        }
    }

    override fun purchaseLifetime(activity: Activity) {
        val client = billingClient
        val details = lifetimeDetails
        if (client == null || !isConnected) {
            updateState(message = "Google Play Store is not connected on this device.")
            return
        }
        if (details == null) {
            updateState(message = "Lifetime plan (${ProEntitlementManager.PRODUCT_ID_LIFETIME}) is not active in Play Console yet.")
            return
        }

        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .build()

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()

        val result = client.launchBillingFlow(activity, flowParams)
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            updateState(message = "Could not start Google Play checkout (code ${result.responseCode}).")
        }
    }

    override fun restorePurchases() {
        val client = billingClient
        if (client == null) {
            initialize()
            return
        }
        if (!isConnected) {
            connectClient(client)
            return
        }

        var foundProductId: String? = null
        var completedQueries = 0

        fun finishIfDone() {
            completedQueries += 1
            if (completedQueries < 2) return
            if (foundProductId != null) {
                prefs.isProUnlocked = true
                prefs.activeProductId = foundProductId
                updateState(message = "NullSpy Pro restored.")
            } else {
                prefs.isProUnlocked = false
                prefs.activeProductId = null
                updateState(message = "No active Google Play Pro purchase found.")
            }
        }

        client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        ) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                val active = findActiveProPurchase(purchases)
                if (active != null) {
                    acknowledgeIfNeeded(active)
                    foundProductId = active.products.firstOrNull()
                }
            }
            finishIfDone()
        }

        client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        ) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                val active = findActiveProPurchase(purchases)
                if (active != null) {
                    acknowledgeIfNeeded(active)
                    foundProductId = active.products.firstOrNull()
                }
            }
            finishIfDone()
        }
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val active = findActiveProPurchase(purchases.orEmpty())
                if (active != null) {
                    acknowledgeIfNeeded(active)
                    prefs.isProUnlocked = true
                    prefs.activeProductId = active.products.firstOrNull()
                    updateState(message = "NullSpy Pro unlocked.")
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                updateState(message = "Purchase canceled.")
            }
            else -> {
                updateState(message = "Google Play checkout error (code ${billingResult.responseCode}).")
            }
        }
    }

    override fun release() {
        try {
            billingClient?.endConnection()
        } catch (_: Exception) {
            // Ignore disconnect errors on teardown.
        }
        billingClient = null
        isConnected = false
    }

    private fun findActiveProPurchase(purchases: List<Purchase>): Purchase? {
        return purchases.firstOrNull { purchase ->
            purchase.purchaseState == Purchase.PurchaseState.PURCHASED &&
                (ProEntitlementManager.PRODUCT_ID_MONTHLY in purchase.products ||
                    ProEntitlementManager.PRODUCT_ID_LIFETIME in purchase.products)
        }
    }

    private fun acknowledgeIfNeeded(purchase: Purchase) {
        if (purchase.isAcknowledged) return
        val client = billingClient ?: return
        val params = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()
        client.acknowledgePurchase(params) { /* Acknowledged asynchronously. */ }
    }

    private fun refreshPlansState() {
        val monthlyPrice = monthlyDetails
            ?.subscriptionOfferDetails
            ?.firstOrNull()
            ?.pricingPhases
            ?.pricingPhaseList
            ?.firstOrNull()
            ?.formattedPrice
            ?.let { "$it / month" }
            ?: "$4.99 / month"

        val lifetimePrice = lifetimeDetails
            ?.oneTimePurchaseOfferDetails
            ?.formattedPrice
            ?.let { "$it one-time" }
            ?: "$19.99 one-time"

        val updatedPlans = listOf(
            ProPlan(
                productId = ProEntitlementManager.PRODUCT_ID_MONTHLY,
                title = "NullSpy Pro Monthly",
                priceLabel = monthlyPrice,
                isSubscription = true
            ),
            ProPlan(
                productId = ProEntitlementManager.PRODUCT_ID_LIFETIME,
                title = "NullSpy Pro Lifetime",
                priceLabel = lifetimePrice,
                isSubscription = false
            )
        )
        _state.value = _state.value.copy(plans = updatedPlans)
    }

    private fun updateState(
        billingAvailable: Boolean = _state.value.billingAvailable,
        message: String = _state.value.statusMessage
    ) {
        _state.value = _state.value.copy(
            isProUnlocked = prefs.isProUnlocked,
            activeProductId = prefs.activeProductId,
            statusMessage = message,
            billingAvailable = billingAvailable
        )
    }
}
