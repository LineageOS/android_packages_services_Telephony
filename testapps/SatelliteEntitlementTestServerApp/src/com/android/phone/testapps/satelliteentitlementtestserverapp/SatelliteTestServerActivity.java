/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.phone.testapps.satelliteentitlementtestserverapp;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.telephony.SubscriptionManager;
import android.text.TextUtils;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Activity related to SatelliteTestServerActivity.
 */
public class SatelliteTestServerActivity extends Activity {
    private static final String TAG = "SatelliteTestActivity";
    private static final int HTTP_RESPONSE_CODE_DEFAULT = -1;
    public static final int HTTP_RESPONSE_CODE_OK = 200;
    public static final int HTTP_RESPONSE_CODE_INTERNAL_SERVER_ERROR = 500;
    public static final int HTTP_RESPONSE_CODE_SERVICE_UNAVAILABLE = 503;
    private static final int ENTITLEMENT_STATUS_DISABLED = 0;
    private static final int ENTITLEMENT_STATUS_ENABLED = 1;
    private static final int ENTITLEMENT_STATUS_INCOMPATIBLE = 2;
    private static final int ENTITLEMENT_STATUS_PROVISIONING = 3;
    private static final int RESPONSE_CODE_503_NO_RETRY_AFTER = -2;
    private static final long DELAY_DURATION_MILLISECONDS = 1000; // 1 seconds
    private static final String DEFAULT_PLMN_LIST = "\"PLMNAllowed\":[{"
            + "\"PLMN\":\"40445\",\"PurchaseCapable\": false,"
            + "\"DataPlanType\":\"metered\",\"AllowedServicesInfo\":[{"
            + "\"AllowedServices\":{\"ServiceType\":\"data\","
            + "\"ServicePolicy\":\"unconstrained\"}}]}]";
    private boolean mIsServerUp = false;
    private volatile int mEntitlementStatus = ENTITLEMENT_STATUS_ENABLED;
    private static volatile int sResponseCode = HTTP_RESPONSE_CODE_OK;
    private int mResponseCount = 0;
    private volatile boolean mUserInputPlmnList = false;
    private SatelliteInfoUiUpdater mSatelliteInfoUiUpdater;
    private Button mServerButton, mRefreshButton;
    private TextView mServerStatusTextView, mClientRequestTextView, mServerResponseTextView,
            mPlmnsDisplayTextView, mNtnStatusTextView, mUsingNtnTextView,
            mAvailableServicesTextView, mCurrentPlmnTextView;
    private EditText mPlmnChangeEditText;
    private Handler mUiHandler;
    private SimpleAndroidHttpServer mTestHttpServer;

    // Lock for synchronizing access to in-memory state collections and serialized payload
    private final Object mLock = new Object();

    // Cache of the serialized PLMN payload to be read safely by HTTP server threads
    private String mSerializedPlmnPayload = DEFAULT_PLMN_LIST;

    // Structured in-memory state collections representing the payload
    private final List<AllowedPlmnState> mAllowedPlmnsList = new ArrayList<>();
    private final List<String> mBarredPlmnsList = new ArrayList<>();

    public void updateUiWithCurrentSatelliteInfo(boolean isDelayReq) {
        Runnable delayedTaskRunnable = () -> {
            // --- This code runs on the UI thread ---
            Log.d(TAG, "Delayed task is executing...");
            mSatelliteInfoUiUpdater.updateCurrentPlmnTextView(mCurrentPlmnTextView);
            mSatelliteInfoUiUpdater.updateSatellitePlmnTextView(mPlmnsDisplayTextView);
            mSatelliteInfoUiUpdater.updateNtnStatusTextView(mNtnStatusTextView);
            mSatelliteInfoUiUpdater.updateCurrentNtnStatusTextView(mUsingNtnTextView);
            mSatelliteInfoUiUpdater.updateAvailableServicesTextView(mAvailableServicesTextView);
            mRefreshButton.setVisibility(View.VISIBLE);
        };
        mUiHandler.postDelayed(delayedTaskRunnable, (isDelayReq) ? DELAY_DURATION_MILLISECONDS : 0);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.satellite_activity);
        Utils.setupEdgeToEdge(this);
        mServerStatusTextView = findViewById(R.id.serverStatusTextView);
        mClientRequestTextView = findViewById(R.id.clientRequestTextView);
        mServerResponseTextView = findViewById(R.id.serverResponseCodeTextView);
        mPlmnsDisplayTextView = findViewById(R.id.getPlmnsDisplay);
        mNtnStatusTextView = findViewById(R.id.getIsNtn);
        mUsingNtnTextView = findViewById(R.id.getIsUsingNtn);
        mAvailableServicesTextView = findViewById(R.id.availableServices);

        mSatelliteInfoUiUpdater = new SatelliteInfoUiUpdater(this);
        mCurrentPlmnTextView = findViewById(R.id.currentPlmn);
        mSatelliteInfoUiUpdater.updateCurrentPlmnTextView(mCurrentPlmnTextView);
        mServerButton = findViewById(R.id.serverButton);
        mUiHandler = new Handler(Looper.getMainLooper());
        mServerButton.setOnClickListener(view -> {
            if (mIsServerUp) {
                stopServer();
                mIsServerUp = false;
                mSatelliteInfoUiUpdater.disableSatelliteEntitlementConfig();
            } else if (mSatelliteInfoUiUpdater.getActiveSubId()
                    != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                startServer();
                mIsServerUp = true;
                Runnable delayedTaskRunnable =
                        () -> mSatelliteInfoUiUpdater.enableSatelliteEntitlementConfig();
                mUiHandler.postDelayed(delayedTaskRunnable, DELAY_DURATION_MILLISECONDS);
            } else {
                Log.d(TAG, "MainActivity onCreate: Invalid Sub");
                Toast.makeText(this, "Invalid Subscription", Toast.LENGTH_SHORT).show();
            }
        });

        AdapterView entitlementStatusSpinner = findViewById(R.id.entitlementStatusSpinner);
        ArrayAdapter<CharSequence> entitlementArrayAdapter = ArrayAdapter.createFromResource(this,
                R.array.entitlement_status_for_satellite, android.R.layout.simple_spinner_item);
        entitlementArrayAdapter.setDropDownViewResource(android.R.layout.simple_spinner_item);
        entitlementStatusSpinner.setAdapter(entitlementArrayAdapter);
        entitlementStatusSpinner.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> parent, View view, int position,
                            long id) {
                        updateSatelliteEntitlementStatus(
                                parent.getItemAtPosition(position).toString());
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {
                    }
                });

        mPlmnChangeEditText = findViewById(R.id.plmnChangeEditText);
        Button plmnChangeButton = findViewById(R.id.plmnChangeButton);
        Button plmnRestroreButton = findViewById(R.id.plmnRestoreButton);
        // Load default payload string into the text box
        mPlmnChangeEditText.setText(DEFAULT_PLMN_LIST);

        // REVERSE SYNC ON BOOT: Initialize the in-memory state lists from the default payload
        syncEditTextToState();
        mUserInputPlmnList = false;

        mPlmnChangeEditText.setOnTouchListener((v, event) -> {
            if (v.getId() == R.id.plmnChangeEditText) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
                switch (event.getAction() & MotionEvent.ACTION_MASK) {
                    case MotionEvent.ACTION_UP:
                        v.getParent().requestDisallowInterceptTouchEvent(false);
                        break;
                }
            }
            return false;
        });

        // REVERSE SYNC: Parses manual text edits inside the text box back into the in-memory lists
        plmnChangeButton.setOnClickListener(v -> {
            boolean success = syncEditTextToState();
            if (success) {
                // Re-serialize to format the JSON cleanly inside the textbox
                syncStateToEditText();
                Toast.makeText(this, "Manual text changes applied!", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Failed to apply: Invalid JSON format in textbox",
                        Toast.LENGTH_LONG).show();
            }
        });

        // RESTORE DEFAULT PAYLOAD
        plmnRestroreButton.setOnClickListener(v -> {
            mPlmnChangeEditText.setText(DEFAULT_PLMN_LIST);
            syncEditTextToState();
            mUserInputPlmnList = false;
            Toast.makeText(this, "Restored default payload!", Toast.LENGTH_SHORT).show();
        });

        AdapterView responseSpinner = findViewById(R.id.responseSpinner);
        ArrayAdapter<CharSequence> responseArrayAdapter = ArrayAdapter.createFromResource(this,
                R.array.response, android.R.layout.simple_spinner_item);
        responseArrayAdapter.setDropDownViewResource(android.R.layout.simple_spinner_item);
        responseSpinner.setAdapter(responseArrayAdapter);
        responseSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String responseCode = parent.getItemAtPosition(position).toString();
                updateResponseCode(responseCode);
                Log.d(TAG, "Response code is changed to " + responseCode);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        mRefreshButton = findViewById(R.id.refreshButton);
        mRefreshButton.setOnClickListener(view -> updateUiWithCurrentSatelliteInfo(false));

        initPayloadBuilder();
    }

    // Initialize new UI components in onCreate
    private void initPayloadBuilder() {
        EditText plmnIdBuilder = findViewById(R.id.plmnIdBuilder);
        CheckBox purchaseCapableCheckBox = findViewById(R.id.purchaseCapableCheckBox);
        CheckBox dataPlanTypeCheckBox = findViewById(R.id.dataPlanTypeCheckBox);
        Spinner dataPlanTypeSpinner = findViewById(R.id.dataPlanTypeSpinner);
        CheckBox dataServiceCheckBox = findViewById(R.id.dataServiceCheckBox);
        Spinner dataServicePolicySpinner = findViewById(R.id.dataServicePolicySpinner);
        CheckBox voiceServiceCheckBox = findViewById(R.id.voiceServiceCheckBox);
        Spinner voiceServicePolicySpinner = findViewById(R.id.voiceServicePolicySpinner);
        Button addPlmnButton = findViewById(R.id.addPlmnButton);

        EditText barredPlmnIdBuilder = findViewById(R.id.barredPlmnIdBuilder);
        Button barPlmnButton = findViewById(R.id.barPlmnButton);
        Button clearAllButton = findViewById(R.id.clearAllButton);

        setupBuilderSpinner(dataPlanTypeSpinner, R.array.data_plan_type_array);
        setupBuilderSpinner(dataServicePolicySpinner, R.array.service_policy_array);
        setupBuilderSpinner(voiceServicePolicySpinner, R.array.service_policy_array);

        addPlmnButton.setOnClickListener(v -> {
            String plmnId = plmnIdBuilder.getText().toString().trim();
            if (TextUtils.isEmpty(plmnId)) {
                Toast.makeText(this, "Please enter a PLMN ID", Toast.LENGTH_SHORT).show();
                return;
            }

            // Use the helper to create the state
            AllowedPlmnState newState = createAllowedPlmnState(
                    plmnId,
                    purchaseCapableCheckBox.isChecked(),
                    dataPlanTypeCheckBox.isChecked(),
                    dataPlanTypeSpinner.getSelectedItem().toString(),
                    dataServiceCheckBox.isChecked(),
                    dataServicePolicySpinner.getSelectedItem().toString(),
                    voiceServiceCheckBox.isChecked(),
                    voiceServicePolicySpinner.getSelectedItem().toString()
            );

            // Use the helper to add or update the list
            addOrUpdateAllowedPlmn(newState);

            // 4. Forward Sync: Re-serialize states into textbox
            syncStateToEditText();
            Toast.makeText(this, "PLMN " + plmnId + " integrated successfully!",
                    Toast.LENGTH_SHORT).show();

            // 5. Reset builder fields
            plmnIdBuilder.setText("");
            purchaseCapableCheckBox.setChecked(false);
            dataPlanTypeCheckBox.setChecked(false);
            dataServiceCheckBox.setChecked(false);
            voiceServiceCheckBox.setChecked(false);
            dataPlanTypeSpinner.setSelection(0);
            dataServicePolicySpinner.setSelection(0);
            voiceServicePolicySpinner.setSelection(0);
        });

        barPlmnButton.setOnClickListener(v -> {
            String plmnId = barredPlmnIdBuilder.getText().toString().trim();
            if (TextUtils.isEmpty(plmnId)) {
                Toast.makeText(this, "Please enter a PLMN ID", Toast.LENGTH_SHORT).show();
                return;
            }

            // Add barred PLMN to list in-memory, preventing duplicates
            synchronized (mLock) {
                if (!mBarredPlmnsList.contains(plmnId)) {
                    mBarredPlmnsList.add(plmnId);
                }
            }

            // Forward Sync: Re-serialize states into textbox
            syncStateToEditText();
            Toast.makeText(this, "Barred PLMN " + plmnId + " integrated successfully!",
                    Toast.LENGTH_SHORT).show();

            // Reset input
            barredPlmnIdBuilder.setText("");
        });

        clearAllButton.setOnClickListener(v -> {
            // Clear lists in-memory and forward sync
            synchronized (mLock) {
                mAllowedPlmnsList.clear();
                mBarredPlmnsList.clear();
            }
            syncStateToEditText();
            Toast.makeText(this, "Cleared all PLMN lists!", Toast.LENGTH_SHORT).show();
        });
    }

    private void setupBuilderSpinner(Spinner spinner, int arrayResId) {
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(this,
                arrayResId, android.R.layout.simple_spinner_item);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
    }

    private static final int REQUEST_CODE_PHONE_STATE = 1;

    @Override
    protected void onResume() {
        super.onResume();
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_PHONE_STATE},
                    REQUEST_CODE_PHONE_STATE);
        }
        mSatelliteInfoUiUpdater.registerTelephonyCallback();
    }

    @Override
    protected void onPause() {
        super.onPause();
        mSatelliteInfoUiUpdater.unRegisterTelephonyCallback();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopServer();
        if (mSatelliteInfoUiUpdater != null) {
            mSatelliteInfoUiUpdater.disableSatelliteEntitlementConfig();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
            int[] grantResults) {
        if (requestCode == REQUEST_CODE_PHONE_STATE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startServer();
                updateUiWithCurrentSatelliteInfo(true);
            } else {
                Toast.makeText(this, "Permission denied. App cannot function.",
                        Toast.LENGTH_SHORT).show();
            }
        }
    }

    public int getResponseCode() {
        return sResponseCode;
    }

    public String getTS43ResponseForSatellite() {
        String t43Response =
                "{" + "  \"Vers\":{" + "    \"version\": \"1\"," + "    \"validity\": \"1728000\""
                        + "  }," + "  \"Token\":{"
                        + "    \"token\": \"kZYfCEpSsMr88KZVmab5UsZVzl+nWSsX\"" + "  },"
                        + "  \"ap2016\":{" + "    \"EntitlementStatus\" : \"" + mEntitlementStatus
                        + "\"" + getPLMNList() + "  },"
                        + "  \"eap-relay-packet\":\"EapAkaChallengeRequest\"" + "}";
        if (sResponseCode == HTTP_RESPONSE_CODE_OK) {
            Log.d(TAG, "-------------------------START-----------------------------");
            Log.d(TAG, t43Response);
            Log.d(TAG, "-------------------------END-----------------------------");
        }
        return t43Response;
    }

    public void updateClientRequestTextView(String status) {
        if (TextUtils.isEmpty(status)) {
            status = "Client Request: Sent " + ++mResponseCount + " responses to the clients";
        }
        String finalStatus = status;
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                mClientRequestTextView.setText(finalStatus);
            }
        });
    }

    public void updateServerStatusTextView(String status) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                mServerStatusTextView.setText(status);
            }
        });
    }

    /**
     * Triggered by HTTP POST /setup-prepurchase.
     * Sets entitlement to DISABLED and configures current PLMN to require purchase.
     * Updates state synchronously and posts UI updates to main thread.
     */
    public void handleSetupPrepurchase() {
        mEntitlementStatus = ENTITLEMENT_STATUS_DISABLED;

        String currentPlmn = mSatelliteInfoUiUpdater.getCurrentPlmn();
        if (!TextUtils.isEmpty(currentPlmn)) {
            AllowedPlmnState newState = createAllowedPlmnState(
                    currentPlmn,
                    true, // purchaseCapable
                    true, // hasDataPlanType
                    "metered",
                    true, // hasDataService
                    "unconstrained",
                    true, // hasVoiceService
                    "unconstrained"
            );
            addOrUpdateAllowedPlmn(newState);
        }

        mUiHandler.post(() -> {
            Spinner entitlementStatusSpinner = findViewById(R.id.entitlementStatusSpinner);
            if (entitlementStatusSpinner != null) {
                entitlementStatusSpinner.setSelection(1); // index 1 is DISABLED
            }
            syncStateToEditText();
            Toast.makeText(this, "Prepurchase setup processed!", Toast.LENGTH_SHORT).show();
            updateUiWithCurrentSatelliteInfo(false);
        });
    }

    /**
     * Triggered by HTTP POST /purchase-success from the standalone test app.
     * Transition overall Entitlement Status to ENABLED, and clear the PurchaseCapable
     * flag in-memory for all allowed PLMNs so they are instantly unlocked.
     * Updates state synchronously and posts UI updates to main thread.
     */
    public void handlePurchaseSuccess() {
        mEntitlementStatus = ENTITLEMENT_STATUS_ENABLED;
        String currentPlmn = mSatelliteInfoUiUpdater.getCurrentPlmn();
        if (!TextUtils.isEmpty(currentPlmn)) {
            AllowedPlmnState newState = createAllowedPlmnState(
                    currentPlmn,
                    false, // purchaseCapable
                    true, // hasDataPlanType
                    "metered",
                    true, // hasDataService
                    "unconstrained",
                    true, // hasVoiceService
                    "unconstrained"
            );
            addOrUpdateAllowedPlmn(newState);
        }
        synchronized (mLock) {
            for (AllowedPlmnState state : mAllowedPlmnsList) {
                state.purchaseCapable = false;
            }
        }

        mUiHandler.post(() -> {
            Spinner entitlementStatusSpinner = findViewById(R.id.entitlementStatusSpinner);
            if (entitlementStatusSpinner != null) {
                entitlementStatusSpinner.setSelection(0); // index 0 is ENABLED
            }
            syncStateToEditText();
            Toast.makeText(this, "Purchase success processed!", Toast.LENGTH_SHORT).show();
            updateUiWithCurrentSatelliteInfo(false);
        });
    }

    /**
     * Serializes the current server state (entitlement status, allowed/barred PLMNs)
     * into a JSON string to be returned in HTTP responses.
     */
    public String getCurrentStateResponseBody() {
        try {
            JSONObject root = new JSONObject();
            root.put("status", "success");
            root.put("entitlement_status",
                    mEntitlementStatus == ENTITLEMENT_STATUS_ENABLED ? "ENABLED" : "DISABLED");

            synchronized (mLock) {
                JSONArray allowedArray = new JSONArray();
                for (AllowedPlmnState state : mAllowedPlmnsList) {
                    allowedArray.put(state.toJsonObject());
                }
                root.put("PLMNAllowed", allowedArray);

                JSONArray barredArray = new JSONArray();
                for (String plmn : mBarredPlmnsList) {
                    JSONObject barredObj = new JSONObject();
                    barredObj.put("PLMN", plmn);
                    barredArray.put(barredObj);
                }
                root.put("PLMNBarred", barredArray);
            }

            return root.toString();
        } catch (JSONException e) {
            Log.e(TAG, "Failed to build response body", e);
            return "{\"status\":\"error\", \"message\":\"" + e.getMessage() + "\"}";
        }
    }

    private void startServer() {
        Utils.logd("StartServer method called");
        if (mTestHttpServer == null) {
            mTestHttpServer = new SimpleAndroidHttpServer(this);
        }
        if (!mTestHttpServer.isServerRunning()) {
            try {
                mTestHttpServer.start(); // Start daemon thread
                String serverStatus = "Server Started Successfully";
                mServerStatusTextView.setText(serverStatus);
                mServerButton.setText(R.string.stop_server);
            } catch (IOException e) {
                Utils.logd("Failed to start the server  Exp = " + e.getMessage());
            }
        } else {
            Utils.logd("Server already running.");
        }
    }

    private void stopServer() {
        Utils.logd("stopServer method called");
        if (mTestHttpServer != null) {
            mTestHttpServer.stop();
            mTestHttpServer = null;
            mResponseCount = 0;
            Utils.logd("Server stopped.");
        }
        mServerStatusTextView.setText(R.string.server_down);
        mServerButton.setText(R.string.start_server);
    }

    private String getPLMNList() {
        return mEntitlementStatus == ENTITLEMENT_STATUS_ENABLED ? "," + getUserInputPlmnList() : "";
    }

    private String getUserInputPlmnList() {
        synchronized (mLock) {
            return mUserInputPlmnList ? mSerializedPlmnPayload : DEFAULT_PLMN_LIST;
        }
    }

    private void updateSatelliteEntitlementStatus(String status) {
        int resId = R.string.entitlement_status_disable;
        switch (status) {
            case "DISABLED":
                mEntitlementStatus = ENTITLEMENT_STATUS_DISABLED;
                break;
            case "ENABLED":
                mEntitlementStatus = ENTITLEMENT_STATUS_ENABLED;
                resId = R.string.entitlement_status_enable;
                break;
            case "INCOMPATIBLE":
                mEntitlementStatus = ENTITLEMENT_STATUS_INCOMPATIBLE;
                resId = R.string.entitlement_status_incompatible;
                break;
            case "PROVISIONING":
                mEntitlementStatus = ENTITLEMENT_STATUS_PROVISIONING;
                resId = R.string.entitlement_status_provisioning;
                break;
        }
        mClientRequestTextView.setText(resId);
    }

    private void updateResponseCode(String response) {
        int resId = R.string.response_200;
        switch (response) {
            case "200":
                sResponseCode = HTTP_RESPONSE_CODE_OK;
                break;
            case "NO":
                sResponseCode = HTTP_RESPONSE_CODE_DEFAULT;
                resId = R.string.response_no;
                break;
            case "500":
                sResponseCode = HTTP_RESPONSE_CODE_INTERNAL_SERVER_ERROR;
                resId = R.string.response_500;
                break;
            case "503_NO_RETRY_AFTER":
                sResponseCode = RESPONSE_CODE_503_NO_RETRY_AFTER;
                resId = R.string.response_503_no_retry_after;
                break;
            case "503":
                sResponseCode = HTTP_RESPONSE_CODE_SERVICE_UNAVAILABLE;
                resId = R.string.response_503;
                break;
        }
        mServerResponseTextView.setText(resId);
    }

    /**
     * FORWARD SYNC: Serializes the in-memory lists mAllowedPlmnsList and mBarredPlmnsList
     * into a standard TS.43 compliant JSON format, strips outer curly braces, and
     * writes the clean payload to mPlmnChangeEditText.
     */
    private void syncStateToEditText() {
        try {
            JSONObject root = new JSONObject();

            String newText;
            synchronized (mLock) {
                // 1. Serialize Allowed PLMN array
                JSONArray allowedArray = new JSONArray();
                for (AllowedPlmnState state : mAllowedPlmnsList) {
                    allowedArray.put(state.toJsonObject());
                }
                root.put("PLMNAllowed", allowedArray);

                // 2. Serialize Barred PLMN array
                JSONArray barredArray = new JSONArray();
                for (String plmn : mBarredPlmnsList) {
                    JSONObject barredObj = new JSONObject();
                    barredObj.put("PLMN", plmn);
                    barredArray.put(barredObj);
                }
                root.put("PLMNBarred", barredArray);

                newText = root.toString();
                if (newText.startsWith("{") && newText.endsWith("}")) {
                    newText = newText.substring(1, newText.length() - 1);
                }
                mSerializedPlmnPayload = newText;
            }

            // 3. Write to edit text box, stripping the outer curly braces
            mPlmnChangeEditText.setText(newText);
            mUserInputPlmnList = true;
        } catch (JSONException e) {
            Log.e(TAG, "syncStateToEditText failed due to JSONException", e);
        }
    }

    /**
     * REVERSE SYNC: Reads the raw text inside mPlmnChangeEditText, wraps it in braces,
     * and parses the allowed and barred PLMN structures. If successfully parsed,
     * it clears and rebuilds the in-memory collections mAllowedPlmnsList and mBarredPlmnsList.
     *
     * @return true if parsed and applied successfully, false if the JSON structure was malformed.
     */
    private boolean syncEditTextToState() {
        String currentText = mPlmnChangeEditText.getText().toString().trim();
        if (TextUtils.isEmpty(currentText)) {
            currentText = "{}";
        }
        String wrappedJson = "{" + currentText + "}";

        try {
            JSONObject root = new JSONObject(wrappedJson);

            // Temporary buffers to prevent wiping out memory states on parse failures
            List<AllowedPlmnState> tempAllowed = new ArrayList<>();
            List<String> tempBarred = new ArrayList<>();

            // 1. Parse Allowed PLMNs list
            if (root.has("PLMNAllowed")) {
                JSONArray allowedArray = root.getJSONArray("PLMNAllowed");
                for (int i = 0; i < allowedArray.length(); i++) {
                    JSONObject plmnObj = allowedArray.getJSONObject(i);
                    String plmn = plmnObj.getString("PLMN");
                    boolean purchaseCapable = plmnObj.optBoolean("PurchaseCapable", false);

                    boolean hasDataPlanType = plmnObj.has("DataPlanType");
                    String dataPlanType = plmnObj.optString("DataPlanType", null);

                    boolean hasAllowedServicesInfo = plmnObj.has("AllowedServicesInfo");
                    Map<String, String> allowedServicesInfo = new HashMap<>();
                    if (hasAllowedServicesInfo) {
                        JSONArray servicesArray = plmnObj.getJSONArray("AllowedServicesInfo");
                        for (int j = 0; j < servicesArray.length(); j++) {
                            JSONObject svcObj = servicesArray.getJSONObject(j);
                            if (svcObj.has("AllowedServices")) {
                                JSONObject policyObj = svcObj.getJSONObject("AllowedServices");
                                String type = policyObj.optString("ServiceType", "");
                                String policy = policyObj.optString("ServicePolicy", "");
                                if (!TextUtils.isEmpty(type)) {
                                    allowedServicesInfo.put(type, policy);
                                }
                            }
                        }
                    }

                    tempAllowed.add(new AllowedPlmnState(
                            plmn, purchaseCapable, hasDataPlanType, dataPlanType,
                            hasAllowedServicesInfo, allowedServicesInfo));
                }
            }

            // 2. Parse Barred PLMNs list
            if (root.has("PLMNBarred")) {
                JSONArray barredArray = root.getJSONArray("PLMNBarred");
                for (int i = 0; i < barredArray.length(); i++) {
                    JSONObject barredObj = barredArray.getJSONObject(i);
                    String plmn = barredObj.getString("PLMN");
                    if (!TextUtils.isEmpty(plmn)) {
                        tempBarred.add(plmn);
                    }
                }
            }

            // 3. Atomically commit temporary buffers to active state
            synchronized (mLock) {
                mAllowedPlmnsList.clear();
                mAllowedPlmnsList.addAll(tempAllowed);
                mBarredPlmnsList.clear();
                mBarredPlmnsList.addAll(tempBarred);
            }
            return true;
        } catch (JSONException e) {
            Log.e(TAG, "syncEditTextToState failed: Invalid JSON structure", e);
            return false;
        }
    }

    private AllowedPlmnState createAllowedPlmnState(String plmn, boolean purchaseCapable,
            boolean hasDataPlanType, String dataPlanType,
            boolean hasDataService, String dataServicePolicy,
            boolean hasVoiceService, String voiceServicePolicy) {
        Map<String, String> services = new HashMap<>();
        if (hasDataService && dataServicePolicy != null) {
            services.put("data", dataServicePolicy);
        }
        if (hasVoiceService && voiceServicePolicy != null) {
            services.put("voice", voiceServicePolicy);
        }
        return new AllowedPlmnState(
                plmn,
                purchaseCapable,
                hasDataPlanType,
                hasDataPlanType ? dataPlanType : null,
                hasDataService || hasVoiceService,
                services
        );
    }

    private void addOrUpdateAllowedPlmn(AllowedPlmnState newState) {
        synchronized (mLock) {
            boolean isUpdated = false;
            for (int i = 0; i < mAllowedPlmnsList.size(); i++) {
                if (mAllowedPlmnsList.get(i).plmn.equals(newState.plmn)) {
                    mAllowedPlmnsList.set(i, newState); // Overwrite in-place
                    isUpdated = true;
                    break;
                }
            }
            if (!isUpdated) {
                mAllowedPlmnsList.add(newState);
            }
        }
    }

    /**
     * In-memory structured model class representing an Allowed PLMN's state configuration.
     * Encapsulates plan types and allowed voice/data services, and cleanly renders
     * itself into a structured JSONObject.
     */
    private static class AllowedPlmnState {
        public final String plmn;
        public boolean purchaseCapable;

        public final boolean hasDataPlanType;
        public final String dataPlanType;

        public final boolean hasAllowedServicesInfo;
        public final Map<String, String> allowedServicesInfo;

        AllowedPlmnState(String plmn, boolean purchaseCapable,
                boolean hasDataPlanType, String dataPlanType,
                boolean hasAllowedServicesInfo, Map<String, String> allowedServicesInfo) {
            this.plmn = plmn;
            this.purchaseCapable = purchaseCapable;
            this.hasDataPlanType = hasDataPlanType;
            this.dataPlanType = dataPlanType;
            this.hasAllowedServicesInfo = hasAllowedServicesInfo;
            this.allowedServicesInfo = allowedServicesInfo;
        }

        /**
         * Serializes the in-memory object model into a structured JSONObject.
         * Emits only checked/configured optional properties, preventing null value leakages.
         */
        public JSONObject toJsonObject() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("PLMN", plmn);
            obj.put("PurchaseCapable", purchaseCapable);

            // Serialize optional Data Plan Type only if checked
            if (hasDataPlanType) {
                obj.put("DataPlanType", dataPlanType != null ? dataPlanType : JSONObject.NULL);
            }

            // Serialize optional Allowed Services list only if checked
            if (hasAllowedServicesInfo) {
                if (allowedServicesInfo != null && !allowedServicesInfo.isEmpty()) {
                    JSONArray servicesArray = new JSONArray();
                    for (Map.Entry<String, String> entry : allowedServicesInfo.entrySet()) {
                        JSONObject policy = new JSONObject();
                        policy.put("ServiceType", entry.getKey());
                        policy.put("ServicePolicy", entry.getValue());

                        JSONObject svc = new JSONObject();
                        svc.put("AllowedServices", policy);
                        servicesArray.put(svc);
                    }
                    obj.put("AllowedServicesInfo", servicesArray);
                } else {
                    obj.put("AllowedServicesInfo", JSONObject.NULL);
                }
            }
            return obj;
        }
    }
}
