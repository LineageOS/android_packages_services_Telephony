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

import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.app.Application;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;
import android.os.OutcomeReceiver;
import android.telephony.DataFailCause;
import android.telephony.PreciseDataConnectionState;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;
import android.telephony.data.ApnSetting;
import android.telephony.data.NetworkSlicingConfig;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

/**
 * ViewModel with advanced reflection and logging to extract real-time TD and APN data. Runs in the
 * phone process to access internal stack state.
 */
public class NetworkViewModel extends AndroidViewModel {
    private static final String TAG = "TestNetAppVM";

    // Service state & binding
    private SliceMonitorService mSliceService;
    private boolean mIsBound = false;
    private final MutableLiveData<SliceInfo> mLiveSliceInfo = new MutableLiveData<>(null);
    private final MutableLiveData<SliceInfo> mLastSessionSliceInfo = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> mIsMonitorServiceRunning = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> mIsSimulationActive = new MutableLiveData<>(false);

    private final ServiceConnection mServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName className, IBinder service) {
            SliceMonitorService.LocalBinder binder = (SliceMonitorService.LocalBinder) service;
            mSliceService = binder.getService();
            mIsBound = true;

            // Retrieve last completed session info from service upon connecting
            mLastSessionSliceInfo.postValue(mSliceService.getLastCompletedSessionInfo());

            // Set live stats listener
            mSliceService.setStatsListener(new SliceMonitorService.SliceStatsListener() {
                @Override
                public void onStatsUpdated(SliceInfo info) {
                    mLiveSliceInfo.postValue(info);
                }

                @Override
                public void onSliceDisconnected(SliceInfo finalInfo) {
                    mLiveSliceInfo.postValue(null);
                    mLastSessionSliceInfo.postValue(finalInfo);
                }
            });

            mIsMonitorServiceRunning.postValue(mSliceService.isMonitoring());
            mIsSimulationActive.postValue(mSliceService.isSimulated());
            addGlobalLog("SliceMonitor", "Bound to background monitoring service");
        }

        @Override
        public void onServiceDisconnected(ComponentName arg0) {
            if (mSliceService != null) {
                mSliceService.setStatsListener(null);
            }
            mSliceService = null;
            mIsBound = false;
            mIsMonitorServiceRunning.postValue(false);
            mIsSimulationActive.postValue(false);
            mLiveSliceInfo.postValue(null);
            addGlobalLog("SliceMonitor", "Background service disconnected");
        }
    };

    private final ConnectivityManager mCm;
    private final TelephonyManager mTm;
    private final SubscriptionManager mSm;
    private final Set<Process> mActiveProcesses = Collections.synchronizedSet(new HashSet<>());
    private final ExecutorService mExecutor = Executors.newFixedThreadPool(4);
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    private final MutableLiveData<List<Models.SystemNetworkItem>> mSystemNetworks =
            new MutableLiveData<>(new ArrayList<>());
    private final Map<Network, Models.SystemNetworkItem> mSystemNetworkMap = new HashMap<>();

    private final Map<String, String> mIfaceToApnMap = new ConcurrentHashMap<>();

    private final MutableLiveData<List<Models.NetworkEvent>> mGlobalLogs =
            new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<NetworkSlicingConfig> mSlicingConfig = new MutableLiveData<>();
    private final MutableLiveData<List<SubscriptionInfo>> mActiveSubscriptions =
            new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<List<NetworkSessionController>> mSessions =
            new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<Integer> mSelectedSlot = new MutableLiveData<>(0);
    private final MutableLiveData<List<DataUsageFragment.AppUsageItem>> mAppDataUsage =
            new MutableLiveData<>(new ArrayList<>());

    private final long mAppStartTime = System.currentTimeMillis();
    private final androidx.lifecycle.MediatorLiveData<List<Models.SystemNetworkItem>>
            mFilteredSystemNetworks = new androidx.lifecycle.MediatorLiveData<>();

    private final TelephonyCallback mTelephonyCallback = new SlicingTelephonyCallback();

    private static final Map<Integer, String> CAP_NAMES = new HashMap<>();
    private static final Map<Integer, String> TRANSPORT_NAMES = new HashMap<>();

    static {
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_INTERNET, "INTERNET");
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_MMS, "MMS");
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_SUPL, "SUPL");
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_DUN, "DUN");
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_FOTA, "FOTA");
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_IMS, "IMS");
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_CBS, "CBS");
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_RCS, "RCS");
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_XCAP, "XCAP");
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_EIMS, "EIMS");
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_MCX, "MCX");
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_ENTERPRISE, "ENTERPRISE");
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_VSIM, "VSIM");
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_BIP, "BIP");
        CAP_NAMES.put(NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_LATENCY, "PRIORITIZE_LATENCY");
        CAP_NAMES.put(
                NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_BANDWIDTH, "PRIORITIZE_BANDWIDTH");
        CAP_NAMES.put(
                NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_UNIFIED_COMMUNICATIONS,
                "PRIORITIZE_UNIFIED_COMMUNICATIONS");

        TRANSPORT_NAMES.put(NetworkCapabilities.TRANSPORT_CELLULAR, "CELLULAR");
        TRANSPORT_NAMES.put(NetworkCapabilities.TRANSPORT_WIFI, "WIFI");
        TRANSPORT_NAMES.put(NetworkCapabilities.TRANSPORT_BLUETOOTH, "BLUETOOTH");
        TRANSPORT_NAMES.put(NetworkCapabilities.TRANSPORT_ETHERNET, "ETHERNET");
        TRANSPORT_NAMES.put(NetworkCapabilities.TRANSPORT_VPN, "VPN");
        TRANSPORT_NAMES.put(NetworkCapabilities.TRANSPORT_WIFI_AWARE, "WIFI_AWARE");
        TRANSPORT_NAMES.put(NetworkCapabilities.TRANSPORT_LOWPAN, "LOWPAN");
        TRANSPORT_NAMES.put(NetworkCapabilities.TRANSPORT_SATELLITE, "SATELLITE");
    }

    private final NetworkStatsRepository mStatsRepository;

    public NetworkViewModel(@NonNull Application application) {
        super(application);
        mCm = application.getSystemService(ConnectivityManager.class);
        mTm = application.getSystemService(TelephonyManager.class);
        mSm = application.getSystemService(SubscriptionManager.class);
        mTm.registerTelephonyCallback(application.getMainExecutor(), mTelephonyCallback);
        mStatsRepository = new NetworkStatsRepository(application);

        mSm.addOnSubscriptionsChangedListener(
                application.getMainExecutor(),
                new SubscriptionManager.OnSubscriptionsChangedListener() {
                    @Override
                    public void onSubscriptionsChanged() {
                        Log.d(TAG, "Subscriptions changed, fetching again");
                        fetchActiveSubscriptions();
                    }
                });

        mFilteredSystemNetworks.addSource(mSystemNetworks, networks -> filterNetworks());
        mFilteredSystemNetworks.addSource(mSelectedSlot, slot -> filterNetworks());
        mFilteredSystemNetworks.addSource(mSessions, sessions -> filterNetworks());

        startSystemNetworkMonitoring();
        fetchActiveSubscriptions();

        Runtime.getRuntime()
                .addShutdownHook(
                        new Thread(
                                () -> {
                                    android.util.Log.d(
                                            TAG, "Shutdown hook triggered, releasing sessions");
                                    List<NetworkSessionController> sessions = mSessions.getValue();
                                    if (sessions != null) {
                                        for (NetworkSessionController controller : sessions) {
                                            controller.releaseConnection(mCm);
                                        }
                                    }
                                }));

        // Bind to SliceMonitorService
        Intent intent = new Intent(application, SliceMonitorService.class);
        application.bindService(intent, mServiceConnection, Application.BIND_AUTO_CREATE);
    }

    private void startSystemNetworkMonitoring() {
        NetworkRequest allRequest = new NetworkRequest.Builder().clearCapabilities().build();
        mCm.registerNetworkCallback(
                allRequest,
                new ConnectivityManager.NetworkCallback() {
                    @Override
                    public void onAvailable(@NonNull Network n) {
                        Log.d(TAG, "System Network Available: " + n);
                        updateSystemNetwork(
                                n,
                                i -> {
                                    i.tdInfo =
                                            TelephonyReflectionHelper.getDetailedTdInfo(
                                                    mTm, n, i.linkProperties, mIfaceToApnMap);
                                });
                    }

                    @Override
                    public void onCapabilitiesChanged(
                            @NonNull Network n, @NonNull NetworkCapabilities c) {
                        updateSystemNetwork(
                                n,
                                item -> {
                                    item.capabilities = c;
                                    java.util.Set<Integer> subIds = c.getSubscriptionIds();
                                    if (!subIds.isEmpty()) {
                                        item.subId = subIds.iterator().next();
                                    }
                                    item.tdInfo =
                                            TelephonyReflectionHelper.getDetailedTdInfo(
                                                    mTm, n, item.linkProperties, mIfaceToApnMap);
                                });
                    }

                    @Override
                    public void onLinkPropertiesChanged(
                            @NonNull Network n, @NonNull LinkProperties l) {
                        updateSystemNetwork(
                                n,
                                item -> {
                                    item.linkProperties = l;
                                    item.tdInfo =
                                            TelephonyReflectionHelper.getDetailedTdInfo(
                                                    mTm, n, l, mIfaceToApnMap);
                                });
                    }

                    @Override
                    public void onLost(@NonNull Network n) {
                        Log.d(TAG, "System Network Lost: " + n);
                        synchronized (mSystemNetworkMap) {
                            mSystemNetworkMap.remove(n);
                        }
                        notifySystemNetworksChanged();
                    }
                });
    }

    private interface SystemNetworkUpdater {
        void update(Models.SystemNetworkItem item);
    }

    private void updateSystemNetwork(Network network, SystemNetworkUpdater updater) {
        synchronized (mSystemNetworkMap) {
            Models.SystemNetworkItem item = mSystemNetworkMap.get(network);
            if (item == null) {
                item = new Models.SystemNetworkItem(network);
                mSystemNetworkMap.put(network, item);
            }

            item.isOwnRequest = isOurNetwork(network);
            if (item.isOwnRequest) {
                item.sessionController = findSessionByNetwork(network);
            }

            updater.update(item);
        }
        notifySystemNetworksChanged();
    }

    private boolean isOurNetwork(Network network) {
        List<NetworkSessionController> sessions = mSessions.getValue();
        if (sessions != null) {
            for (NetworkSessionController session : sessions) {
                if (network.equals(session.getActiveNetwork())) {
                    return true;
                }
            }
        }
        return false;
    }

    private void notifySystemNetworksChanged() {
        mMainHandler.post(
                () -> {
                    synchronized (mSystemNetworkMap) {
                        mSystemNetworks.setValue(new ArrayList<>(mSystemNetworkMap.values()));
                    }
                });
    }

    /** Returns LiveData for the list of system networks. */
    public LiveData<List<Models.SystemNetworkItem>> getSystemNetworks() {
        return mSystemNetworks;
    }

    /** Returns LiveData for the list of global logs. */
    public LiveData<List<Models.NetworkEvent>> getGlobalLogs() {
        return mGlobalLogs;
    }

    /** Returns LiveData for the network slicing configuration. */
    public LiveData<NetworkSlicingConfig> getSlicingConfig() {
        return mSlicingConfig;
    }

    /** Returns LiveData for the list of active subscriptions. */
    public LiveData<List<SubscriptionInfo>> getActiveSubscriptions() {
        return mActiveSubscriptions;
    }

    /** Fetches the list of active subscriptions. */
    public void fetchActiveSubscriptions() {
        List<SubscriptionInfo> infos = mSm.getActiveSubscriptionInfoList();
        mActiveSubscriptions.setValue(infos != null ? infos : new ArrayList<>());
    }

    private class SlicingTelephonyCallback extends TelephonyCallback
            implements TelephonyCallback.PreciseDataConnectionStateListener {
        @Override
        public void onPreciseDataConnectionStateChanged(@NonNull PreciseDataConnectionState state) {
            int failCause = state.getLastCauseCode();
            if (failCause != DataFailCause.NONE) {
                addGlobalLog("Telephony", "Data Fail: " + failCause);
                Log.w(TAG, "Data Connection Fail: " + failCause + " for state: " + state);
            }

            ApnSetting apnSetting = state.getApnSetting();
            LinkProperties lp = state.getLinkProperties();
            if (apnSetting != null && lp != null && lp.getInterfaceName() != null) {
                String apn = apnSetting.getApnName();
                Log.d(TAG, "Captured APN: " + apn + " for iface: " + lp.getInterfaceName());
                mIfaceToApnMap.put(lp.getInterfaceName(), apn);
                notifySystemNetworksChanged();
            }
        }
    }

    /** Adds a global log entry. */
    public void addGlobalLog(String type, String detail) {
        mMainHandler.post(
                () -> {
                    List<Models.NetworkEvent> current = mGlobalLogs.getValue();
                    if (current != null) {
                        List<Models.NetworkEvent> updated = new ArrayList<>(current);
                        updated.add(0, new Models.NetworkEvent(type, detail));
                        mGlobalLogs.setValue(updated);
                    }
                });
    }

    /** Fetches the network slicing configuration. */
    public void fetchSlicingConfig() {
        mTm.getNetworkSlicingConfiguration(
                getApplication().getMainExecutor(),
                new OutcomeReceiver<
                        NetworkSlicingConfig, TelephonyManager.NetworkSlicingException>() {
                    @Override
                    public void onResult(NetworkSlicingConfig r) {
                        mSlicingConfig.setValue(r);
                        addGlobalLog("Telephony", "Slicing Config updated");
                    }

                    @Override
                    public void onError(TelephonyManager.NetworkSlicingException e) {
                        addGlobalLog("Error", "Slicing fetch failed: " + e.getMessage());
                    }
                });
    }

    public LiveData<List<DataUsageFragment.AppUsageItem>> getAppDataUsage() {
        return mAppDataUsage;
    }

    public LiveData<Integer> getSelectedSlot() {
        return mSelectedSlot;
    }

    /** Fetches app data usage. */
    public void fetchAppDataUsage() {
        Log.d(TAG, "fetchAppDataUsage called");
        Integer selectedSlot = mSelectedSlot.getValue();
        List<SubscriptionInfo> subs = mActiveSubscriptions.getValue();
        int subId = -1;
        if (subs != null && selectedSlot != null) {
            for (SubscriptionInfo info : subs) {
                if (info.getSimSlotIndex() == selectedSlot) {
                    subId = info.getSubscriptionId();
                    break;
                }
            }
        }
        mStatsRepository.fetchAppDataUsage(subId, mAppStartTime, mAppDataUsage);
    }

    /** Converts a list of capability integers to a readable string. */
    public String getReadableCaps(List<Integer> caps) {
        if (caps == null || caps.isEmpty()) {
            return "NONE";
        }
        return caps.stream()
                .map(c -> CAP_NAMES.getOrDefault(c, String.valueOf(c)))
                .collect(Collectors.joining(", "));
    }

    /** Converts a list of transport integers to a readable string. */
    public String getReadableTransports(List<Integer> transports) {
        if (transports == null || transports.isEmpty()) {
            return "NONE";
        }
        return transports.stream()
                .map(t -> TRANSPORT_NAMES.getOrDefault(t, String.valueOf(t)))
                .collect(Collectors.joining(", "));
    }

    /** Extracts REAL Traffic Descriptor info using TelephonyReflectionHelper. */
    public String getDetailedTdInfo(@Nullable Network network, @Nullable LinkProperties lp) {
        return TelephonyReflectionHelper.getDetailedTdInfo(mTm, network, lp, mIfaceToApnMap);
    }

    /** Creates a new network request with specified parameters. */
    private void notifySessionsChanged() {
        mMainHandler.post(
                () -> {
                    if (mSessions.getValue() != null) {
                        mSessions.setValue(new ArrayList<>(mSessions.getValue()));
                    }
                });
    }

    public LiveData<List<NetworkSessionController>> getSessions() {
        return mSessions;
    }

    /** Selects the phone slot index. */
    public void selectPhone(int slotIndex) {
        addGlobalLog("Interaction", "Selected Phone Slot: " + slotIndex);
        mSelectedSlot.setValue(slotIndex);
    }

    private void filterNetworks() {
        List<Models.SystemNetworkItem> allNetworks = mSystemNetworks.getValue();
        Integer selectedSlot = mSelectedSlot.getValue();
        if (allNetworks == null || selectedSlot == null) return;

        List<SubscriptionInfo> subs = mActiveSubscriptions.getValue();
        int targetSubId = -1;
        if (subs != null) {
            for (SubscriptionInfo info : subs) {
                if (info.getSimSlotIndex() == selectedSlot) {
                    targetSubId = info.getSubscriptionId();
                    break;
                }
            }
        }

        int finalTargetSubId = targetSubId;
        List<Models.SystemNetworkItem> filtered =
                allNetworks.stream()
                        .filter(n -> n.subId == finalTargetSubId)
                        .collect(Collectors.toList());

        List<Models.SystemNetworkItem> resultList = new java.util.ArrayList<>(filtered);

        // Add pending sessions
        List<NetworkSessionController> sessions = mSessions.getValue();
        if (sessions != null) {
            for (NetworkSessionController session : sessions) {
                if (session.getActiveNetwork() == null) {
                    Models.SystemNetworkItem pendingItem = new Models.SystemNetworkItem(null);
                    pendingItem.isOwnRequest = true;
                    pendingItem.sessionController = session;
                    resultList.add(pendingItem);
                }
            }
        }

        mFilteredSystemNetworks.setValue(resultList);
    }

    public LiveData<List<Models.SystemNetworkItem>> getFilteredSystemNetworks() {
        return mFilteredSystemNetworks;
    }

    /** Creates a new network request session. */
    /** Creates a new network request with default enterpriseId (-1). */
    public void createNewNetworkRequest(
            List<Integer> caps, List<Integer> trans, int timeoutMs, int repeatCount) {
        createNewNetworkRequest(caps, trans, timeoutMs, repeatCount, -1);
    }

    /** Creates a new network request with specified parameters and enterpriseId. */
    public void createNewNetworkRequest(
            List<Integer> caps, List<Integer> trans, int timeoutMs, int repeatCount,
            int enterpriseId) {
        addGlobalLog("Interaction",
                "Creating new network request with enterpriseId=" + enterpriseId);
        NetworkSessionController controller = new NetworkSessionController(caps, trans);
        controller.setTimeout(timeoutMs);
        controller.setRepeatCount(repeatCount);
        controller.setEnterpriseId(enterpriseId);
        controller.setListener(() -> notifySessionsChanged());

        List<NetworkSessionController> current = new ArrayList<>(mSessions.getValue());
        current.add(0, controller);
        mSessions.setValue(current);

        // Find subId for selected slot
        Integer selectedSlot = mSelectedSlot.getValue();
        List<android.telephony.SubscriptionInfo> subs = mActiveSubscriptions.getValue();
        int targetSubId = -1;
        if (selectedSlot != null && subs != null) {
            for (android.telephony.SubscriptionInfo info : subs) {
                if (info.getSimSlotIndex() == selectedSlot) {
                    targetSubId = info.getSubscriptionId();
                    break;
                }
            }
        }

        controller.requestConnection(mCm, targetSubId);
    }

    /** Removes a network session by its ID. */
    public void removeSession(String sessionId) {
        addGlobalLog("Interaction", "Removing session: " + sessionId);
        List<NetworkSessionController> current = mSessions.getValue();
        if (current != null) {
            NetworkSessionController target = null;
            for (NetworkSessionController c : current) {
                if (c.getSessionId().equals(sessionId)) {
                    target = c;
                    break;
                }
            }
            if (target != null) {
                target.releaseConnection(mCm);
                List<NetworkSessionController> updated =
                        current.stream()
                                .filter(c -> !c.getSessionId().equals(sessionId))
                                .collect(Collectors.toList());
                mSessions.setValue(updated);
            }
        }
    }

    /** Dispatches a ping test for a session. */
    public void dispatchPingTest(String sessionId) {
        addGlobalLog("Interaction", "Dispatching Ping for session: " + sessionId);
        NetworkSessionController controller = findSessionById(sessionId);
        if (controller != null) {
            controller.executePing();
        }
    }

    /** Dispatches an HTTP test for a session. */
    public void dispatchHttpTest(String sessionId) {
        addGlobalLog("Interaction", "Dispatching HTTP Test for session: " + sessionId);
        NetworkSessionController controller = findSessionById(sessionId);
        if (controller != null) {
            controller.executeHttpTest();
        }
    }

    /** Finds session ID by network. */
    public String findSessionIdByNetwork(android.net.Network network) {
        if (network == null) return null;
        List<NetworkSessionController> sessions = mSessions.getValue();
        if (sessions != null) {
            for (NetworkSessionController c : sessions) {
                if (network.equals(c.getActiveNetwork())) {
                    return c.getSessionId();
                }
            }
        }
        return null;
    }

    /** Finds session by network. */
    public NetworkSessionController findSessionByNetwork(android.net.Network network) {
        List<NetworkSessionController> sessions = mSessions.getValue();
        if (sessions != null) {
            for (NetworkSessionController c : sessions) {
                if (network.equals(c.getActiveNetwork())) {
                    return c;
                }
            }
        }
        return null;
    }

    /** Finds session by ID. */
    public NetworkSessionController findSessionById(String sessionId) {
        List<NetworkSessionController> current = mSessions.getValue();
        if (current == null) return null;
        for (NetworkSessionController c : current) {
            if (c.getSessionId().equals(sessionId)) return c;
        }
        return null;
    }

    /** Returns LiveData for active slice stats updates. */
    public LiveData<SliceInfo> getLiveSliceInfo() {
        return mLiveSliceInfo;
    }

    /** Returns LiveData for the last completed session metrics summary. */
    public LiveData<SliceInfo> getLastSessionSliceInfo() {
        return mLastSessionSliceInfo;
    }

    /** Clears the last completed session metrics history. */
    public void clearLastSessionSliceInfo() {
        mLastSessionSliceInfo.setValue(null);
        if (mIsBound && mSliceService != null) {
            mSliceService.clearLastCompletedSessionInfo();
        }
    }

    /** Returns LiveData indicating whether the background monitoring service is active. */
    public LiveData<Boolean> getIsMonitorServiceRunning() {
        return mIsMonitorServiceRunning;
    }

    /** Returns LiveData indicating whether simulation connected mode is active. */
    public LiveData<Boolean> getIsSimulationActive() {
        return mIsSimulationActive;
    }

    /** Starts background slice usage monitoring as a Foreground Service. */
    public void startSliceMonitor() {
        Log.d(TAG, "startSliceMonitor called");
        Intent intent = new Intent(getApplication(), SliceMonitorService.class);
        intent.setAction(SliceMonitorService.ACTION_START);
        getApplication().startForegroundService(intent);
        mIsMonitorServiceRunning.postValue(true);
        mIsSimulationActive.postValue(false);
    }

    /** Stops background slice usage monitoring. */
    public void stopSliceMonitor() {
        Log.d(TAG, "stopSliceMonitor called");
        Intent intent = new Intent(getApplication(), SliceMonitorService.class);
        intent.setAction(SliceMonitorService.ACTION_STOP);
        getApplication().startService(intent);
        mIsMonitorServiceRunning.postValue(false);
        mIsSimulationActive.postValue(false);
    }

    /** Starts simulated 5G slice session metrics mock updates in Foreground Service. */
    public void startSliceSimulation() {
        Log.d(TAG, "startSliceSimulation called");
        Intent intent = new Intent(getApplication(), SliceMonitorService.class);
        intent.setAction(SliceMonitorService.ACTION_SIMULATE_CONNECT);
        getApplication().startForegroundService(intent);
        mIsMonitorServiceRunning.postValue(true);
        mIsSimulationActive.postValue(true);
    }

    /** Stops simulated metrics updates. */
    public void stopSliceSimulation() {
        Log.d(TAG, "stopSliceSimulation called");
        Intent intent = new Intent(getApplication(), SliceMonitorService.class);
        intent.setAction(SliceMonitorService.ACTION_SIMULATE_DISCONNECT);
        getApplication().startService(intent);
        mIsSimulationActive.postValue(false);
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        mTm.unregisterTelephonyCallback(mTelephonyCallback);

        // Unbind from SliceMonitorService
        if (mIsBound) {
            if (mSliceService != null) {
                mSliceService.setStatsListener(null);
            }
            getApplication().unbindService(mServiceConnection);
            mIsBound = false;
        }

        // Release new sessions
        if (mSessions.getValue() != null) {
            for (NetworkSessionController controller : mSessions.getValue()) {
                controller.releaseConnection(mCm);
            }
        }

        synchronized (mActiveProcesses) {
            for (Process p : mActiveProcesses) {
                p.destroy();
            }
            mActiveProcesses.clear();
        }
        mExecutor.shutdownNow();
    }
}
