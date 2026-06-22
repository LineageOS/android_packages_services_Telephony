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

import android.telephony.SubscriptionManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.telephony.satellite.purchasetestapp.data.PurchaseResult

@Composable
fun ActionsRowView(
    subId: Int,
    selectedResultName: String,
    resultDropdownExpanded: Boolean,
    setupPrepurchase: () -> Unit,
    simulatePurchase: () -> Unit,
    syncEntitlement: () -> Unit,
    onResultSelected: (PurchaseResult) -> Unit,
    toggleResultDropdown: (Boolean) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Button(
                onClick = setupPrepurchase,
                modifier = Modifier.weight(1f),
                enabled = subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID
            ) {
                Text("Setup Prepurchase", fontSize = 11.sp)
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = simulatePurchase,
                modifier = Modifier.weight(1f),
                enabled = subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID
            ) {
                Text("Simulate Purchase", fontSize = 11.sp)
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = syncEntitlement,
                modifier = Modifier.weight(1f),
                enabled = subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID
            ) {
                Text("Sync Entitlement", fontSize = 11.sp)
            }
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                Text("Sim Result: ", style = MaterialTheme.typography.bodySmall)
                Box {
                    Text(
                        text = selectedResultName,
                        modifier = Modifier
                            .clickable { toggleResultDropdown(true) }
                            .padding(6.dp)
                            .background(Color.LightGray.copy(alpha = 0.2f)),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    DropdownMenu(
                        expanded = resultDropdownExpanded,
                        onDismissRequest = { toggleResultDropdown(false) }
                    ) {
                        PurchaseResult.entries.forEach { result ->
                            DropdownMenuItem(
                                text = { Text(result.name) },
                                onClick = { onResultSelected(result) }
                            )
                        }
                    }
                }
            }
        }
    }
}
