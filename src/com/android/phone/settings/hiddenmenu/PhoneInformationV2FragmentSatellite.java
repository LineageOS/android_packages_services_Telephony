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
package com.android.phone.settings.hiddenmenu;

import static android.telephony.CarrierConfigManager.KEY_CARRIER_ROAMING_SATELLITE_DEFAULT_SERVICES_INT_ARRAY;
import static android.telephony.CarrierConfigManager.KEY_CARRIER_SUPPORTED_SATELLITE_SERVICES_PER_PROVIDER_BUNDLE;
import static android.telephony.CarrierConfigManager.KEY_SATELLITE_ATTACH_SUPPORTED_BOOL;
import static android.telephony.CarrierConfigManager.KEY_SATELLITE_DATA_SUPPORT_MODE_INT;
import static android.telephony.CarrierConfigManager.KEY_SATELLITE_ENTITLEMENT_SUPPORTED_BOOL;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.PersistableBundle;
import android.os.UserHandle;
import android.telephony.AccessNetworkConstants;
import android.telephony.CarrierConfigManager;
import android.telephony.RadioAccessFamily;
import android.telephony.RadioAccessSpecifier;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.text.TextUtils;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CompoundButton.OnCheckedChangeListener;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.telephony.Phone;
import com.android.internal.telephony.PhoneFactory;
import com.android.internal.telephony.RILConstants;
import com.android.internal.telephony.satellite.SatelliteController;
import com.android.phone.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class PhoneInformationV2FragmentSatellite extends Fragment {
    private static final String TAG = "PhoneInformationV2 Satellite";
    private PhoneInfoSharedViewModel mViewModel;
    private PhoneInformationV2PhoneId mListener;
    private Switch mEnforceSatelliteChannel;
    private RadioGroup mForceCampSatelliteSelectionRadioGroup;
    private Spinner mManualOverrideBand;
    private EditText mSatelliteChannels;
    private Button mForceCampSatelliteButton;
    private Switch mMockSatellite;
    private final List<ContentValues> mOriginalApnSettings = new ArrayList<>();
    private Switch mMockSatelliteDataSwitch;
    private RadioGroup mMockSatelliteData;
    private Button mEsosButton;
    @VisibleForTesting Button mSatelliteEnableNonEmergencyModeButton;
    private Button mEsosDemoButton;
    private Button mNbIotConfigViewerButton;
    private LinearLayout mPhoneButton0, mPhoneButton1;
    private TextView mPhoneTitle0;
    private TextView mPhoneTitle1;
    private String mActionEsos;
    private String mActionEsosDemo;
    @VisibleForTesting int mSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
    private int mPhoneId = SubscriptionManager.INVALID_PHONE_INDEX;
    private final PersistableBundle[] mCarrierSatelliteOriginalBundle = new PersistableBundle[2];
    private final PersistableBundle[] mSatelliteDataOriginalBundle = new PersistableBundle[2];
    private Phone mPhone = null;
    private boolean mSystemUser = true;
    private TelephonyManager mTelephonyManager;
    private CarrierConfigManager mCarrierConfigManager;
    private static String[] sPhoneIndexLabels = new String[0];
    @VisibleForTesting Context mContext;

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        // Ensure the host activity implements the callback interface
        if (context instanceof PhoneInformationV2PhoneId) {
            mListener = (PhoneInformationV2PhoneId) context;
        } else {
            throw new RuntimeException(context.toString() + " must implement SharedValueListener");
        }
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mViewModel = new ViewModelProvider(requireActivity()).get(PhoneInfoSharedViewModel.class);
        log("onCreate");
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        log("onCreateView");
        View view = inflater.inflate(R.layout.phone_information_v2_tab_satellite, container, false);
        return view;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        log("onViewCreated");

        mContext = requireContext();
        mSubId = SubscriptionManager.getDefaultSubscriptionId();
        if (mSystemUser) {
            mPhone = PhoneInformationUtil.getPhone(SubscriptionManager.getDefaultSubscriptionId());
        }
        if (mPhone != null) {
            mPhoneId = mPhone.getPhoneId();
        } else {
            mPhoneId = SubscriptionManager.getPhoneId(mSubId);
        }
        if (mListener != null) {
            mPhoneId = mListener.getPhoneId();
            mSubId = SubscriptionManager.getSubscriptionId(mPhoneId);
        }
        mTelephonyManager =
                mContext.getSystemService(TelephonyManager.class).createForSubscriptionId(mSubId);

        Resources r = getResources();

        sPhoneIndexLabels = PhoneInformationUtil.getPhoneIndexLabels(mTelephonyManager);
        mActionEsos =
                r.getString(
                        com.android.internal.R.string
                                .config_satellite_test_with_esp_replies_intent_action);

        mActionEsosDemo =
                r.getString(
                        com.android.internal.R.string.config_satellite_demo_mode_sos_intent_action);

        mPhoneButton0 = view.findViewById(R.id.phone_button_0);
        mPhoneTitle0 = view.findViewById(R.id.phone_button_0_title);

        mPhoneButton1 = view.findViewById(R.id.phone_button_1);
        mPhoneTitle1 = view.findViewById(R.id.phone_button_1_title);

        PhoneInformationUtil.configurePhoneSelectionUi(mPhoneButton0, mPhoneButton1, mPhoneTitle0,
                mPhoneTitle1, sPhoneIndexLabels);

        mMockSatellite = (Switch) view.findViewById(R.id.mock_carrier_roaming_satellite);
        mMockSatelliteDataSwitch =
                (Switch) view.findViewById(R.id.satellite_data_controller_switch);
        mMockSatelliteData = view.findViewById(R.id.satellite_data_controller);
        mEnforceSatelliteChannel = (Switch) view.findViewById(R.id.enforce_satellite_channel);
        mForceCampSatelliteSelectionRadioGroup =
                view.findViewById(R.id.force_camp_satellite_selection_radio_group);
        mManualOverrideBand = (Spinner) view.findViewById(R.id.manual_band_selector);
        mSatelliteChannels = (EditText) view.findViewById(R.id.satellite_channel_number);
        mForceCampSatelliteButton = (Button) view.findViewById(R.id.force_camp_satellite_button);

        if (!Build.isDebuggable()) {
            mMockSatellite.setVisibility(View.GONE);
            mMockSatelliteDataSwitch.setVisibility(View.GONE);
            mMockSatelliteData.setVisibility(View.GONE);
            mEnforceSatelliteChannel.setVisibility(View.GONE);
            mForceCampSatelliteSelectionRadioGroup.setVisibility(View.GONE);
            mManualOverrideBand.setVisibility(View.GONE);
            mSatelliteChannels.setVisibility(View.GONE);
            view.findViewById(R.id.manual_override_fields).setVisibility(View.GONE);
            mForceCampSatelliteButton.setVisibility(View.GONE);
        } else {
            ArrayAdapter<String> mManualOverrideBandAdapter = new ArrayAdapter<>(mContext,
                    android.R.layout.simple_spinner_item, PhoneInformationUtil.BAND_LABELS);
            mManualOverrideBandAdapter
                    .setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            mManualOverrideBand.setAdapter(mManualOverrideBandAdapter);
        }

        mForceCampSatelliteSelectionRadioGroup.setVisibility(View.GONE);
        view.findViewById(R.id.manual_override_fields).setVisibility(View.GONE);
        mForceCampSatelliteButton.setVisibility(View.GONE);
        mSatelliteEnableNonEmergencyModeButton =
                (Button) view.findViewById(R.id.satellite_enable_non_emergency_mode);
        mNbIotConfigViewerButton = (Button) view.findViewById(R.id.nb_iot_config_viewer);

        mEsosButton = (Button) view.findViewById(R.id.esos_questionnaire);
        mEsosDemoButton = (Button) view.findViewById(R.id.demo_esos_questionnaire);

        if (shouldHideButton(mActionEsos)) {
            mEsosButton.setVisibility(View.GONE);
            log("mActionEsos is not visible");
        } else {
            mEsosButton.setOnClickListener(v -> mContext.startActivityAsUser(
                    new Intent(mActionEsos).addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK),
                    UserHandle.CURRENT));
            log("mActionEsos is visible");
        }
        if (shouldHideButton(mActionEsosDemo)) {
            mEsosDemoButton.setVisibility(View.GONE);
            log("mActionEsosDemo is gone");
        } else {
            mEsosDemoButton.setOnClickListener(v -> mContext.startActivityAsUser(
                    new Intent(mActionEsosDemo).addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK),
                    UserHandle.CURRENT));
            log("mActionEsosDemo is visible");
        }

        updateNonEmergencyModeButtonVisibility();

        mNbIotConfigViewerButton.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.putExtra("mSubId", mSubId);
            intent.setClassName("com.android.phone",
                    "com.android.phone.settings.SatelliteConfigViewer");
            mContext.startActivityAsUser(intent, UserHandle.CURRENT);
        });

        View.OnClickListener selectionListener =
                clickedView -> {
                    int targetPhoneId = -1;
                    if (clickedView.getId() == R.id.phone_button_0) {
                        targetPhoneId = 0;
                    } else if (clickedView.getId() == R.id.phone_button_1) {
                        targetPhoneId = 1;
                    }

                    if (targetPhoneId != -1) {
                        // Validation
                        if (mTelephonyManager.getActiveModemCount() > targetPhoneId) {
                            // Check if selection actually changed to avoid redundant work
                            if (mPhoneId != targetPhoneId) {
                                mPhoneId = targetPhoneId;
                                mListener.setPhoneId(mPhoneId);
                                try {
                                    mSubId = SubscriptionManager.getSubscriptionId(mPhoneId);
                                    log("Updated phone id to " + mPhoneId + ", sub id to "
                                            + mSubId);
                                    updatePhoneIndex(); // Update based on new selection
                                } catch (SecurityException e) {
                                    log("Permission error getting subId for phoneId " + mPhoneId);
                                }
                            }
                        } else {
                            log("Selected phone index " + targetPhoneId
                                    + " is not active/available.");
                        }
                    }
                };
        mPhoneButton0.setOnClickListener(selectionListener);
        mPhoneButton1.setOnClickListener(selectionListener);
        updateUI();
    }

    private void updateUI() {
        mCarrierSatelliteOriginalBundle[0] = mViewModel.getSatelliteEnabledBundle(0);
        mCarrierSatelliteOriginalBundle[1] = mViewModel.getSatelliteEnabledBundle(1);
        mSatelliteDataOriginalBundle[0] = mViewModel.getSatelliteDataModeBundle(0);
        mSatelliteDataOriginalBundle[1] = mViewModel.getSatelliteDataModeBundle(1);
        mMockSatellite.setChecked(
                Boolean.TRUE.equals(mViewModel.getSatelliteEnabled(mPhoneId).getValue()));
        boolean isSatelliteDataEnabled =
                Boolean.TRUE.equals(mViewModel.getSatelliteDataEnabled(mPhoneId).getValue());
        mMockSatelliteDataSwitch.setChecked(isSatelliteDataEnabled);
        mMockSatelliteData.setEnabled(isSatelliteDataEnabled);
        setDataModeChangeVisibility(isSatelliteDataEnabled);

        if (isSatelliteDataEnabled) {
            Integer dataMode = mViewModel.getSatelliteDataMode(mPhoneId).getValue();
            if (dataMode != null && dataMode != 0) {
                mMockSatelliteData.check(dataMode);
            }
        }
        boolean isSatelliteForceCamped =
                Boolean.TRUE.equals(mViewModel.getSatelliteForceCamped(mPhoneId).getValue());
        mEnforceSatelliteChannel.setChecked(isSatelliteForceCamped);
        updateForceCampUI(isSatelliteForceCamped);
    }

    private void updateSelectionVisuals() {
        LinearLayout selectedButton, unSelectedButton;
        if (mPhoneId == 0) {
            selectedButton = mPhoneButton0;
            unSelectedButton = mPhoneButton1;
        } else {
            selectedButton = mPhoneButton1;
            unSelectedButton = mPhoneButton0;
        }
        selectedButton.setBackgroundColor(
                ContextCompat.getColor(mContext, android.R.color.holo_green_dark));
        unSelectedButton.setBackgroundColor(
                ContextCompat.getColor(mContext, android.R.color.darker_gray));
    }

    boolean shouldHideButton(String action) {
        if (!Build.isDebuggable()) {
            return true;
        }
        if (TextUtils.isEmpty(action)) {
            return true;
        }
        PackageManager pm = mContext.getPackageManager();
        Intent intent = new Intent(action);
        if (pm.resolveActivity(intent, 0) == null) {
            return true;
        }
        return false;
    }

    @Override
    public void onResume() {
        super.onResume();
        updateAllFields();
        log("Started onResume");
    }

    @Override
    public void onDetach() {
        super.onDetach();
        mListener = null; // Clean up mListener
    }

    @Override
    public void onDestroy() {
        log("onDestroy");
        super.onDestroy();
    }

    @VisibleForTesting
    public void setNonEmergencyModeButtonDependenciesForTesting(
            Button button, Context context, int subId) {
        mSatelliteEnableNonEmergencyModeButton = button;
        mContext = context;
        mSubId = subId;
    }

    @VisibleForTesting
    public void updateNonEmergencyModeButtonVisibility() {
        if (PhoneInformationUtil.shouldHideNonEmergencyMode(mContext, mSubId)) {
            mSatelliteEnableNonEmergencyModeButton.setVisibility(View.GONE);
        } else {
            mSatelliteEnableNonEmergencyModeButton.setVisibility(View.VISIBLE);
            mSatelliteEnableNonEmergencyModeButton.setOnClickListener(v -> {
                if (PhoneInformationUtil.mNonEsosIntent != null) {
                    mContext.sendBroadcast(PhoneInformationUtil.mNonEsosIntent);
                }
            });
        }
    }

    private void updateAllFields() {
        // set phone index
        if (mPhoneId == -1) mPhoneId = 0;
        mSubId = SubscriptionManager.getSubscriptionId(mPhoneId);

        mMockSatellite.setChecked(mCarrierSatelliteOriginalBundle[mPhoneId] != null);
        mMockSatellite.setOnCheckedChangeListener(mMockSatelliteListener);
        mMockSatelliteDataSwitch.setChecked(mSatelliteDataOriginalBundle[mPhoneId] != null);
        mMockSatelliteDataSwitch.setOnCheckedChangeListener(mMockSatelliteDataSwitchListener);
        mMockSatelliteData.setOnCheckedChangeListener(mMockSatelliteDataListener);

        updateSatelliteChannelDisplay(mPhoneId);
        updateSelectionVisuals();

        mEnforceSatelliteChannel.setChecked(mViewModel.getOriginalSystemChannels(mPhoneId) != null);
        mEnforceSatelliteChannel.setOnCheckedChangeListener(mForceSatelliteChannelOnChangeListener);
        mForceCampSatelliteSelectionRadioGroup.setOnCheckedChangeListener(
                mForceCampSatelliteSelectionRadioGroupListener);
        updateForceCampUI(mViewModel.getOriginalSystemChannels(mPhoneId) != null);
        enableSatelliteBandControls(mViewModel.getOriginalSystemChannels(mPhoneId) == null);
        mManualOverrideBand.setOnItemSelectedListener(mManualOverrideBandSelectedListener);
        mForceCampSatelliteButton.setOnClickListener(mForceCampSatelliteConnectHandler);
        updateNonEmergencyModeButtonVisibility();
    }

    @Override
    public void onPause() {
        super.onPause();
        log("onPause: unregister phone & data intents");
    }

    private final OnCheckedChangeListener mForceSatelliteChannelOnChangeListener =
            (buttonView, isChecked) -> {
                if (!isValidSubscription(mSubId)) {
                    loge("Force satellite channel invalid subId " + mSubId);
                    return;
                }
                if (PhoneInformationUtil.getCarrierConfig(mContext) == null) {
                    loge("Force satellite channel cm == null");
                    return;
                }
                if (isChecked) {
                    log("Satellite Force Camp Switch: enabled for phoneId " + mPhoneId);
                    mForceCampSatelliteSelectionRadioGroup.clearCheck();
                } else {
                    log("Satellite Force Camp Switch: disabled for phoneId " + mPhoneId);
                    clearForcedSatelliteChannel();
                }
                updateForceCampUI(isChecked);
            };

    private final RadioGroup.OnCheckedChangeListener
            mForceCampSatelliteSelectionRadioGroupListener = (group, checkedId) -> {
                switch (checkedId) {
                    case (R.id.starlink_band) -> {
                        log("Force satellite channel set to STARLINK_BAND");
                        setManualOverrideBandVisibility(false);
                    }
                    case (R.id.ast_band) -> {
                        log("Force satellite channel set to AST_BAND");
                        setManualOverrideBandVisibility(false);
                    }
                    case (R.id.manual_override_band) -> {
                        setManualOverrideBandVisibility(true);
                        mManualOverrideBand.setSelection(
                                mViewModel.getSelectedManualOverrideBandIndex(mPhoneId));
                    }
                }
            };

    private final AdapterView.OnItemSelectedListener mManualOverrideBandSelectedListener =
            new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                    log("mManualOverrideBandSelectedListener: " + pos);
                    mViewModel.setSelectedManualOverrideBandIndex(pos, mPhoneId);
                    if (pos == 0) {
                        log("mManualOverrideBandSelectedListener: No band selected");
                    }
                }

                @Override
                public void onNothingSelected(AdapterView<?> parent) {}
            };

    private final View.OnClickListener mForceCampSatelliteConnectHandler =
            v -> {
                int[] satelliteBands = PhoneInformationUtil.STARLINK_BAND;
                int[] satelliteChannels = PhoneInformationUtil.STARLINK_CHANNELS;
                int selectedId = mForceCampSatelliteSelectionRadioGroup.getCheckedRadioButtonId();

                switch (selectedId) {
                    case (R.id.starlink_band) -> {
                        satelliteBands = PhoneInformationUtil.STARLINK_BAND;
                        satelliteChannels = PhoneInformationUtil.STARLINK_CHANNELS;
                        log("Connect start with starlink");
                    }
                    case (R.id.ast_band) -> {
                        satelliteBands = PhoneInformationUtil.AST_BAND;
                        satelliteChannels = PhoneInformationUtil.AST_CHANNELS;
                        log("Connect start with ast");
                    }
                    case (R.id.manual_override_band) -> {
                        int band = PhoneInformationUtil.BAND_VALUES[
                                mViewModel.getSelectedManualOverrideBandIndex(mPhoneId)];
                        if (band == -1) {
                            loge("Manual override band not selected");
                            return;
                        }
                        satelliteBands = new int[]{band};
                        String channelText = mSatelliteChannels.getText().toString();
                        try {
                            int channel = Integer.parseInt(channelText);
                            satelliteChannels = new int[]{channel};
                        } catch (NumberFormatException e) {
                            log(
                                    "Could not convert to satellite channel, connecting without"
                                            + " channel.");
                            satelliteChannels = new int[0];
                        }
                        log(
                                "Connect start with manual override band"
                                        + Arrays.toString(satelliteBands)
                                        + "and channel "
                                        + Arrays.toString(satelliteChannels));
                    }
                }
                forceSatelliteChannel(satelliteBands, selectedId, satelliteChannels);
            };

    private void forceSatelliteChannel(
            int[] satelliteBands, int satelliteBandRadioButton, int[] satelliteChannels) {

        int subId = mSubId;
        int phoneId = mPhoneId;
        TelephonyManager tm = mTelephonyManager.createForSubscriptionId(mSubId);

        (new Thread(() -> {
            // Do not store current plmn as satellite plmn in allPlmnList during testing
            SatelliteController.getInstance().setSatelliteIgnorePlmnListFromStorage(true);
            PersistableBundle originalBundle = PhoneInformationUtil.getCarrierConfig(mContext)
                    .getConfigForSubId(subId, KEY_SATELLITE_ATTACH_SUPPORTED_BOOL,
                            KEY_SATELLITE_ENTITLEMENT_SUPPORTED_BOOL,
                            CarrierConfigManager.KEY_EMERGENCY_MESSAGING_SUPPORTED_BOOL);
            mViewModel.setOriginalSystemChannels(originalBundle, phoneId);

            PersistableBundle overrideBundle = new PersistableBundle();
            overrideBundle.putBoolean(KEY_SATELLITE_ATTACH_SUPPORTED_BOOL, true);
            overrideBundle.putBoolean(
                    CarrierConfigManager.KEY_EMERGENCY_MESSAGING_SUPPORTED_BOOL, true);
            PhoneInformationUtil.getCarrierConfig(mContext)
                    .overrideConfig(subId, overrideBundle, false);

            try {
                tm.setAllowedNetworkTypesForReason(
                        TelephonyManager.ALLOWED_NETWORK_TYPES_REASON_TEST,
                        RadioAccessFamily.getRafFromNetworkType(
                                RILConstants.NETWORK_MODE_LTE_ONLY));
                log("Force satellite channel set to LTE only");
            } catch (Exception e) {
                loge("Force satellite channel failed to set network type to LTE " + e);
                return;
            }

            List<RadioAccessSpecifier> mock = List.of(new RadioAccessSpecifier(
                    AccessNetworkConstants.AccessNetworkType.EUTRAN,
                    satelliteBands,
                    satelliteChannels));
            try {
                log("Force satellite channel new channels " + mock);
                tm.setSystemSelectionChannels(mock);
            } catch (Exception e) {
                loge("Force satellite channel failed to set channels " + e);
                return;
            }

            PersistableBundle b = new PersistableBundle();
            b.putIntArray(PhoneInformationUtil.KEY_SATELLITE_BANDS, satelliteBands);
            b.putInt(PhoneInformationUtil.KEY_FORCE_CAMP_SATELLITE_BAND_SELECTED,
                    satelliteBandRadioButton);
            b.putIntArray(PhoneInformationUtil.KEY_SATELLITE_CHANNELS, satelliteChannels);
            mViewModel.setPreviousSatelliteBand(b, phoneId);

            mHandler.post(() -> {
                if (!isAdded()) {
                    return;
                }
                if (phoneId != mPhoneId) return;
                enableSatelliteBandControls(false);
                mViewModel.setSatelliteForceCamped(true, mPhoneId);
            });
        })).start();
    }

    private void clearForcedSatelliteChannel() {
        log("clearForcedSatelliteChannel: phone " + mPhoneId);
        TelephonyManager tm = mTelephonyManager.createForSubscriptionId(mSubId);
        int subId = mSubId;
        int phoneId = mPhoneId;

        (new Thread(() -> {
            try {
                // Reset to original configuration
                PhoneInformationUtil
                        .clearIgnorePlmnsOnConfigChange(mContext, subId);
                tm.setSystemSelectionChannels(Collections.emptyList());
                log("Force satellite channel successfully cleared channels");
                tm.setAllowedNetworkTypesForReason(
                        TelephonyManager.ALLOWED_NETWORK_TYPES_REASON_TEST,
                        TelephonyManager.getAllNetworkTypesBitmask());
                log("Force satellite channel successfully reset network type to "
                        + TelephonyManager.getAllNetworkTypesBitmask());
                PersistableBundle original = mViewModel.getOriginalSystemChannels(phoneId);
                if (original != null) {
                    PhoneInformationUtil.getCarrierConfig(mContext)
                            .overrideConfig(subId, original, false);
                    log("Force satellite channel successfully restored config to " + original);
                    mViewModel.setOriginalSystemChannels(null, phoneId);
                }
                mViewModel.setPreviousSatelliteBand(null, phoneId);
            } catch (Exception e) {
                loge("Force satellite channel: Can't clear mock " + e);
            }

            mHandler.post(() -> {
                if (phoneId != mPhoneId) return;
                if (!isAdded()) {
                    return;
                }
                mViewModel.setSelectedManualOverrideBandIndex(0, mPhoneId);
                mViewModel.setPreviousSatelliteBand(null, phoneId);
                mViewModel.setSatelliteForceCamped(false, mPhoneId);

                enableSatelliteBandControls(true);
                mSatelliteChannels.setText("");
            });
        })).start();
    }

    private void updateForceCampUI(boolean showSatelliteBandOptions) {
        log("updateForceCampUI: showSatelliteBandOptions " + showSatelliteBandOptions);
        int checkId = R.id.starlink_band;
        PersistableBundle previousSatelliteBand = mViewModel.getPreviousSatelliteBand(mPhoneId);
        if (previousSatelliteBand != null) {
            checkId = previousSatelliteBand.getInt(
                    PhoneInformationUtil.KEY_FORCE_CAMP_SATELLITE_BAND_SELECTED);
            int[] satelliteChannels = previousSatelliteBand.getIntArray(
                    PhoneInformationUtil.KEY_SATELLITE_CHANNELS);
            if (checkId == R.id.manual_override_band) {
                setManualOverrideBandVisibility(true);
                int mSelectedManualOverrideBandIndex =
                        mViewModel.getSelectedManualOverrideBandIndex(mPhoneId);
                mManualOverrideBand.setSelection(mSelectedManualOverrideBandIndex);
                if (satelliteChannels != null && satelliteChannels.length > 0
                        && satelliteChannels[0] != -1) {
                    mSatelliteChannels.setText(String.valueOf(satelliteChannels[0]));
                }
            }
        }
        setForceCampSatelliteSelectionRadioGroupVisibility(showSatelliteBandOptions);
        mForceCampSatelliteSelectionRadioGroup.check(checkId);
    }

    private void setForceCampSatelliteSelectionRadioGroupVisibility(boolean isChecked) {
        log("setForceCampSatelliteSelectionRadioGroupVisibility: isChecked " + isChecked);
        if (isChecked) {
            mForceCampSatelliteSelectionRadioGroup.setVisibility(View.VISIBLE);
            mForceCampSatelliteButton.setVisibility(View.VISIBLE);
        } else {
            mForceCampSatelliteSelectionRadioGroup.setVisibility(View.GONE);
            mForceCampSatelliteButton.setVisibility(View.GONE);
            setManualOverrideBandVisibility(false);
        }
    }

    private void setManualOverrideBandVisibility(boolean visible) {
        log("setManualOverrideBandVisibility: visible " + visible);
        View view = getView();
        if (view != null) {
            view.findViewById(R.id.manual_override_fields).setVisibility(
                    visible ? View.VISIBLE : View.GONE);
        }
    }

    private void enableSatelliteBandControls(boolean enable) {
        log("enableSatelliteBandControls: enable " + enable);
        mForceCampSatelliteButton.setEnabled(enable);
        mSatelliteChannels.setEnabled(enable);
        mManualOverrideBand.setEnabled(enable);
        mForceCampSatelliteSelectionRadioGroup.setEnabled(enable);
        for (int i = 0; i < mForceCampSatelliteSelectionRadioGroup.getChildCount(); i++) {
            mForceCampSatelliteSelectionRadioGroup.getChildAt(i).setEnabled(enable);
        }
        if (!enable) {
            mForceCampSatelliteButton.setText(
                    R.string.force_camp_satellite_button_connected_string);
        } else {
            mForceCampSatelliteButton.setText(
                    R.string.force_camp_satellite_button_string);
        }
    }

    /**
     * This method will do extra check to validate the subId.
     *
     * <p>In case user opens the radioInfo when sim is active and enable some checks and go to the
     * SIM settings screen and disabled the screen. Upon return to radioInfo screen subId is still
     * valid but not in active state any more.
     */
    private boolean isValidSubscription(int subId) {
        boolean isValidSubId = false;
        if (SubscriptionManager.isValidSubscriptionId(subId)) {
            SubscriptionManager mSm = mContext.getSystemService(SubscriptionManager.class);
            isValidSubId = mSm.isActiveSubscriptionId(subId);
        }
        log("isValidSubscription, subId [ " + subId + " ] = " + isValidSubId);
        return isValidSubId;
    }

    private void updateSatelliteChannelDisplay(int phoneId) {
        log("updateSatelliteChannelDisplay: phoneId " + phoneId);
        if (mEnforceSatelliteChannel.isChecked()) {
            return;
        }

        int subId = SubscriptionManager.getSubscriptionId(phoneId);
        if (!isValidSubscription(subId)) {
            log("updateSatelliteChannelDisplay: invalid subId for phoneId " + phoneId);
            return;
        }

        // Assume in testing mode
        (new Thread(() -> {
            TelephonyManager tm = mTelephonyManager.createForSubscriptionId(subId);
            try {
                List<RadioAccessSpecifier> channels = tm.getSystemSelectionChannels();
                long networkTypeBitMask = tm.getAllowedNetworkTypesForReason(
                        TelephonyManager.ALLOWED_NETWORK_TYPES_REASON_TEST);
                long lteNetworkBitMask = RadioAccessFamily.getRafFromNetworkType(
                        RILConstants.NETWORK_MODE_LTE_ONLY);
                if (channels.size() != 1) {
                    return;
                }
                RadioAccessSpecifier channel = channels.getFirst();
                boolean radioAccessNetworkCheck = (channel.getRadioAccessNetwork()
                        == AccessNetworkConstants.AccessNetworkType.EUTRAN);
                boolean forceCampChecked = (radioAccessNetworkCheck
                        || (networkTypeBitMask & lteNetworkBitMask) == networkTypeBitMask);
                if (!forceCampChecked) {
                    mHandler.post(() -> {
                        if (!isAdded()) {
                            return;
                        }
                        if (phoneId != mPhoneId) return;
                        log("Force satellite get channel " + channels
                                + " get networkTypeBitMask " + networkTypeBitMask + " lte "
                                + lteNetworkBitMask);
                        // if SATELLITE_CHANNEL is the current channel
                        mEnforceSatelliteChannel.setChecked(false);
                    });
                    return;
                }
                int[] satelliteBands = channel.getBands();
                int[] satelliteChannels = channel.getChannels();

                boolean starlinkCheck = Arrays.stream(satelliteChannels).anyMatch(c -> {
                    for (int starlinkChannel : PhoneInformationUtil.STARLINK_CHANNELS) {
                        if (c == starlinkChannel) {
                            return true;
                        }
                    }
                    return false;
                });

                boolean astCheck = Arrays.stream(satelliteChannels).anyMatch(c -> {
                    for (int astChannel : PhoneInformationUtil.AST_CHANNELS) {
                        if (c == astChannel) {
                            return true;
                        }
                    }
                    return false;
                });

                int satelliteBandRadioButton;
                if (starlinkCheck) {
                    satelliteBandRadioButton = R.id.starlink_band;
                } else if (astCheck) {
                    satelliteBandRadioButton = R.id.ast_band;
                } else {
                    satelliteBandRadioButton = R.id.manual_override_band;
                    mViewModel.setSelectedManualOverrideBandIndex(0, phoneId);
                    if (satelliteBands.length > 0) {
                        int band = satelliteBands[0];
                        for (int i = 0; i < PhoneInformationUtil.BAND_VALUES.length; i++) {
                            if (band == PhoneInformationUtil.BAND_VALUES[i]) {
                                mViewModel.setSelectedManualOverrideBandIndex(0, phoneId);
                            }
                        }
                    }
                }
                PersistableBundle satelliteBandsBundle = new PersistableBundle();
                satelliteBandsBundle.putIntArray(
                        PhoneInformationUtil.KEY_SATELLITE_BANDS, satelliteBands);
                satelliteBandsBundle.putInt(PhoneInformationUtil
                                .KEY_FORCE_CAMP_SATELLITE_BAND_SELECTED, satelliteBandRadioButton);
                satelliteBandsBundle.putIntArray(PhoneInformationUtil
                        .KEY_SATELLITE_CHANNELS, satelliteChannels);
                mViewModel.setPreviousSatelliteBand(satelliteBandsBundle, phoneId);

                mHandler.post(() -> {
                    if (!isAdded()) {
                        return;
                    }
                    if (phoneId != mPhoneId) return;
                    log("Force satellite get channel " + channels
                            + " get networkTypeBitMask " + networkTypeBitMask + " lte "
                            + lteNetworkBitMask);
                    // if SATELLITE_CHANNEL is the current channel
                    mEnforceSatelliteChannel.setChecked(true);
                    enableSatelliteBandControls(false);
                });
            } catch (Exception e) {
                loge("updateSatelliteChannelDisplay " + e);
            }
        })).start();
    }


    /** Method that restore the previous satellite data mode selection. */
    private void updateSatelliteDataButton() {
        if (mSatelliteDataOriginalBundle[mPhoneId] == null) {
            // It executes only at first time
            PersistableBundle originalBundle =
                    PhoneInformationUtil.getCarrierConfig(mContext)
                            .getConfigForSubId(
                                    mSubId,
                                    KEY_SATELLITE_DATA_SUPPORT_MODE_INT,
                                    KEY_SATELLITE_ENTITLEMENT_SUPPORTED_BOOL,
                                    KEY_CARRIER_ROAMING_SATELLITE_DEFAULT_SERVICES_INT_ARRAY,
                                    KEY_CARRIER_SUPPORTED_SATELLITE_SERVICES_PER_PROVIDER_BUNDLE);
            mSatelliteDataOriginalBundle[mPhoneId] = originalBundle;
            mViewModel.setSatelliteDataModeBundle(originalBundle, mPhoneId);
            log("satData: OriginalConfig = " + originalBundle);
        }
        PersistableBundle currentBundle =
                PhoneInformationUtil.getCarrierConfig(mContext)
                        .getConfigForSubId(
                                mSubId,
                                KEY_SATELLITE_DATA_SUPPORT_MODE_INT,
                                KEY_CARRIER_ROAMING_SATELLITE_DEFAULT_SERVICES_INT_ARRAY,
                                KEY_CARRIER_SUPPORTED_SATELLITE_SERVICES_PER_PROVIDER_BUNDLE);
        int dataMode = currentBundle.getInt(KEY_SATELLITE_DATA_SUPPORT_MODE_INT, -1);
        log("satData: present dataMode = " + dataMode);
        if (dataMode != -1) {
            int checkedId = 0;
            switch (dataMode) {
                case PhoneInformationUtil.SATELLITE_DATA_SUPPORT_ONLY_RESTRICTED ->
                        checkedId = R.id.satellite_data_restricted;
                case PhoneInformationUtil.SATELLITE_DATA_SUPPORT_BANDWIDTH_CONSTRAINED ->
                        checkedId = R.id.satellite_data_constrained;
                case PhoneInformationUtil.SATELLITE_DATA_SUPPORT_ALL ->
                        checkedId = R.id.satellite_data_unConstrained;
                case PhoneInformationUtil.SATELLITE_DATA_SUPPORT_PURCHASE_ONLY ->
                        checkedId = R.id.satellite_data_purchaseMode;
            }
            mMockSatelliteData.check(checkedId);
        }
        PhoneInformationUtil.updateCarrierConfigToSupportData(
                PhoneInformationUtil.getCarrierConfig(mContext), mSubId, currentBundle);
    }

    private final RadioGroup.OnCheckedChangeListener mMockSatelliteDataListener =
            (group, checkedId) -> {
                int dataMode = PhoneInformationUtil.SATELLITE_DATA_SUPPORT_ONLY_RESTRICTED;
                mViewModel.setSatelliteDataMode(checkedId, mPhoneId);
                switch (checkedId) {
                    case R.id.satellite_data_restricted:
                        dataMode = PhoneInformationUtil.SATELLITE_DATA_SUPPORT_ONLY_RESTRICTED;
                        break;
                    case R.id.satellite_data_constrained:
                        dataMode =
                                PhoneInformationUtil.SATELLITE_DATA_SUPPORT_BANDWIDTH_CONSTRAINED;
                        break;
                    case R.id.satellite_data_unConstrained:
                        dataMode = PhoneInformationUtil.SATELLITE_DATA_SUPPORT_ALL;
                        break;
                    case R.id.satellite_data_purchaseMode:
                        dataMode = PhoneInformationUtil.SATELLITE_DATA_SUPPORT_PURCHASE_ONLY;
                        break;
                }
                log("satData: OnCheckedChangeListener setting dataMode = " + dataMode);
                if (PhoneInformationUtil.getCarrierConfig(mContext) == null) return;
                PersistableBundle overrideBundle = new PersistableBundle();
                overrideBundle.putInt(KEY_SATELLITE_DATA_SUPPORT_MODE_INT, dataMode);
                overrideBundle.putBoolean(KEY_SATELLITE_ENTITLEMENT_SUPPORTED_BOOL, false);
                if (isValidSubscription(mSubId)) {
                    PhoneInformationUtil.getCarrierConfig(mContext)
                            .overrideConfig(mSubId, overrideBundle, false);
                    log("satData: mMockSatelliteDataListener: Updated new config" + overrideBundle);
                }
            };

    private final OnCheckedChangeListener mMockSatelliteDataSwitchListener =
            (buttonView, isChecked) -> {
                log("satData: ServiceData enabling = " + isChecked);
                mViewModel.setSatelliteDataModeEnabled(isChecked, mPhoneId);
                if (isChecked) {
                    if (isValidOperator(mSubId)) {
                        log("satData: Uncapping maxAllowedDataMode");
                        PhoneInformationUtil.uncapMaxAllowedDataMode();
                        updateSatelliteDataButton();
                    } else {
                        log("satData: Not a valid Operator");
                        mMockSatelliteDataSwitch.setChecked(false);
                        return;
                    }
                } else {
                    log("satData: restoring maxAllowedDataMode");
                    PhoneInformationUtil.restoreMaxAllowedDataMode();
                    reloadCarrierConfigDefaults();
                }
                setDataModeChangeVisibility(isChecked);
            };

    private void setDataModeChangeVisibility(boolean isChecked) {
        if (isChecked) {
            mMockSatelliteData.setVisibility(View.VISIBLE);
        } else {
            mMockSatelliteData.setVisibility(View.GONE);
        }
    }

    private void reloadCarrierConfigDefaults() {
        if (mSatelliteDataOriginalBundle[mPhoneId] != null) {
            log(
                    "satData: Setting originalCarrierConfig = "
                            + mSatelliteDataOriginalBundle[mPhoneId]);
            PhoneInformationUtil.getCarrierConfig(mContext)
                    .overrideConfig(mSubId, mSatelliteDataOriginalBundle[mPhoneId], false);
            mSatelliteDataOriginalBundle[mPhoneId] = null;
            mViewModel.setSatelliteDataModeBundle(null, mPhoneId);
        }
    }

    private final OnCheckedChangeListener mMockSatelliteListener =
            (buttonView, isChecked) -> {
                int subId = mSubId;
                int phoneId = mPhoneId;
                if (SubscriptionManager.isValidPhoneId(phoneId) && isValidSubscription(subId)) {
                    if (PhoneInformationUtil.getCarrierConfig(mContext) == null) {
                        log("mMockSatelliteListener: Carrier config is null");
                        return;
                    }
                    mViewModel.setSatelliteEnabled(isChecked, phoneId);
                    if (isChecked) {
                        if (!isValidOperator(subId)) {
                            mMockSatellite.setChecked(false);
                            loge(
                                    "mMockSatelliteListener: Can't mock because no operator for"
                                            + " phone "
                                            + phoneId);
                            return;
                        }
                        PersistableBundle originalBundle = PhoneInformationUtil.getCarrierConfig(
                                mContext).getConfigForSubId(subId,
                                KEY_SATELLITE_ATTACH_SUPPORTED_BOOL,
                                KEY_SATELLITE_ENTITLEMENT_SUPPORTED_BOOL,
                                KEY_CARRIER_SUPPORTED_SATELLITE_SERVICES_PER_PROVIDER_BUNDLE);
                        mCarrierSatelliteOriginalBundle[phoneId] = originalBundle;
                        mViewModel.setSatelliteEnabledBundle(originalBundle, phoneId);

                        // APN modification
                        mOriginalApnSettings.clear();
                        mOriginalApnSettings.addAll(
                                PhoneInformationUtil.updateApnInfrastructureBitmaskForSatellite(
                                        mContext, subId, TAG));

                        PersistableBundle overrideBundle = new PersistableBundle();
                        overrideBundle.putBoolean(KEY_SATELLITE_ATTACH_SUPPORTED_BOOL, true);
                        // NOTE: In case of TMO setting KEY_SATELLITE_ENTITLEMENT_SUPPORTED_BOOL
                        // to false will result in SIM Settings not to show few items, which is
                        // expected.
                        overrideBundle.putBoolean(KEY_SATELLITE_ENTITLEMENT_SUPPORTED_BOOL, false);
                        overrideBundle.putPersistableBundle(
                                KEY_CARRIER_SUPPORTED_SATELLITE_SERVICES_PER_PROVIDER_BUNDLE,
                                PhoneInformationUtil.getSatelliteServicesBundleForOperatorPlmn(
                                        mTelephonyManager, mPhoneId, mSubId, originalBundle));
                        // Do not store current plmn as satellite plmn in allPlmnList during testing
                        SatelliteController.getInstance()
                                .setSatelliteIgnorePlmnListFromStorage(true);
                        log("mMockSatelliteListener: old " + originalBundle);
                        log("mMockSatelliteListener: new " + overrideBundle);
                        PhoneInformationUtil.getCarrierConfig(mContext).overrideConfig(subId,
                                overrideBundle, false);
                    } else {
                        try {
                            // APN restoration
                            PhoneInformationUtil.restoreOriginalApns(mContext,
                                    mOriginalApnSettings, TAG);
                            mOriginalApnSettings.clear();

                            PhoneInformationUtil.getCarrierConfig(mContext).overrideConfig(subId,
                                    mCarrierSatelliteOriginalBundle[phoneId], false);
                            mCarrierSatelliteOriginalBundle[phoneId] = null;
                            mViewModel.setSatelliteEnabledBundle(null, phoneId);
                            // Reset to original configuration
                            PhoneInformationUtil
                                    .clearIgnorePlmnsOnConfigChange(mContext, subId);
                            log(
                                    "mMockSatelliteListener: Successfully cleared mock for phone "
                                            + phoneId);
                        } catch (Exception e) {
                            loge(
                                    "mMockSatelliteListener: Can't clear mock because invalid sub"
                                            + " Id "
                                            + subId
                                            + ", insert SIM and use adb shell cmd phone cc"
                                            + " clear-values");
                            // Keep show toggle ON if the view is not destroyed. If destroyed, must
                            // use cmd to reset, because upon creation the view doesn't remember the
                            // last toggle state while override mock is still in place.
                            mMockSatellite.setChecked(true);
                        }
                    }
                }
            };

    private boolean isValidOperator(int subId) {
        String operatorNumeric = null;
        if (isValidSubscription(subId)) {
            operatorNumeric = mTelephonyManager.getNetworkOperatorForPhone(mPhoneId);
            TelephonyManager tm;
            if (TextUtils.isEmpty(operatorNumeric)
                    && (tm = mContext.getSystemService(TelephonyManager.class)) != null) {
                operatorNumeric = tm.getSimOperatorNumericForPhone(mPhoneId);
            }
        }
        return !TextUtils.isEmpty(operatorNumeric);
    }

    private void updatePhoneIndex() {
        log("updatePhoneIndex");
        // update the subId
        mTelephonyManager = mTelephonyManager.createForSubscriptionId(mSubId);

        // update the phoneId
        if (mSystemUser) {
            mPhone = PhoneFactory.getPhone(mPhoneId);
        }

        updateAllFields();
    }

    private final Handler mHandler =
            new Handler(Looper.getMainLooper()) {
                @Override
                public void handleMessage(Message msg) {
                    super.handleMessage(msg);
                }
            };

    private static void log(String s) {
        Log.d(TAG, s);
    }

    private static void loge(String s) {
        Log.e(TAG, s);
    }
}