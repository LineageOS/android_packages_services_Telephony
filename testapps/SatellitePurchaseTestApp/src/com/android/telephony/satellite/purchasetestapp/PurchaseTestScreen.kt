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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.android.telephony.satellite.purchasetestapp.data.PurchaseResult
import com.android.telephony.satellite.purchasetestapp.data.PurchaseTestScreenState

@Composable
fun PurchaseTestScreen(
    state: PurchaseTestScreenState,
    toggleSubDropdown: (Boolean) -> Unit,
    onSubIdSelected: (Int) -> Unit,
    setupPrepurchase: () -> Unit,
    simulatePurchase: () -> Unit,
    syncEntitlement: () -> Unit,
    onResultSelected: (PurchaseResult) -> Unit,
    toggleResultDropdown: (Boolean) -> Unit,
    queryFrameworkState: () -> Unit,
) {

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Satellite Purchase Test App",
                style = MaterialTheme.typography.headlineMedium
            )

            Spacer(modifier = Modifier.height(12.dp))

            // 1. Status Dashboard (Framework & Server State)
            StatusDashboardView(
                frameworkCurrentPlmn = state.frameworkCurrentPlmn,
                frameworkAllowedPlmns = state.frameworkAllowedPlmns,
                frameworkIsNtn = state.frameworkIsNtn,
                frameworkIsUsingNtn = state.frameworkIsUsingNtn,
                frameworkAvailableServices = state.frameworkAvailableServices,
                frameworkSupportedServicesForCurrentPlmn = state.frameworkSupportedServicesForCurrentPlmn
            )

            Spacer(modifier = Modifier.height(12.dp))

            // 2. Active Subscription Selector UI Row
            SimSelectorView(
                subId = state.subId,
                activeSubIds = state.activeSubIds,
                subDropdownExpanded = state.subDropdownExpanded,
                toggleSubDropdown = toggleSubDropdown,
                onSubIdSelected = onSubIdSelected
            )

            Spacer(modifier = Modifier.height(12.dp))

            // 3. Actions Row (Buttons and result selector)
            ActionsRowView(
                subId = state.subId,
                selectedResultName = state.selectedResult.name,
                resultDropdownExpanded = state.resultDropdownExpanded,
                setupPrepurchase = setupPrepurchase,
                simulatePurchase = simulatePurchase,
                syncEntitlement = syncEntitlement,
                onResultSelected = onResultSelected,
                toggleResultDropdown = toggleResultDropdown,
            )

            Spacer(modifier = Modifier.height(12.dp))

            // 4. Activity Log Panel
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Activity Log", style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = queryFrameworkState,
                    contentPadding = PaddingValues(
                        horizontal = 8.dp,
                        vertical = 4.dp
                    ),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text("Refresh Status", fontSize = 10.sp)
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            LogPanelView(state.logs, modifier = Modifier.weight(1f))
        }

        // Native M3 Dialog Modal Loading Barrier (Blocks underlying inputs gracefully during delay)
        if (state.isLoading) {
            Dialog(
                onDismissRequest = {}, // Block touch dismissal
                properties = DialogProperties(
                    dismissOnBackPress = false,
                    dismissOnClickOutside = false
                )
            ) {
                OutlinedCard(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "Processing...",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
}
