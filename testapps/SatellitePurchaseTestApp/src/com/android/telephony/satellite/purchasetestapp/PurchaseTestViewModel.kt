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
import android.telephony.satellite.SatelliteManager
import android.telephony.satellite.wrapper.SatelliteManagerWrapper
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.telephony.satellite.purchasetestapp.data.PurchaseTestScreenState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * ViewModel orchestrating the satellite purchase simulation flow, HTTP triggers, and IPC calls.
 */
class PurchaseTestViewModel(
    private val satelliteManager: SatelliteManager,
    context: Context
) : ViewModel() {

    companion object {
        private const val TAG = "PurchaseTestViewModel"
    }

    private val appContext = context.applicationContext

    private val subscriptionManager =
        appContext.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager

    private val satelliteManagerWrapper = SatelliteManagerWrapper.getInstance(appContext)

    private val _state = MutableStateFlow(PurchaseTestScreenState())
    val state: StateFlow<PurchaseTestScreenState> = _state.asStateFlow()

    /**
     * Helper to display Toast safely on Main thread from background Coroutine scopes.
     */
    private fun showToast(message: String) {
        viewModelScope.launch(Dispatchers.Main) {
            Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
        }
    }
}