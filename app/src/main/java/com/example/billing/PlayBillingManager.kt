package com.example.billing

import android.app.Activity
import android.content.Context
import android.util.Log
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
import com.example.model.SubscriptionPlan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "PlayBillingManager"

sealed interface BillingUiState {
    data object Idle : BillingUiState
    data object Ready : BillingUiState
    data class TestModeFallback(val reason: String) : BillingUiState
    data class PurchaseCompleted(val plan: SubscriptionPlan) : BillingUiState
    data class Error(val message: String) : BillingUiState
}

/**
 * Integrates Google Play Billing Library for monthly plans in test mode.
 * No real money is charged when products are not yet published in Play Console;
 * in that case the UI clearly indicates test mode and uses the server-side
 * test plan endpoint instead.
 */
class PlayBillingManager(
    context: Context,
    private val onPlanPurchaseSuccess: (SubscriptionPlan) -> Unit = {}
) : PurchasesUpdatedListener {

    private val _state = MutableStateFlow<BillingUiState>(BillingUiState.Idle)
    val state: StateFlow<BillingUiState> = _state.asStateFlow()

    private val _productDetails = MutableStateFlow<Map<String, ProductDetails>>(emptyMap())
    val productDetails: StateFlow<Map<String, ProductDetails>> = _productDetails.asStateFlow()

    private val billingClient: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build()
        )
        .build()

    fun connect() {
        if (billingClient.isReady) {
            querySubscriptionProducts()
            return
        }
        try {
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        _state.value = BillingUiState.Ready
                        querySubscriptionProducts()
                    } else {
                        Log.i(TAG, "Play Billing unavailable (${result.responseCode}): ${result.debugMessage}")
                        _state.value = BillingUiState.TestModeFallback(
                            "Google Play Billing está en modo de prueba (sin cobro real)."
                        )
                    }
                }

                override fun onBillingServiceDisconnected() {
                    Log.w(TAG, "Play Billing service disconnected")
                }
            })
        } catch (e: Exception) {
            Log.w(TAG, "Could not start Play Billing", e)
            _state.value = BillingUiState.TestModeFallback(
                "Google Play Billing está en modo de prueba (sin cobro real)."
            )
        }
    }

    private fun querySubscriptionProducts() {
        val productIds = SubscriptionPlan.entries.mapNotNull { it.playProductId }
        if (productIds.isEmpty()) return

        val products = productIds.map { id ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(id)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        }
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(products)
            .build()

        billingClient.queryProductDetailsAsync(params) { result, queryResult ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                val list = queryResult.productDetailsList
                val mapped = list.associateBy { it.productId }
                _productDetails.value = mapped
                if (mapped.isEmpty()) {
                    _state.value = BillingUiState.TestModeFallback(
                        "Productos aún no publicados en Play Console: modo de prueba activo (sin cobro real)."
                    )
                } else {
                    _state.value = BillingUiState.Ready
                }
            } else {
                Log.w(TAG, "Product query failed (${result.responseCode}): ${result.debugMessage}")
                _state.value = BillingUiState.TestModeFallback(
                    "Modo de prueba activo (no se cobrará dinero real)."
                )
            }
        }
    }

    /**
     * Attempts to launch Google Play Billing flow when the product exists in Play Console.
     * Returns false if the app should use the safe test-mode activation flow instead.
     */
    fun launchPurchaseFlow(activity: Activity?, plan: SubscriptionPlan): Boolean {
        val productId = plan.playProductId ?: return false
        if (activity == null || !billingClient.isReady) return false
        val details = _productDetails.value[productId] ?: return false
        val offerToken = details.subscriptionOfferDetails?.firstOrNull()?.offerToken ?: return false

        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offerToken)
            .build()

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()

        val result = billingClient.launchBillingFlow(activity, flowParams)
        return result.responseCode == BillingClient.BillingResponseCode.OK
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                purchases?.forEach { purchase ->
                    handlePurchase(purchase)
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _state.value = BillingUiState.Ready
            }
            else -> {
                _state.value = BillingUiState.Error(
                    "No se pudo completar la prueba en Google Play (${result.debugMessage.ifBlank { "código ${result.responseCode}" }})."
                )
            }
        }
    }

    private fun handlePurchase(purchase: Purchase) {
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return
        if (!purchase.isAcknowledged) {
            val params = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(purchase.purchaseToken)
                .build()
            billingClient.acknowledgePurchase(params) { ackResult ->
                if (ackResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    notifyMatchedPlan(purchase)
                }
            }
        } else {
            notifyMatchedPlan(purchase)
        }
    }

    private fun notifyMatchedPlan(purchase: Purchase) {
        val productId = purchase.products.firstOrNull() ?: return
        val matched = SubscriptionPlan.entries.firstOrNull { it.playProductId == productId } ?: return
        _state.value = BillingUiState.PurchaseCompleted(matched)
        onPlanPurchaseSuccess(matched)
    }

    fun endConnection() {
        runCatching {
            if (billingClient.isReady) {
                billingClient.endConnection()
            }
        }
    }
}
