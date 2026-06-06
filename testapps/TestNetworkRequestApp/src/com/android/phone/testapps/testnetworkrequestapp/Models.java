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

package com.android.phone.testapps.testnetworkrequestapp;

import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;

import java.util.ArrayList;
import java.util.List;

/** Data models for the TestNetworkRequestApp. */
public class Models {
    /** Enum for network request status. */
    public enum RequestStatus {
        PENDING,
        AVAILABLE,
        LOST,
        UNAVAILABLE,
        RELEASED
    }

    /** Represents a single network-related event log. */
    public static class NetworkEvent {
        public long timestamp;
        public String type;
        public String detail;

        public NetworkEvent(String type, String detail) {
            this.timestamp = System.currentTimeMillis();
            this.type = type;
            this.detail = detail;
        }
    }

    /** Item representing a network request and its current state. */
    public static class NetworkRequestItem {
        public int id;
        public List<Integer> capabilities;
        public List<Integer> transports;
        public int subId = -1;
        public RequestStatus status = Models.RequestStatus.PENDING;
        public Network network = null;
        public NetworkCapabilities networkCapabilities = null;
        public LinkProperties linkProperties = null;
        public List<NetworkEvent> logs = new ArrayList<>();
        public String diagnosticResult = null;
        public String tdInfo = "[N/A]";

        // Stress Test fields
        public int repeatCount = 1;
        public int currentIteration = 0;
        public boolean isStressTesting = false;
        public boolean isIterationInProgress = false;

        public NetworkRequestItem(
                int id, List<Integer> capabilities, List<Integer> transports, int subId) {
            this.id = id;
            this.capabilities = capabilities;
            this.transports = transports;
            this.subId = subId;
        }
    }

    /** Item representing a system-wide active network. */
    public static class SystemNetworkItem {
        public Network network;
        public NetworkCapabilities capabilities;
        public LinkProperties linkProperties;
        public int subId = -1;
        public String tdInfo = "[N/A]";
        public boolean isOwnRequest = false;
        public NetworkSessionController sessionController;
        public boolean showTerminal = false;
        public boolean isExpanded = false;

        public SystemNetworkItem(Network network) {
            this.network = network;
        }
    }

    /** Item representing an app consuming data on the network. */
    public static class ConsumerInfo {
        public String appName;
        public String dataUsage;
        public String packageName;

        public ConsumerInfo(String appName, String dataUsage, String packageName) {
            this.appName = appName;
            this.dataUsage = dataUsage;
            this.packageName = packageName;
        }
    }
}
