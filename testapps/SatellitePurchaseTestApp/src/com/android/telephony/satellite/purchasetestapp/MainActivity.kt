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

import android.os.Bundle
import android.telephony.satellite.SatelliteManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider

/**
 * Main Landing Screen for Satellite Upsell Simulation.
 */
class MainActivity : ComponentActivity() {

    private lateinit var viewModel: PurchaseTestViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val satelliteManager = getSystemService(SATELLITE_SERVICE) as SatelliteManager
        val factory = PurchaseTestViewModelFactory(satelliteManager, applicationContext)

        viewModel = ViewModelProvider(this, factory)[PurchaseTestViewModel::class.java]

        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val state by viewModel.state.collectAsState()
                    PurchaseTestScreen(
                        state = state,
                        toggleSubDropdown = {},
                        onSubIdSelected = {},
                        setupPrepurchase = {},
                        simulatePurchase = {},
                        syncEntitlement = {},
                        onResultSelected = {},
                        toggleResultDropdown = {},
                        queryFrameworkState = {}
                    )
                }
            }
        }
    }
}
