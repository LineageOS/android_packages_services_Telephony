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
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.TelephonyNetworkSpecifier;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Controller for managing a single network request session. */
public class NetworkSessionController implements INetworkSessionController {
    private final String mSessionId;
    private final MutableLiveData<Models.RequestStatus> mState =
            new MutableLiveData<>(Models.RequestStatus.PENDING);
    private final MutableLiveData<List<String>> mEventLogs =
            new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<String> mJoinedLogs = new MutableLiveData<>("");
    private final MutableLiveData<List<Models.ConsumerInfo>> mConsumers =
            new MutableLiveData<>(new ArrayList<>());

    private final List<Integer> mCapabilities;
    private final List<Integer> mTransports;
    private ConnectivityManager.NetworkCallback mNetworkCallback;
    private Network mActiveNetwork;
    private android.net.LinkProperties mActiveLinkProperties;

    private int mSubId = -1;
    private int mTimeoutMs = 0;
    private int mEnterpriseId = -1;
    private int mRepeatCount = 1;
    private int mCurrentIteration = 0;
    private boolean mIsStressTesting = false;
    private boolean mIsIterationInProgress = false;
    private final android.os.Handler mMainHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());

    /** Listener for state changes. */
    public interface Listener {
        /** Called when the state of the session changes. */
        void onStateChanged();
    }

    private Listener mListener;

    /** Sets the listener for state changes. */
    public void setListener(Listener l) {
        this.mListener = l;
    }

    /** Constructor. */
    public NetworkSessionController(List<Integer> capabilities, List<Integer> transports) {
        this.mSessionId = UUID.randomUUID().toString();
        this.mCapabilities = capabilities;
        this.mTransports = transports;
    }

    /** Sets the timeout for the network request. */
    public void setTimeout(int timeoutMs) {
        this.mTimeoutMs = timeoutMs;
    }

    /** Sets the repeat count for stress testing. */
    public void setRepeatCount(int repeatCount) {
        this.mRepeatCount = repeatCount;
        this.mIsStressTesting = (repeatCount > 1);
        if (this.mIsStressTesting) {
            this.mCurrentIteration = 1;
        }
    }

    /** Sets the enterprise ID for the network request. */
    public void setEnterpriseId(int enterpriseId) {
        this.mEnterpriseId = enterpriseId;
    }

    /** Requests the network. */
    @Override
    public void requestConnection(ConnectivityManager cm, int subId) {
        this.mSubId = subId;
        mState.setValue(Models.RequestStatus.PENDING);

        NetworkRequest.Builder builder = new NetworkRequest.Builder();
        for (Integer cap : mCapabilities) {
            builder.addCapability(cap);
        }
        for (Integer trans : mTransports) {
            builder.addTransportType(trans);
        }
        if (subId != -1) {
            builder.setNetworkSpecifier(
                    new TelephonyNetworkSpecifier.Builder().setSubscriptionId(subId).build());
        }
        if (mCapabilities.contains(NetworkCapabilities.NET_CAPABILITY_ENTERPRISE)
                && mEnterpriseId != -1) {
            try {
                Field f = NetworkRequest.Builder.class.getDeclaredField("mNetworkCapabilities");
                f.setAccessible(true);
                NetworkCapabilities nc = (NetworkCapabilities) f.get(builder);

                Method m = NetworkCapabilities.class.getDeclaredMethod(
                        "addEnterpriseId", int.class);
                m.setAccessible(true);
                m.invoke(nc, mEnterpriseId);

                addLog("Successfully added Enterprise ID: " + mEnterpriseId + " via reflection");
            } catch (Exception e) {
                addLog("Failed to add Enterprise ID via reflection: " + e.getMessage());
                android.util.Log.e(
                        "NetworkSessionController", "Reflection failed for addEnterpriseId", e);
            }
        }

        NetworkRequest request = builder.build();

        mNetworkCallback =
                new ConnectivityManager.NetworkCallback() {
                    @Override
                    public void onAvailable(Network network) {
                        mActiveNetwork = network;
                        mState.postValue(Models.RequestStatus.AVAILABLE);
                        if (mListener != null) mListener.onStateChanged();

                        if (mIsStressTesting && !mIsIterationInProgress) {
                            mIsIterationInProgress = true;
                            addLog("Stress test: wait and release for session " + mSessionId);
                            mMainHandler.postDelayed(
                                    () -> {
                                        if (mIsStressTesting
                                                && mState.getValue()
                                                        == Models.RequestStatus.AVAILABLE) {
                                            addLog("Stress test: releasing session " + mSessionId);
                                            releaseConnection(cm);
                                        }
                                    },
                                    3000);
                        }
                    }

                    @Override
                    public void onLinkPropertiesChanged(
                            Network network, android.net.LinkProperties lp) {
                        mActiveLinkProperties = lp;
                        if (mListener != null) mListener.onStateChanged();
                    }

                    @Override
                    public void onLost(Network network) {
                        mActiveNetwork = null;
                        mState.postValue(Models.RequestStatus.LOST);
                        if (mListener != null) mListener.onStateChanged();
                        checkStressTestNextStep(cm);
                    }

                    @Override
                    public void onUnavailable() {
                        mState.postValue(Models.RequestStatus.UNAVAILABLE);
                        if (mListener != null) mListener.onStateChanged();
                        checkStressTestNextStep(cm);
                    }
                };

        if (mTimeoutMs > 0) {
            cm.requestNetwork(request, mNetworkCallback, mTimeoutMs);
        } else {
            cm.requestNetwork(request, mNetworkCallback);
        }
    }

    /** Releases the network connection. */
    @Override
    public void releaseConnection(ConnectivityManager cm) {
        mState.setValue(Models.RequestStatus.RELEASED);
        if (mNetworkCallback != null) {
            cm.unregisterNetworkCallback(mNetworkCallback);
            mNetworkCallback = null;
        }
    }

    @Override
    public void executePing() {
        addLog("Executing Ping...");
        if (mActiveNetwork == null) {
            addLog("Ping Failed: No active network");
            return;
        }

        new Thread(
                        () -> {
                            Process process = null;
                            try {
                                List<String> cmd = new java.util.ArrayList<>();
                                cmd.add("/system/bin/ping");
                                cmd.add("-c");
                                cmd.add("3");
                                cmd.add("-w");
                                cmd.add("5");
                                if (mActiveLinkProperties != null
                                        && mActiveLinkProperties.getInterfaceName() != null) {
                                    cmd.add("-I");
                                    cmd.add(mActiveLinkProperties.getInterfaceName());
                                }
                                cmd.add("8.8.8.8");

                                process = new ProcessBuilder(cmd).redirectErrorStream(true).start();

                                try (java.io.BufferedReader r =
                                        new java.io.BufferedReader(
                                                new java.io.InputStreamReader(
                                                        process.getInputStream()))) {
                                    String l;
                                    while ((l = r.readLine()) != null) {
                                        addLog(l);
                                    }
                                }
                                process.waitFor();
                                addLog("");
                            } catch (Exception e) {
                                addLog("Ping Error: " + e.getMessage());
                                addLog("");
                            } finally {
                                if (process != null) {
                                    process.destroy();
                                }
                            }
                        })
                .start();
    }

    /** Executes an HTTP test. */
    @Override
    public void executeHttpTest() {
        addLog("Executing HTTP Test...");
        if (mActiveNetwork == null) {
            addLog("HTTP Test Failed: No active network");
            return;
        }

        new Thread(
                        () -> {
                            java.net.HttpURLConnection urlConnection = null;
                            try {
                                URL url =
                                        URI.create("https://clients3.google.com/generate_204")
                                                .toURL();
                                urlConnection =
                                        (HttpURLConnection) mActiveNetwork.openConnection(url);
                                urlConnection.setConnectTimeout(5000);
                                urlConnection.setReadTimeout(5000);
                                int responseCode = urlConnection.getResponseCode();

                                // Consume the input/error stream to allow connection reuse
                                try (java.io.InputStream in = urlConnection.getInputStream()) {
                                    byte[] buffer = new byte[1024];
                                    while (in.read(buffer) != -1) {
                                        // consume stream
                                    }
                                }

                                addLog("HTTP Test Result: " + responseCode);
                                addLog("");
                            } catch (Exception e) {
                                addLog("HTTP Test Exception: " + e.getMessage());
                                addLog("");
                            } finally {
                                if (urlConnection != null) {
                                    urlConnection.disconnect();
                                }
                            }
                        })
                .start();
    }

    /** Fetches data usage consumers. */
    @Override
    public void fetchConsumers(NetworkStatsManager nsm, int subId) {
        List<Models.ConsumerInfo> simulatedConsumers = new ArrayList<>();
        simulatedConsumers.add(new Models.ConsumerInfo("System", "150 KB", "android"));
        simulatedConsumers.add(
                new Models.ConsumerInfo(
                        "TestApp", "23 KB", "com.android.phone.testapps.testnetworkrequestapp"));
        mConsumers.postValue(simulatedConsumers);
    }

    /** Returns LiveData for the state of the session. */
    @Override
    public LiveData<Models.RequestStatus> getState() {
        return mState;
    }

    /** Returns LiveData for the event logs. */
    @Override
    public LiveData<List<String>> getEventLogs() {
        return mEventLogs;
    }

    /** Returns LiveData for the pre-computed joined logs. */
    @Override
    public LiveData<String> getJoinedLogs() {
        return mJoinedLogs;
    }

    /** Returns LiveData for the consumers. */
    @Override
    public LiveData<List<Models.ConsumerInfo>> getConsumers() {
        return mConsumers;
    }

    /** Returns the session ID. */
    @Override
    public String getSessionId() {
        return mSessionId;
    }

    /** Returns the capabilities requested for this session. */
    @Override
    public List<Integer> getCapabilities() {
        return mCapabilities;
    }

    /** Returns the transports requested for this session. */
    @Override
    public List<Integer> getTransports() {
        return mTransports;
    }

    /** Returns the active network for this session. */
    @Override
    public android.net.Network getActiveNetwork() {
        return mActiveNetwork;
    }

    private void checkStressTestNextStep(ConnectivityManager cm) {
        if (mIsStressTesting && mIsIterationInProgress) {
            mIsIterationInProgress = false;
            if (mCurrentIteration < mRepeatCount) {
                mCurrentIteration++;
                addLog(
                        "Scheduling next iteration ("
                                + mCurrentIteration
                                + ") for session "
                                + mSessionId);
                mMainHandler.postDelayed(
                        () -> {
                            if (mIsStressTesting) {
                                mState.postValue(Models.RequestStatus.PENDING);
                                addLog("Executing next iteration for session " + mSessionId);
                                requestConnection(cm, this.mSubId);
                            }
                        },
                        3000);
            } else {
                addLog("Stress test finished for session " + mSessionId);
                mIsStressTesting = false;
            }
        }
    }

    private void addLog(String log) {
        mMainHandler.post(
                () -> {
                    List<String> currentLogs = mEventLogs.getValue();
                    if (currentLogs == null) currentLogs = new ArrayList<>();
                    currentLogs.add(log);
                    mEventLogs.setValue(currentLogs);

                    String currentJoined = mJoinedLogs.getValue();
                    if (currentJoined == null || currentJoined.isEmpty()) {
                        mJoinedLogs.setValue(log);
                    } else {
                        mJoinedLogs.setValue(currentJoined + "\n" + log);
                    }

                    if (mListener != null) {
                        mListener.onStateChanged();
                    }
                });
    }
}
