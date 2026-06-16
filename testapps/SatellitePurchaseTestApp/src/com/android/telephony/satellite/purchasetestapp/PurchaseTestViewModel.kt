/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.telephony.satellite.purchasetestapp

import android.content.Context
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.telephony.satellite.SatelliteManager
import android.telephony.satellite.wrapper.SatelliteManagerWrapper
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.internal.telephony.satellite.SatelliteController
import com.android.telephony.satellite.purchasetestapp.data.HttpResult
import com.android.telephony.satellite.purchasetestapp.data.LogEntry
import com.android.telephony.satellite.purchasetestapp.data.LogType
import com.android.telephony.satellite.purchasetestapp.data.PurchaseResult
import com.android.telephony.satellite.purchasetestapp.data.PurchaseTestScreenState
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/**
 * ViewModel orchestrating the satellite purchase simulation flow, HTTP triggers, and IPC calls.
 */
class PurchaseTestViewModel(
    private val satelliteManager: SatelliteManager,
    context: Context
) : ViewModel() {

    companion object {
        private const val TAG = "PurchaseTestViewModel"
        private const val MOCK_SERVER_URL = "http://127.0.0.1:5555"
    }

    private val appContext = context.applicationContext

    private val subscriptionManager =
        appContext.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager

    private val satelliteManagerWrapper = SatelliteManagerWrapper.getInstance(appContext)

    private val _state = MutableStateFlow(PurchaseTestScreenState())
    val state: StateFlow<PurchaseTestScreenState> = _state.asStateFlow()

    // Initialization flag prevents background transition events from wiping UI choices
    private var isInitialized = false

    init {
        loadActiveSubscriptions()
    }

    /**
     * Sets Subscription ID. Safe to invoke multiple times without overriding selection state.
     */
    fun setSubId(subId: Int) {
        if (isInitialized && _state.value.subId == subId) return
        _state.update { it.copy(subId = subId) }
        isInitialized = true
        log("SubId set via Intent: $subId", LogType.INFO)
        queryFrameworkState()
    }

    /**
     * Sets target SubId from dropdown item click selection.
     */
    fun selectSubId(subId: Int) {
        _state.update { it.copy(subId = subId, subDropdownExpanded = false) }
        isInitialized = true
        log("SubId selected: $subId", LogType.INFO)
        queryFrameworkState()
    }

    /**
     * Handles UI outcome result selection.
     */
    fun onResultSelected(result: PurchaseResult) {
        _state.update { it.copy(selectedResult = result, resultDropdownExpanded = false) }
    }

    /**
     * Toggles SIM Subscription dropdown expanded state.
     */
    fun toggleSubDropdown(expanded: Boolean) {
        _state.update { it.copy(subDropdownExpanded = expanded) }
    }

    /**
     * Toggles Result selection dropdown expanded state.
     */
    fun toggleResultDropdown(expanded: Boolean) {
        _state.update { it.copy(resultDropdownExpanded = expanded) }
    }

    private fun getCurrentPlmn(): String {
        return try {
            val subId = _state.value.subId
            val telephonyManager = appContext.getSystemService(TelephonyManager::class.java)
                .createForSubscriptionId(subId)
            telephonyManager.networkOperator ?: ""
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get current PLMN", e)
            ""
        }
    }

    /**
     * Queries current satellite state from the framework and updates the UI state.
     */
    fun queryFrameworkState() {
        val subId = _state.value.subId
        if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            log("Cannot query framework: Invalid SubId", LogType.ERROR)
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            log("Querying framework satellite state for subId: $subId...", LogType.IPC_CALL)
            try {
                val plmns =
                    satelliteManagerWrapper.getSatellitePlmnsForCarrier(subId)
                val isNtn = satelliteManagerWrapper.isNonTerrestrialNetwork(subId)
                val isUsingNtn = satelliteManagerWrapper.isUsingNonTerrestrialNetwork(subId)
                val services = satelliteManagerWrapper.getAvailableServices(subId)

                log(
                    "Framework State: Allowed PLMNs: $plmns, Is NTN: $isNtn, Is Using NTN: $isUsingNtn, Services: $services",
                    LogType.IPC_CALLBACK
                )

                val currentPlmn = getCurrentPlmn()
                val supportedServices = if (currentPlmn.isNotEmpty()) {
                    try {
                        log(
                            "Querying supported services for PLMN $currentPlmn from SatelliteController...",
                            LogType.IPC_CALL
                        )
                        val controller = SatelliteController.getInstance()
                        val res =
                            controller.getSupportedSatelliteServicesForPlmn(subId, currentPlmn)
                        log(
                            "SatelliteController returned supported services for $currentPlmn: $res",
                            LogType.IPC_CALLBACK
                        )
                        res
                    } catch (e: Exception) {
                        log(
                            "Failed to get supported services for PLMN $currentPlmn: ${e.message}",
                            LogType.ERROR
                        )
                        emptyList()
                    }
                } else {
                    log("Current PLMN is empty, skipping supported services query", LogType.INFO)
                    emptyList()
                }

                withContext(Dispatchers.Main) {
                    _state.update { state ->
                        state.copy(
                            frameworkCurrentPlmn = currentPlmn,
                            frameworkAllowedPlmns = plmns,
                            frameworkIsNtn = isNtn,
                            frameworkIsUsingNtn = isUsingNtn,
                            frameworkAvailableServices = services,
                            frameworkSupportedServicesForCurrentPlmn = supportedServices
                        )
                    }
                }
            } catch (e: Exception) {
                log("Failed to query framework: ${e.message}", LogType.ERROR)
            }
        }
    }

    /**
     * Forces framework to trigger an entitlement refresh sync via SatelliteManager IPC.
     */
    fun syncEntitlement() {
        val subId = _state.value.subId
        if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            log("Cannot sync: Subscription ID is invalid", LogType.ERROR)
            showToast("Cannot sync: Subscription ID is invalid")
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                log("Triggering requestEntitlementRefresh for subId: $subId...", LogType.IPC_CALL)
                val result = requestEntitlementRefreshSuspend(subId)
                log("Entitlement refresh completed with result: $result", LogType.IPC_CALLBACK)
                queryFrameworkState()
                showToast("Entitlement sync triggered")
            } catch (e: Exception) {
                log("Failed to trigger entitlement refresh: ${e.message}", LogType.ERROR)
                showToast("Sync request failed: ${e.message}")
            }
        }
    }

    /**
     * Triggers the pre-purchase setup endpoint on the mock server.
     */
    fun setupPrepurchase() {
        val subId = _state.value.subId
        if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            showToast("Cannot setup: Subscription ID is invalid")
            return
        }

        _state.update { it.copy(isLoading = true) }
        log("Initiating Prepurchase Setup...", LogType.INFO)

        viewModelScope.launch(Dispatchers.IO) {
            try {
                log("Sending POST /setup-prepurchase to mock server...", LogType.HTTP_REQ)
                val result = notifyMockServerSetupPrepurchase()

                if (!result.isSuccess) {
                    log(
                        "HTTP Error: Code ${result.statusCode}, Error: ${result.error}",
                        LogType.ERROR
                    )
                    withContext(Dispatchers.Main) {
                        _state.update { it.copy(isLoading = false) }
                    }
                    showToast("Error: Could not configure mock entitlement server.")
                    return@launch
                }

                log(
                    "HTTP Success: Code ${result.statusCode}, Body: ${result.responseBody}",
                    LogType.HTTP_RESP
                )
                parseServerResponse(result.responseBody)

                // Trigger entitlement refresh sync to fetch updated mock schema (DISABLED)
                log("Triggering requestEntitlementRefresh for subId: $subId...", LogType.IPC_CALL)
                val refreshResult = requestEntitlementRefreshSuspend(subId)
                log("Entitlement refresh returned result: $refreshResult", LogType.IPC_CALLBACK)
                // Query framework state after refresh completes
                queryFrameworkState()
                _state.update { it.copy(isLoading = false) }
                showToast("Prepurchase Setup Completed Successfully!")
            } catch (e: Exception) {
                log("Error during prepurchase setup: ${e.message}", LogType.ERROR)
                _state.update { it.copy(isLoading = false) }
                showToast("Error during setup: ${e.message}")
            }
        }
    }

    /**
     * Orchestrates the simulation business logic: delays, HTTP mutations, and framework triggers.
     */
    fun simulatePurchase() {
        val subId = _state.value.subId
        if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            showToast("Cannot simulate: Subscription ID is invalid")
            return
        }

        val isSuccess = _state.value.selectedResult == PurchaseResult.SUCCESS
        _state.update { it.copy(isLoading = true) }
        log("Initiating Simulated Purchase (Success=$isSuccess)...", LogType.INFO)

        viewModelScope.launch(Dispatchers.IO) {
            try {
                // 1. Simulate network/carrier delay (3 seconds)
                delay(3000.milliseconds)

                if (isSuccess) {
                    // 2. Update Mock Server state over HTTP loopback
                    log("Sending POST /purchase-success to mock server...", LogType.HTTP_REQ)
                    val result = notifyMockServerPurchaseSuccess()

                    if (!result.isSuccess) {
                        log(
                            "HTTP Error: Code ${result.statusCode}, Error: ${result.error}",
                            LogType.ERROR
                        )
                        withContext(Dispatchers.Main) {
                            _state.update { it.copy(isLoading = false) }
                        }
                        showToast("Error: Could not connect to mock entitlement server.")
                        return@launch
                    }

                    log(
                        "HTTP Success: Code ${result.statusCode}, Body: ${result.responseBody}",
                        LogType.HTTP_RESP
                    )
                    parseServerResponse(result.responseBody)

                    // 3. Trigger entitlement refresh sync to fetch updated mock schema
                    log(
                        "Triggering requestEntitlementRefresh for subId: $subId...",
                        LogType.IPC_CALL
                    )
                    val refreshResult = requestEntitlementRefreshSuspend(subId)
                    log("Entitlement refresh result: $refreshResult", LogType.IPC_CALLBACK)
                    // Query framework state after refresh
                    queryFrameworkState()
                    _state.update { it.copy(isLoading = false) }
                    showToast("Simulated Purchase Completed Successfully!")
                } else {
                    log("Purchase Failed (Simulated Error). Mock server untouched.", LogType.INFO)
                    _state.update { it.copy(isLoading = false) }
                    showToast("Purchase Failed: Simulation Error")
                }
            } catch (e: Exception) {
                log("Error during purchase simulation: ${e.message}", LogType.ERROR)
                _state.update { it.copy(isLoading = false) }
                showToast("Error during simulation: ${e.message}")
            }
        }
    }

    /**
     * Queries active SIM cards in the system on a background thread and populates the selector.
     */
    fun loadActiveSubscriptions() {
        _state.update { it.copy(isLoading = true) }

        viewModelScope.launch(Dispatchers.IO) {
            val activeIds = getActiveSubscriptionIds()

            _state.update { state ->
                val targetSubId = if (isInitialized) {
                    state.subId // Keep current configured SubId if already initialized
                } else if (state.subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                    state.subId // Keep SubId if set via setSubId (intent click)
                } else if (activeIds.isNotEmpty()) {
                    activeIds.first() // Default to first active SIM
                } else {
                    SubscriptionManager.INVALID_SUBSCRIPTION_ID
                }

                state.copy(
                    activeSubIds = activeIds,
                    subId = targetSubId,
                    isLoading = false
                )
            }
            log(
                "Loaded active subscriptions: $activeIds. Current target: ${_state.value.subId}",
                LogType.INFO
            )
            queryFrameworkState()
        }
    }

    /**
     * Fetches active subscription IDs directly from SubscriptionManager.
     */
    private fun getActiveSubscriptionIds(): List<Int> {
        return try {
            val activeInfos = subscriptionManager.activeSubscriptionInfoList
            activeInfos?.map { it.subscriptionId } ?: emptyList()
        } catch (e: Exception) {
            log("Error getting active sub ids: ${e.message}", LogType.ERROR)
            emptyList()
        }
    }

    private fun notifyMockServerSetupPrepurchase(): HttpResult {
        return performHttpPost("$MOCK_SERVER_URL/setup-prepurchase")
    }

    private fun notifyMockServerPurchaseSuccess(): HttpResult {
        return performHttpPost("$MOCK_SERVER_URL/purchase-success")
    }

    private suspend fun requestEntitlementRefreshSuspend(subId: Int): Int =
        suspendCancellableCoroutine { continuation ->
            satelliteManager.requestEntitlementRefresh(
                subId,
                Dispatchers.IO.asExecutor()
            ) { result ->
                continuation.resume(result)
            }
        }

    private fun performHttpPost(urlStr: String): HttpResult {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(urlStr)
            connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.connectTimeout = 4000
            connection.readTimeout = 4000
            val responseCode = connection.responseCode
            val responseBody = if (responseCode == HttpURLConnection.HTTP_OK) {
                connection.inputStream.bufferedReader().use { it.readText() }
            } else {
                connection.errorStream?.bufferedReader()?.use { it.readText() }
            }
            HttpResult(responseCode == HttpURLConnection.HTTP_OK, responseCode, responseBody)
        } catch (e: Exception) {
            HttpResult(false, -1, null, e.message)
        } finally {
            connection?.disconnect()
        }
    }

    private fun parseServerResponse(body: String?) {
        if (body == null) return
        try {
            val json = JSONObject(body)
            val entitlementStatus = json.optString("entitlement_status", "UNKNOWN")
            val allowedPlmns = json.optJSONArray("PLMNAllowed")?.toString() ?: ""
            val barredPlmns = json.optJSONArray("PLMNBarred")?.toString() ?: ""

            log(
                "Server Response: Status: $entitlementStatus, Allowed PLMNs: $allowedPlmns, Barred PLMNs: $barredPlmns",
                LogType.INFO
            )
        } catch (e: JSONException) {
            log("Failed to parse server response: ${e.message}", LogType.ERROR)
        }
    }

    private fun log(message: String, type: LogType) {
        Log.d(TAG, "[$type] $message")
        _state.update { it.copy(logs = it.logs + LogEntry(message, type)) }
    }

    /**
     * Helper to display Toast safely on Main thread from background Coroutine scopes.
     */
    private fun showToast(message: String) {
        viewModelScope.launch(Dispatchers.Main) {
            Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
        }
    }
}
