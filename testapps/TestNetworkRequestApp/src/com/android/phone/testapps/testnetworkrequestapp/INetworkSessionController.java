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

import android.app.usage.NetworkStatsManager;
import android.net.ConnectivityManager;

import androidx.lifecycle.LiveData;

import java.util.List;

/** Interface for controlling a network session. */
public interface INetworkSessionController {
    /** Requests the network connection. */
    void requestConnection(ConnectivityManager cm, int subId);

    /** Releases the network connection. */
    void releaseConnection(ConnectivityManager cm);

    /** Executes a ping test. */
    void executePing();

    /** Executes an HTTP test. */
    void executeHttpTest();

    /** Fetches data usage consumers. */
    void fetchConsumers(NetworkStatsManager nsm, int subId);

    /** Returns LiveData for the state of the session. */
    LiveData<Models.RequestStatus> getState();

    /** Returns LiveData for the event logs. */
    LiveData<List<String>> getEventLogs();

    /** Returns LiveData for the pre-computed joined logs. */
    LiveData<String> getJoinedLogs();

    /** Returns LiveData for the consumers. */
    LiveData<List<Models.ConsumerInfo>> getConsumers();

    /** Returns the session ID. */
    String getSessionId();

    /** Returns the capabilities requested for this session. */
    List<Integer> getCapabilities();

    /** Returns the transports requested for this session. */
    List<Integer> getTransports();

    /** Returns the active network for this session. */
    android.net.Network getActiveNetwork();
}
