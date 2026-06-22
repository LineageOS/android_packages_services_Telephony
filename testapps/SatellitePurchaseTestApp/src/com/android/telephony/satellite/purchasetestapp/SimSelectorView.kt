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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SimSelectorView(
    subId: Int,
    activeSubIds: List<Int>,
    subDropdownExpanded: Boolean,
    toggleSubDropdown: (Boolean) -> Unit,
    onSubIdSelected: (Int) -> Unit
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Active Subscription ID:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) "No active SIM found!" else "SIM SubId: $subId",
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                // If multiple active subIds are available, let user toggle via Dropdown selector
                if (activeSubIds.isNotEmpty()) {
                    Box {
                        Button(
                            onClick = { toggleSubDropdown(true) }
                        ) {
                            Text("Select SIM", fontSize = 12.sp)
                        }

                        DropdownMenu(
                            expanded = subDropdownExpanded,
                            onDismissRequest = { toggleSubDropdown(false) }
                        ) {
                            activeSubIds.forEach { id ->
                                DropdownMenuItem(
                                    text = { Text("SIM SubId: $id") },
                                    onClick = { onSubIdSelected(id) }
                                )
                            }
                        }
                    }
                }
            }

            if (activeSubIds.isEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Warning: Insert a valid SIM or configure a mock carrier connection to simulate.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
