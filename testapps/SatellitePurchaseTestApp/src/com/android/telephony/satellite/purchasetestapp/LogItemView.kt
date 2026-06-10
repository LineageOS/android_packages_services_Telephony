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

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.telephony.satellite.purchasetestapp.data.LogEntry
import com.android.telephony.satellite.purchasetestapp.data.LogType

@Composable
fun LogItemView(entry: LogEntry) {
    val color = when (entry.type) {
        LogType.ERROR -> Color.Red
        LogType.HTTP_REQ -> Color.Cyan
        LogType.HTTP_RESP -> Color.Green
        LogType.IPC_CALL -> Color.Yellow
        LogType.IPC_CALLBACK -> Color(0xFFFFA500) // Orange
        LogType.INFO -> Color.White
    }

    Text(
        text = "[${entry.formattedTimestamp}] [${entry.type.name}] ${entry.message}",
        color = color,
        fontFamily = FontFamily.Monospace,
        fontSize = 10.sp,
        modifier = Modifier.padding(vertical = 1.dp)
    )
}
