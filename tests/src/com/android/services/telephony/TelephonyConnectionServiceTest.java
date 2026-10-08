/*
 * Copyright (C) 2016 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.services.telephony;

import static android.telecom.Connection.PROPERTY_WIFI;
import static android.telecom.Connection.PROPERTY_IS_RTT;
import static android.telephony.DisconnectCause.EMERGENCY_PERM_FAILURE;
import static android.telephony.DisconnectCause.EMERGENCY_TEMP_FAILURE;
import static android.telephony.DisconnectCause.ERROR_UNSPECIFIED;
import static android.telephony.DisconnectCause.NOT_DISCONNECTED;
import static android.telephony.DomainSelectionService.SELECTOR_TYPE_CALLING;
import static android.telephony.NetworkRegistrationInfo.DOMAIN_CS;
import static android.telephony.NetworkRegistrationInfo.DOMAIN_PS;
import static android.telephony.emergency.EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_POLICE;
import static android.telephony.ims.ImsReasonInfo.CODE_SIP_ALTERNATE_EMERGENCY_CALL;

import static com.android.internal.telephony.RILConstants.GSM_PHONE;
import static com.android.services.telephony.TelephonyConnectionService.TIMEOUT_TO_DYNAMIC_ROUTING_MS;

import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertFalse;
import static junit.framework.Assert.assertNotNull;
import static junit.framework.Assert.assertNull;
import static junit.framework.Assert.assertTrue;
import static junit.framework.Assert.fail;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.content.ComponentName;
import android.content.Context;
import android.content.res.Resources;
import android.net.Uri;
import android.os.AsyncResult;
import android.os.Bundle;
import android.os.Handler;
import android.os.ParcelFileDescriptor;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.telecom.Conference;
import android.telecom.Conferenceable;
import android.telecom.ConnectionRequest;
import android.telecom.DisconnectCause;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.telephony.AccessNetworkConstants;
import android.telephony.CarrierConfigManager;
import android.telephony.DataSpecificRegistrationInfo;
import android.telephony.DomainSelectionService;
import android.telephony.NetworkRegistrationInfo;
import android.telephony.RadioAccessFamily;
import android.telephony.ServiceState;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.telephony.emergency.EmergencyNumber;
import android.telephony.ims.ImsReasonInfo;
import android.telephony.ims.stub.ImsRegistrationImplBase;
import android.util.ArrayMap;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.TelephonyTestBase;
import com.android.ims.ImsCall;
import com.android.ims.ImsManager;
import com.android.internal.telecom.IConnectionService;
import com.android.internal.telephony.Call;
import com.android.internal.telephony.CallStateException;
import com.android.internal.telephony.Connection;
import com.android.internal.telephony.LocaleTracker;
import com.android.internal.telephony.Phone;
import com.android.internal.telephony.PhoneConstants;
import com.android.internal.telephony.PhoneFactory;
import com.android.internal.telephony.PhoneInternalInterface.DialArgs;
import com.android.internal.telephony.RadioInterfaceCapabilityController;
import com.android.internal.telephony.ServiceStateTracker;
import com.android.internal.telephony.data.PhoneSwitcher;
import com.android.internal.telephony.domainselection.DomainSelectionConnection;
import com.android.internal.telephony.domainselection.DomainSelectionResolver;
import com.android.internal.telephony.domainselection.EmergencyCallDomainSelectionConnection;
import com.android.internal.telephony.domainselection.NormalCallDomainSelectionConnection;
import com.android.internal.telephony.emergency.EmergencyNumberTracker;
import com.android.internal.telephony.emergency.EmergencyStateTracker;
import com.android.internal.telephony.emergency.RadioOnHelper;
import com.android.internal.telephony.emergency.RadioOnStateListener;
import com.android.internal.telephony.flags.FeatureFlags;
import com.android.internal.telephony.flags.Flags;
import com.android.internal.telephony.gsm.SuppServiceNotification;
import com.android.internal.telephony.imsphone.ImsPhone;
import com.android.internal.telephony.imsphone.ImsPhoneCall;
import com.android.internal.telephony.imsphone.ImsPhoneConnection;
import com.android.internal.telephony.satellite.SatelliteController;
import com.android.internal.telephony.satellite.SatelliteSOSMessageRecommender;
import com.android.internal.telephony.subscription.SubscriptionInfoInternal;
import com.android.internal.telephony.subscription.SubscriptionManagerService;
import com.android.services.telephony.domainselection.DynamicRoutingController;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Unit tests for TelephonyConnectionService.
 */

@RunWith(AndroidJUnit4.class)
public class TelephonyConnectionServiceTest extends TelephonyTestBase {
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    private static final String NORMAL_ROUTED_EMERGENCY_NUMBER = "110";
    private static final String EMERGENCY_ROUTED_EMERGENCY_NUMBER = "911";
    private static final EmergencyNumber MOCK_NORMAL_NUMBER = new EmergencyNumber(
            NORMAL_ROUTED_EMERGENCY_NUMBER,
            "US" /* country */,
            null /* mcc */,
            EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_UNSPECIFIED,
            Collections.emptyList() /* categories */,
            EmergencyNumber.EMERGENCY_NUMBER_SOURCE_NETWORK_SIGNALING,
            EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL);
    private static final EmergencyNumber MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING =
            new EmergencyNumber(
                    NORMAL_ROUTED_EMERGENCY_NUMBER,
                    "US" /* country */,
                    "455" /* mcc */,
                    EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_UNSPECIFIED,
                    Collections.emptyList() /* categories */,
                    EmergencyNumber.EMERGENCY_NUMBER_SOURCE_NETWORK_SIGNALING,
                    EmergencyNumber.EMERGENCY_CALL_ROUTING_UNKNOWN);
    private static final EmergencyNumber MOCK_EMERGENCY_NUMBER = new EmergencyNumber(
            EMERGENCY_ROUTED_EMERGENCY_NUMBER,
            "US" /* country */,
            null /* mcc */,
            EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_UNSPECIFIED,
            Collections.emptyList() /* categories */,
            EmergencyNumber.EMERGENCY_NUMBER_SOURCE_NETWORK_SIGNALING,
            EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY);

    /**
     * Unlike {@link TestTelephonyConnection}, a bare minimal {@link TelephonyConnection} impl
     * that does not try to configure anything.
     */
    public static class SimpleTelephonyConnection extends TelephonyConnection {
        public boolean wasDisconnected = false;
        public boolean wasUnheld = false;
        public boolean wasHeld = false;

        @Override
        public TelephonyConnection cloneConnection() {
            return null;
        }

        @Override
        public void hangup(int telephonyDisconnectCode) {
            wasDisconnected = true;
        }

        @Override
        public void onUnhold() {
            wasUnheld = true;
        }

        @Override
        public void onHold() {
            wasHeld = true;
        }

        @Override
        void setOriginalConnection(com.android.internal.telephony.Connection connection) {
            mOriginalConnection = connection;
        }
    }

    public static class SimpleConference extends Conference {
        public boolean wasDisconnected = false;
        public boolean wasUnheld = false;

        public SimpleConference(PhoneAccountHandle phoneAccountHandle) {
            super(phoneAccountHandle);
        }

        @Override
        public void onDisconnect() {
            wasDisconnected = true;
        }

        @Override
        public void onUnhold() {
            wasUnheld = true;
        }
    }

    private static final long TIMEOUT_MS = 100;
    private static final int SLOT_0_PHONE_ID = 0;
    private static final int SLOT_1_PHONE_ID = 1;
    private static final int SLOT_2_PHONE_ID = 2;
    private static final int PUBLIC_SUB_ID = 1;
    private static final int CBRS_SUB_ID = 2;
    private static final int PRIVATE_NETWORK_SUB_ID = 3;

    private static final ComponentName TEST_COMPONENT_NAME = new ComponentName(
            "com.android.phone.tests", TelephonyConnectionServiceTest.class.getName());
    private static final String TEST_ACCOUNT_ID1 = "0"; // subid 0
    private static final String TEST_ACCOUNT_ID2 = "1"; // subid 1
    private static final PhoneAccountHandle PHONE_ACCOUNT_HANDLE_1 = new PhoneAccountHandle(
            TEST_COMPONENT_NAME, TEST_ACCOUNT_ID1);
    private static final PhoneAccountHandle PHONE_ACCOUNT_HANDLE_2 = new PhoneAccountHandle(
            TEST_COMPONENT_NAME, TEST_ACCOUNT_ID2);
    private static final Uri TEST_ADDRESS = Uri.parse("tel:+16505551212");
    private static final String TELECOM_CALL_ID1 = "TC1";
    private static final String TEST_EMERGENCY_NUMBER = "911";
    private static final String DISCONNECT_REASON_SATELLITE_ENABLED = "SATELLITE_ENABLED";
    private static final String DISCONNECT_REASON_CARRIER_ROAMING_SATELLITE_MODE =
            "CARRIER_ROAMING_SATELLITE_MODE";
    private android.telecom.Connection mConnection;

    @Mock TelephonyConnectionService.TelephonyManagerProxy mTelephonyManagerProxy;
    @Mock TelephonyConnectionService.SubscriptionManagerProxy mSubscriptionManagerProxy;
    @Mock TelephonyConnectionService.PhoneFactoryProxy mPhoneFactoryProxy;
    @Mock DeviceState mDeviceState;
    @Mock TelephonyConnectionService.PhoneSwitcherProxy mPhoneSwitcherProxy;
    @Mock TelephonyConnectionService.PhoneNumberUtilsProxy mPhoneNumberUtilsProxy;
    @Mock TelephonyConnectionService.PhoneUtilsProxy mPhoneUtilsProxy;
    @Mock TelephonyConnectionService.DisconnectCauseFactory mDisconnectCauseFactory;
    @Mock SatelliteController mSatelliteController;
    @Mock EmergencyNumberTracker mEmergencyNumberTracker;
    @Mock PhoneSwitcher mPhoneSwitcher;
    @Mock RadioOnHelper mRadioOnHelper;
    @Mock ServiceStateTracker mSST;
    @Mock Call mCall;
    @Mock Call mCall2;
    @Mock com.android.internal.telephony.Connection mInternalConnection;
    @Mock com.android.internal.telephony.Connection mInternalConnection2;
    @Mock DomainSelectionResolver mDomainSelectionResolver;
    @Mock EmergencyCallDomainSelectionConnection mEmergencyCallDomainSelectionConnection;
    @Mock NormalCallDomainSelectionConnection mNormalCallDomainSelectionConnection;
    @Mock ImsPhone mImsPhone;
    @Mock ImsPhoneCall mImsPhoneCall;
    @Mock ImsPhoneConnection mImsPhoneConnection;
    @Mock SubscriptionManagerService mSubscriptionManagerService;
    @Mock private SatelliteSOSMessageRecommender mSatelliteSOSMessageRecommender;
    @Mock private EmergencyStateTracker mEmergencyStateTracker;
    @Mock private DynamicRoutingController mDynamicRoutingController;
    @Mock private Resources mMockResources;
    @Mock private FeatureFlags mFeatureFlags;
    @Mock private com.android.server.telecom.flags.FeatureFlags mTelecomFlags;
    private Phone mPhone0;
    private Phone mPhone1;

    private static class TestTelephonyConnectionService extends TelephonyConnectionService {

        private final Context mContext;

        TestTelephonyConnectionService(Context context) {
            mContext = context;
        }

        @Override
        public void onCreate() {
            // attach test context.
            attachBaseContext(mContext);
            super.onCreate();
        }
    }

    private TelephonyConnectionService mTestConnectionService;
    private IConnectionService.Stub mBinderStub;

    @Before
    public void setUp() throws Exception {
        super.setUp();

        LocaleTracker mockLocaleTracker = Mockito.mock(LocaleTracker.class);
        Mockito.when(mockLocaleTracker.getLastKnownCountryIso()).thenReturn("");
        Mockito.when(mSST.getLocaleTracker()).thenReturn(mockLocaleTracker);

        Phone defaultPhone = PhoneFactory.getDefaultPhone();
        if (defaultPhone != null) {
            Mockito.when(defaultPhone.getServiceStateTracker()).thenReturn(mSST);
        }
        mTestConnectionService = new TestTelephonyConnectionService(mContext);
        mTestConnectionService.setFeatureFlags(mFeatureFlags, mTelecomFlags);
        mTestConnectionService.setPhoneFactoryProxy(mPhoneFactoryProxy);
        mTestConnectionService.setSubscriptionManagerProxy(mSubscriptionManagerProxy);
        // Set configurations statically
        doReturn(false).when(mDeviceState).shouldCheckSimStateBeforeOutgoingCall(any());
        mTestConnectionService.setPhoneSwitcherProxy(mPhoneSwitcherProxy);
        doReturn(mPhoneSwitcher).when(mPhoneSwitcherProxy).getPhoneSwitcher();
        when(mPhoneNumberUtilsProxy.convertToEmergencyNumber(any(), anyString()))
                .thenAnswer(invocation -> invocation.getArgument(1));
        mTestConnectionService.setPhoneNumberUtilsProxy(mPhoneNumberUtilsProxy);
        mTestConnectionService.setPhoneUtilsProxy(mPhoneUtilsProxy);
        mTestConnectionService.setDeviceState(mDeviceState);
        mTestConnectionService.setRadioOnHelper(mRadioOnHelper);
        doAnswer(invocation -> DisconnectCauseUtil.toTelecomDisconnectCause(
                invocation.getArgument(0), invocation.getArgument(1)))
                .when(mDisconnectCauseFactory).toTelecomDisconnectCause(anyInt(), any());
        doAnswer(invocation -> DisconnectCauseUtil.toTelecomDisconnectCause(
                invocation.getArgument(0), invocation.getArgument(1),
                (int) invocation.getArgument(2)))
                .when(mDisconnectCauseFactory).toTelecomDisconnectCause(anyInt(), any(), anyInt());
        mTestConnectionService.setDisconnectCauseFactory(mDisconnectCauseFactory);
        replaceInstance(DomainSelectionResolver.class, "sInstance", null,
                mDomainSelectionResolver);
        replaceInstance(TelephonyConnectionService.class, "mDomainSelectionResolver",
                mTestConnectionService, mDomainSelectionResolver);
        replaceInstance(TelephonyConnectionService.class, "mEmergencyStateTracker",
                mTestConnectionService, mEmergencyStateTracker);
        replaceInstance(EmergencyStateTracker.class, "INSTANCE", null, mEmergencyStateTracker);
        replaceInstance(TelephonyConnectionService.class, "mSatelliteSOSMessageRecommender",
                mTestConnectionService, mSatelliteSOSMessageRecommender);
        doNothing().when(mSatelliteSOSMessageRecommender).onEmergencyCallStarted(any(),
                anyBoolean());
        doNothing().when(mSatelliteSOSMessageRecommender).onEmergencyCallConnectionStateChanged(
                anyString(), anyInt());
        doReturn(CompletableFuture.completedFuture(NOT_DISCONNECTED))
                .when(mEmergencyStateTracker)
                .startEmergencyCall(any(), any(), eq(false));
        replaceInstance(TelephonyConnectionService.class,
                "mDomainSelectionMainExecutor", mTestConnectionService, getExecutor());
        doReturn(false).when(mDomainSelectionResolver).isDomainSelectionSupported();
        doReturn(null).when(mDomainSelectionResolver).getDomainSelectionConnection(
                any(), anyInt(), anyBoolean());
        replaceInstance(SatelliteController.class, "sInstance", null, mSatelliteController);
        replaceInstance(TelephonyConnectionService.class,
                "mSatelliteController", mTestConnectionService, mSatelliteController);
        doReturn(mMockResources).when(mContext).getResources();
        replaceInstance(SubscriptionManagerService.class, "sInstance", null,
                mSubscriptionManagerService);
        replaceInstance(DynamicRoutingController.class, "sInstance", null,
                mDynamicRoutingController);

        mTestConnectionService.onCreate();
        mTestConnectionService.setTelephonyManagerProxy(mTelephonyManagerProxy);

        mBinderStub = (IConnectionService.Stub) mTestConnectionService.onBind(null);
        doReturn(true).when(mFeatureFlags).key2gToggleEmergency();
        applyRadioCapability(TelephonyManager.CAPABILITY_SECONDARY_LINK_BANDWIDTH_VISIBLE);
    }

    @After
    public void tearDown() throws Exception {
        if (mTestConnectionService != null
                && mTestConnectionService.getEmergencyConnection() != null) {
            mTestConnectionService.onLocalHangup(mTestConnectionService.getEmergencyConnection());
        }
        mTestConnectionService = null;
        super.tearDown();
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Slot 0 is IN_SERVICE, Slot 1 is OUT_OF_SERVICE (emergency calls only)
     * - Slot 1 is in Emergency SMS Mode
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 1 phone
     */
    @Test
    @SmallTest
    public void testEmergencySmsModeSimEmergencyOnly() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                true /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        setEmergencySmsMode(slot1Phone, true);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot1Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Slot 0 is IN_SERVICE, Slot 1 is OUT_OF_SERVICE
     * - Slot 1 is in Emergency SMS Mode
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 0 phone
     */
    @Test
    @SmallTest
    public void testEmergencySmsModeSimOutOfService() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        setEmergencySmsMode(slot1Phone, true);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot0Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Users default Voice SIM choice is IN_SERVICE
     *
     * Result: getFirstPhoneForEmergencyCall returns the default Voice SIM choice.
     */
    @Test
    @SmallTest
    public void testDefaultVoiceSimInService() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                true /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot0Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Users default data SIM choice is OUT_OF_SERVICE (emergency calls only)
     *
     * Result: getFirstPhoneForEmergencyCall returns the default data SIM choice.
     */
    @Test
    @SmallTest
    public void testDefaultDataSimEmergencyOnly() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                true /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        setDefaultDataPhoneId(SLOT_1_PHONE_ID);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot1Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Users default data SIM choice is OUT_OF_SERVICE
     *
     * Result: getFirstPhoneForEmergencyCall does not return the default data SIM choice.
     */
    @Test
    @SmallTest
    public void testDefaultDataSimOutOfService() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        setDefaultDataPhoneId(SLOT_1_PHONE_ID);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot0Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Slot 0 is OUT_OF_SERVICE, Slot 1 is OUT_OF_SERVICE (emergency calls only)
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 1 phone
     */
    @Test
    @SmallTest
    public void testSlot1EmergencyOnly() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                true /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot1Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Slot 0 is OUT_OF_SERVICE, Slot 1 is IN_SERVICE
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 1 phone
     */
    @Test
    @SmallTest
    public void testSlot1InService() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot1Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Slot 0 is PUK locked, Slot 1 is ready
     * - Slot 0 is LTE capable, Slot 1 is GSM capable
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 1 phone. Although Slot 0 is more
     * capable, it is locked, so use the other slot.
     */
    @Test
    @SmallTest
    public void testSlot0PukLocked() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        // Set Slot 0 to be PUK locked
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_PUK_REQUIRED);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        // Make Slot 0 higher capability
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_LTE);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_GSM);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot1Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Slot 0 is PIN locked, Slot 1 is ready
     * - Slot 0 is LTE capable, Slot 1 is GSM capable
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 1 phone. Although Slot 0 is more
     * capable, it is locked, so use the other slot.
     */
    @Test
    @SmallTest
    public void testSlot0PinLocked() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        // Set Slot 0 to be PUK locked
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_PIN_REQUIRED);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        // Make Slot 0 higher capability
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_LTE);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_GSM);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot1Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Slot 1 is PUK locked, Slot 0 is ready
     * - Slot 1 is LTE capable, Slot 0 is GSM capable
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 0 phone. Although Slot 1 is more
     * capable, it is locked, so use the other slot.
     */
    @Test
    @SmallTest
    public void testSlot1PukLocked() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        // Set Slot 1 to be PUK locked
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_PUK_REQUIRED);
        // Make Slot 1 higher capability
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_GSM);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_LTE);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot0Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Slot 1 is PIN locked, Slot 0 is ready
     * - Slot 1 is LTE capable, Slot 0 is GSM capable
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 0 phone. Although Slot 1 is more
     * capable, it is locked, so use the other slot.
     */
    @Test
    @SmallTest
    public void testSlot1PinLocked() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        // Set Slot 1 to be PUK locked
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_PIN_REQUIRED);
        // Make Slot 1 higher capability
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_GSM);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_LTE);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot0Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, only slot 1 inserted and PUK locked
     * - slot 1 has higher capabilities
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 1 phone because it is the only one
     * with a SIM inserted (even if it is PUK locked)
     */
    @Test
    @SmallTest
    public void testSlot1PinLockedAndSlot0Absent() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_ABSENT);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_PIN_REQUIRED);
        // Slot 1 has more capabilities
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_GSM);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_LTE);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot1Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Slot 1 is LTE capable, Slot 0 is GSM capable
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 1 phone because it is more capable
     */
    @Test
    @SmallTest
    public void testSlot1HigherCapability() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        // Make Slot 1 higher capability
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_GSM);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_LTE);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot1Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Slot 1 is GSM/LTE capable, Slot 0 is GSM capable
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 1 phone because it has more
     * capabilities.
     */
    @Test
    @SmallTest
    public void testSlot1MoreCapabilities() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        // Make Slot 1 more capable
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_LTE);
        setPhoneRadioAccessFamily(slot1Phone,
                RadioAccessFamily.RAF_GSM | RadioAccessFamily.RAF_LTE);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot1Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Both SIMs PUK Locked
     * - Slot 0 is LTE capable, Slot 1 is GSM capable
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 0 phone because it is more capable,
     * ignoring that both SIMs are PUK locked.
     */
    @Test
    @SmallTest
    public void testSlot0MoreCapableBothPukLocked() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_PUK_REQUIRED);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_PUK_REQUIRED);
        // Make Slot 0 higher capability
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_LTE);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_GSM);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot0Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, two slots with SIMs inserted
     * - Both SIMs have the same capability
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 0 phone because it is the first slot.
     */
    @Test
    @SmallTest
    public void testEqualCapabilityTwoSimsInserted() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        // Make Capability the same
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_LTE);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_LTE);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot0Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, only slot 0 inserted
     * - Both SIMs have the same capability
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 0 phone because it is the only one
     * with a SIM inserted
     */
    @Test
    @SmallTest
    public void testEqualCapabilitySim0Inserted() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_ABSENT);
        // Make Capability the same
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_LTE);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_LTE);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot0Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, only slot 1 inserted
     * - Both SIMs have the same capability
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 1 phone because it is the only one
     * with a SIM inserted
     */
    @Test
    @SmallTest
    public void testEqualCapabilitySim1Inserted() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_ABSENT);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        // Make Capability the same
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_LTE);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_LTE);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot1Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device with one ESIM, only slot 1 inserted has PSIM inserted
     * - Both phones have the same capability
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 1 phone because it is the only one
     * with a SIM inserted
     */
    @Test
    @SmallTest
    public void testEqualCapabilitySim1Inserted_WithOneEsim() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
            false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
            false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        when(slot0Phone.getSubId()).thenReturn(SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        // Make Capability the same
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_LTE);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_LTE);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot1Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, no SIMs inserted
     * - SIM 1 has the higher capability
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 1 phone, since it is a higher
     * capability
     */
    @Test
    @SmallTest
    public void testSim1HigherCapabilityNoSimsInserted() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_ABSENT);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_ABSENT);
        // Make Capability the same
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_GSM);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_LTE);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot1Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, no SIMs inserted
     * - Both SIMs have the same capability (Unknown)
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 0 phone, since it is the first slot.
     */
    @Test
    @SmallTest
    public void testEqualCapabilityNoSimsInserted() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_ABSENT);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_ABSENT);
        // Make Capability the same
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_UNKNOWN);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_UNKNOWN);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot0Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, no SIMs inserted (one ESIM)
     * - Both SIMs have the same capability (Unknown)
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 0 phone, since it is the first slot.
     */
    @Test
    @SmallTest
    public void testEqualCapabilityNoSimsInserted_WithOneESim() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
            false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
            false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_ABSENT);
        when(slot1Phone.getSubId()).thenReturn(SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        // Make Capability the samesvim
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_UNKNOWN);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_UNKNOWN);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot0Phone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM Device, both ESIMS (no profile activated)
     * - Both phones have the same capability (Unknown)
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 0 phone, since it is the first slot.
     */
    @Test
    @SmallTest
    public void testEqualCapabilityNoSimsInserted_WithTwoESims() {
        Phone slot0Phone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
            false /*isEmergencyOnly*/);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
            false /*isEmergencyOnly*/);
        setDefaultPhone(slot0Phone);
        setupDeviceConfig(slot0Phone, slot1Phone, SLOT_0_PHONE_ID);
        when(slot0Phone.getSubId()).thenReturn(SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        when(slot1Phone.getSubId()).thenReturn(SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        // Make Capability the sames
        setPhoneRadioAccessFamily(slot0Phone, RadioAccessFamily.RAF_UNKNOWN);
        setPhoneRadioAccessFamily(slot1Phone, RadioAccessFamily.RAF_UNKNOWN);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(slot0Phone, resultPhone);
    }

    /**
     * The modem has returned a temporary error when placing an emergency call on a phone with one
     * SIM slot.
     *
     * Verify that dial is called on the same phone again when retryOutgoingOriginalConnection is
     * called.
     */
    @Test
    @SmallTest
    public void testRetryOutgoingOriginalConnection_redialTempFailOneSlot() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        Phone slot0Phone = c.getPhone();
        when(slot0Phone.getPhoneId()).thenReturn(SLOT_0_PHONE_ID);
        setPhonesDialConnection(slot0Phone, c.getOriginalConnection());
        List<Phone> phones = new ArrayList<>(1);
        phones.add(slot0Phone);
        setPhones(phones);
        c.setAddress(TEST_ADDRESS, TelecomManager.PRESENTATION_ALLOWED);

        mTestConnectionService.retryOutgoingOriginalConnection(c,
                c.getPhone(), false /*isPermanentFailure*/);

        // We never need to be notified in telecom that the PhoneAccount has changed, because it
        // was redialed on the same slot
        assertEquals(0, c.getNotifyPhoneAccountChangedCount());
        try {
            verify(slot0Phone).dial(anyString(), any(), any());
        } catch (CallStateException e) {
            // This shouldn't happen
            fail();
        }
    }

    /**
     * The modem has returned a permanent failure when placing an emergency call on a phone with one
     * SIM slot.
     *
     * Verify that the connection is set to disconnected with an error disconnect cause and dial is
     * not called.
     */
    @Test
    @SmallTest
    public void testRetryOutgoingOriginalConnection_redialPermFailOneSlot() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        Phone slot0Phone = c.getPhone();
        when(slot0Phone.getPhoneId()).thenReturn(SLOT_0_PHONE_ID);
        List<Phone> phones = new ArrayList<>(1);
        phones.add(slot0Phone);
        setPhones(phones);
        c.setAddress(TEST_ADDRESS, TelecomManager.PRESENTATION_ALLOWED);

        mTestConnectionService.retryOutgoingOriginalConnection(c,
                c.getPhone(), true /*isPermanentFailure*/);

        // We never need to be notified in telecom that the PhoneAccount has changed, because it
        // was never redialed
        assertEquals(0, c.getNotifyPhoneAccountChangedCount());
        try {
            verify(slot0Phone, never()).dial(anyString(), any(), any());
        } catch (CallStateException e) {
            // This shouldn't happen
            fail();
        }
        assertEquals(c.getState(), android.telecom.Connection.STATE_DISCONNECTED);
        assertEquals(c.getDisconnectCause().getCode(), DisconnectCause.ERROR);
    }

    /**
     * The modem has returned a temporary failure when placing an emergency call on a phone with two
     * SIM slots.
     *
     * Verify that the emergency call is dialed on the other slot and telecom is notified of the new
     * PhoneAccount.
     */
    @Test
    @SmallTest
    public void testRetryOutgoingOriginalConnection_redialTempFailTwoSlot() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        Phone slot0Phone = c.getPhone();
        when(slot0Phone.getPhoneId()).thenReturn(SLOT_0_PHONE_ID);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setPhonesDialConnection(slot1Phone, c.getOriginalConnection());
        c.setAddress(TEST_ADDRESS, TelecomManager.PRESENTATION_ALLOWED);
        List<Phone> phones = new ArrayList<>(2);
        phones.add(slot0Phone);
        phones.add(slot1Phone);
        setPhones(phones);
        doReturn(PHONE_ACCOUNT_HANDLE_1).when(mPhoneUtilsProxy).makePstnPhoneAccountHandle(
                slot0Phone);
        doReturn(PHONE_ACCOUNT_HANDLE_2).when(mPhoneUtilsProxy).makePstnPhoneAccountHandle(
                slot1Phone);

        mTestConnectionService.retryOutgoingOriginalConnection(c,
                c.getPhone(), false /*isPermanentFailure*/);

        // The cache should still contain all of the Phones, since it was a temporary failure.
        assertEquals(2, mTestConnectionService.mEmergencyRetryCache.second.size());
        // We need to be notified in Telecom that the PhoneAccount has changed, because it was
        // redialed on another slot
        assertEquals(1, c.getNotifyPhoneAccountChangedCount());
        try {
            verify(slot1Phone).dial(anyString(), any(), any());
        } catch (CallStateException e) {
            // This shouldn't happen
            fail();
        }
    }

    /**
     * The modem has returned a temporary failure when placing an emergency call on a phone with two
     * SIM slots.
     *
     * Verify that the emergency call is dialed on the other slot and telecom is notified of the new
     * PhoneAccount.
     */
    @Test
    @SmallTest
    public void testRetryOutgoingOriginalConnection_redialPermFailTwoSlot() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        Phone slot0Phone = c.getPhone();
        when(slot0Phone.getPhoneId()).thenReturn(SLOT_0_PHONE_ID);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setPhonesDialConnection(slot1Phone, c.getOriginalConnection());
        c.setAddress(TEST_ADDRESS, TelecomManager.PRESENTATION_ALLOWED);
        List<Phone> phones = new ArrayList<>(2);
        phones.add(slot0Phone);
        phones.add(slot1Phone);
        setPhones(phones);
        doReturn(PHONE_ACCOUNT_HANDLE_1).when(mPhoneUtilsProxy).makePstnPhoneAccountHandle(
                slot0Phone);
        doReturn(PHONE_ACCOUNT_HANDLE_2).when(mPhoneUtilsProxy).makePstnPhoneAccountHandle(
                slot1Phone);

        mTestConnectionService.retryOutgoingOriginalConnection(c,
                c.getPhone(), true /*isPermanentFailure*/);

        // The cache should only contain the slot1Phone.
        assertEquals(1, mTestConnectionService.mEmergencyRetryCache.second.size());
        // We need to be notified in Telecom that the PhoneAccount has changed, because it was
        // redialed on another slot
        assertEquals(1, c.getNotifyPhoneAccountChangedCount());
        try {
            verify(slot1Phone).dial(anyString(), any(), any());
        } catch (CallStateException e) {
            // This shouldn't happen
            fail();
        }
    }

    /**
     * The modem has returned a temporary failure twice while placing an emergency call on a phone
     * with two SIM slots.
     *
     * Verify that the emergency call is dialed on slot 1 and then on slot 0 and telecom is
     * notified of this twice.
     */
    @Test
    @SmallTest
    public void testRetryOutgoingOriginalConnection_redialTempFailTwoSlot_twoFailure() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        Phone slot0Phone = c.getPhone();
        when(slot0Phone.getPhoneId()).thenReturn(SLOT_0_PHONE_ID);
        setPhonesDialConnection(slot0Phone, c.getOriginalConnection());
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setPhonesDialConnection(slot1Phone, c.getOriginalConnection());
        c.setAddress(TEST_ADDRESS, TelecomManager.PRESENTATION_ALLOWED);
        List<Phone> phones = new ArrayList<>(2);
        phones.add(slot0Phone);
        phones.add(slot1Phone);
        setPhones(phones);
        doReturn(PHONE_ACCOUNT_HANDLE_1).when(mPhoneUtilsProxy).makePstnPhoneAccountHandle(
                slot0Phone);
        doReturn(PHONE_ACCOUNT_HANDLE_2).when(mPhoneUtilsProxy).makePstnPhoneAccountHandle(
                slot1Phone);

        // First Temporary failure
        mTestConnectionService.retryOutgoingOriginalConnection(c,
                c.getPhone(), false /*isPermanentFailure*/);
        // Set the Phone to the new phone that was just used to dial.
        c.setMockPhone(slot1Phone);
        // The cache should still contain all of the Phones, since it was a temporary failure.
        assertEquals(2, mTestConnectionService.mEmergencyRetryCache.second.size());
        // Make sure slot 1 is next in the queue.
        assertEquals(slot1Phone, mTestConnectionService.mEmergencyRetryCache.second.peek());
        // Second Temporary failure
        mTestConnectionService.retryOutgoingOriginalConnection(c,
                c.getPhone(), false /*isPermanentFailure*/);
        // Set the Phone to the new phone that was just used to dial.
        c.setMockPhone(slot0Phone);
        // The cache should still contain all of the Phones, since it was a temporary failure.
        assertEquals(2, mTestConnectionService.mEmergencyRetryCache.second.size());
        // Make sure slot 0 is next in the queue.
        assertEquals(slot0Phone, mTestConnectionService.mEmergencyRetryCache.second.peek());

        // We need to be notified in Telecom that the PhoneAccount has changed, because it was
        // redialed on another slot
        assertEquals(2, c.getNotifyPhoneAccountChangedCount());
        try {
            verify(slot0Phone).dial(anyString(), any(), any());
            verify(slot1Phone).dial(anyString(), any(), any());
        } catch (CallStateException e) {
            // This shouldn't happen
            fail();
        }
    }

    /**
     * The modem has returned a permanent failure twice while placing an emergency call on a phone
     * with two SIM slots.
     *
     * Verify that the emergency call is dialed on slot 1 and then disconnected and telecom is
     * notified of the change to slot 1.
     */
    @Test
    @SmallTest
    public void testRetryOutgoingOriginalConnection_redialPermFailTwoSlot_twoFailure() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        Phone slot0Phone = c.getPhone();
        when(slot0Phone.getPhoneId()).thenReturn(SLOT_0_PHONE_ID);
        Phone slot1Phone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setPhonesDialConnection(slot1Phone, c.getOriginalConnection());
        c.setAddress(TEST_ADDRESS, TelecomManager.PRESENTATION_ALLOWED);
        List<Phone> phones = new ArrayList<>(2);
        phones.add(slot0Phone);
        phones.add(slot1Phone);
        setPhones(phones);
        doReturn(PHONE_ACCOUNT_HANDLE_1).when(mPhoneUtilsProxy).makePstnPhoneAccountHandle(
                slot0Phone);
        doReturn(PHONE_ACCOUNT_HANDLE_2).when(mPhoneUtilsProxy).makePstnPhoneAccountHandle(
                slot1Phone);

        // First Permanent failure
        mTestConnectionService.retryOutgoingOriginalConnection(c,
                c.getPhone(), true /*isPermanentFailure*/);
        // Set the Phone to the new phone that was just used to dial.
        c.setMockPhone(slot1Phone);
        // The cache should only contain one phone
        assertEquals(1, mTestConnectionService.mEmergencyRetryCache.second.size());
        // Make sure slot 1 is next in the queue.
        assertEquals(slot1Phone, mTestConnectionService.mEmergencyRetryCache.second.peek());
        // Second Permanent failure
        mTestConnectionService.retryOutgoingOriginalConnection(c,
                c.getPhone(), true /*isPermanentFailure*/);
        // The cache should be empty
        assertEquals(true, mTestConnectionService.mEmergencyRetryCache.second.isEmpty());

        assertEquals(c.getState(), android.telecom.Connection.STATE_DISCONNECTED);
        assertEquals(c.getDisconnectCause().getCode(), DisconnectCause.ERROR);
        // We need to be notified in Telecom that the PhoneAccount has changed, because it was
        // redialed on another slot
        assertEquals(1, c.getNotifyPhoneAccountChangedCount());
        try {
            verify(slot1Phone).dial(anyString(), any(), any());
            verify(slot0Phone, never()).dial(anyString(), any(), any());
        } catch (CallStateException e) {
            // This shouldn't happen
            fail();
        }
    }

    @Test
    @SmallTest
    public void testSuppServiceNotification() {
        TestTelephonyConnection c = new TestTelephonyConnection();

        // We need to set the original connection to cause the supp service notification
        // registration to occur.
        Phone phone = c.getPhone();
        c.setOriginalConnection(c.getOriginalConnection());
        doReturn(mContext).when(phone).getContext();

        // When the registration occurs, we'll capture the handler and message so we can post our
        // own messages to it.
        ArgumentCaptor<Handler> handlerCaptor = ArgumentCaptor.forClass(Handler.class);
        ArgumentCaptor<Integer> messageCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(phone).registerForSuppServiceNotification(handlerCaptor.capture(),
                messageCaptor.capture(), any());
        Handler handler = handlerCaptor.getValue();
        int message = messageCaptor.getValue();

        // With the handler and message now known, we'll post a supp service notification.
        AsyncResult result = getSuppServiceNotification(
                SuppServiceNotification.NOTIFICATION_TYPE_CODE_1,
                SuppServiceNotification.CODE_1_CALL_FORWARDED);
        handler.obtainMessage(message, result).sendToTarget();
        waitForHandlerAction(handler, TIMEOUT_MS);

        assertTrue(c.getLastConnectionEvents().contains(TelephonyManager.EVENT_CALL_FORWARDED));

        // With the handler and message now known, we'll post a supp service notification.
        result = getSuppServiceNotification(
                SuppServiceNotification.NOTIFICATION_TYPE_CODE_1,
                SuppServiceNotification.CODE_1_CALL_IS_WAITING);
        handler.obtainMessage(message, result).sendToTarget();
        waitForHandlerAction(handler, TIMEOUT_MS);

        // We we want the 3rd event since the forwarding one above sends 2.
        assertEquals(c.getLastConnectionEvents().get(2),
                TelephonyManager.EVENT_SUPPLEMENTARY_SERVICE_NOTIFICATION);
        Bundle extras = c.getLastConnectionEventExtras().get(2);
        assertEquals(SuppServiceNotification.NOTIFICATION_TYPE_CODE_1,
                extras.getInt(TelephonyManager.EXTRA_NOTIFICATION_TYPE));
        assertEquals(SuppServiceNotification.CODE_1_CALL_IS_WAITING,
                extras.getInt(TelephonyManager.EXTRA_NOTIFICATION_CODE));
    }

    /**
     * Test that the TelephonyConnectionService successfully performs a DDS switch before a call
     * when we are not roaming and the carrier only supports SUPL over the data plane.
     */
    @Test
    @SmallTest
    public void testCreateOutgoingEmergencyConnection_delayDial_carrierconfig_dds() {
        // Setup test to not support SUPL on the non-DDS subscription
        doReturn(true).when(mDeviceState).isSuplDdsSwitchRequiredForEmergencyCall(any());
        getTestContext().getCarrierConfig(0 /*subId*/).putStringArray(
                CarrierConfigManager.Gps.KEY_ES_SUPL_DATA_PLANE_ONLY_ROAMING_PLMN_STRING_ARRAY,
                null);
        getTestContext().getCarrierConfig(0 /*subId*/).putInt(
                CarrierConfigManager.Gps.KEY_ES_SUPL_CONTROL_PLANE_SUPPORT_INT,
                CarrierConfigManager.Gps.SUPL_EMERGENCY_MODE_TYPE_DP_ONLY);
        getTestContext().getCarrierConfig(0 /*subId*/).putString(
                CarrierConfigManager.Gps.KEY_ES_EXTENSION_SEC_STRING, "150");

        Phone testPhone = setupConnectionServiceForDelayDial(
                false /* isRoaming */, false /* setOperatorName */, null /* operator long name*/,
                        null /* operator short name */, null /* operator numeric name */);
        verify(mPhoneSwitcher).overrideDefaultDataForEmergency(eq(0) /*phoneId*/ ,
                eq(150) /*extensionTime*/, any());
    }

    /**
     * Test that the TelephonyConnectionService successfully turns radio on before placing the
     * emergency call.
     */
    @Test
    @SmallTest
    @DisableFlags(Flags.FLAG_PREVENT_RADIO_ON_WHEN_APM_ON)
    public void testCreateOutgoingEmerge_exitingApm_disconnected() {
        doReturn(false).when(mFeatureFlags).preventRadioOnWhenApmOn();
        when(mDeviceState.isAirplaneModeOn(any())).thenReturn(true);
        Phone testPhone = setupConnectionServiceInApm();

        ArgumentCaptor<RadioOnStateListener.Callback> callback =
                ArgumentCaptor.forClass(RadioOnStateListener.Callback.class);
        verify(mRadioOnHelper).triggerRadioOnAndListen(callback.capture(), eq(true),
                eq(testPhone), eq(false), eq(0));

        assertFalse(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_OUT_OF_SERVICE, false));
        when(mSST.isRadioOn()).thenReturn(true);
        assertTrue(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_OUT_OF_SERVICE, false));

        mConnection.setDisconnected(null);
        callback.getValue().onComplete(null, true);
        for (Phone phone : mPhoneFactoryProxy.getPhones()) {
            verify(phone).setRadioPower(true, false, false, true);
        }
    }

    /**
     * Test that when preventRadioOnWhenApmOn flag is enabled, disconnecting an emergency call
     * while APM is ON returns true for isOkToCall and does NOT turn on radio in handleOnComplete.
     */
    @Test
    @SmallTest
    @EnableFlags(Flags.FLAG_PREVENT_RADIO_ON_WHEN_APM_ON)
    public void testCreateOutgoingEmergency_exitingApm_disconnected_preventRadioOn() {
        doReturn(true).when(mFeatureFlags).preventRadioOnWhenApmOn();
        when(mDeviceState.isAirplaneModeOn(any())).thenReturn(true);
        Phone testPhone = setupConnectionServiceInApm();

        ArgumentCaptor<RadioOnStateListener.Callback> callback =
                ArgumentCaptor.forClass(RadioOnStateListener.Callback.class);
        verify(mRadioOnHelper).triggerRadioOnAndListen(callback.capture(), eq(true),
                eq(testPhone), eq(false), eq(0));

        mConnection.setDisconnected(null);
        // With flag enabled and connection disconnected, isOkToCall returns true early
        // even when radio is not on and domain selection is disabled.
        assertTrue(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_OUT_OF_SERVICE, false));

        callback.getValue().onComplete(null, true);
        // Verify radio is NOT turned on for any phone because APM is ON.
        for (Phone phone : mPhoneFactoryProxy.getPhones()) {
            verify(phone, never()).setRadioPower(anyBoolean(), anyBoolean(), anyBoolean(),
                    anyBoolean());
        }
    }

    /**
     * Test that the TelephonyConnectionService successfully turns radio on before placing the
     * emergency call.
     */
    @Test
    @SmallTest
    public void testCreateOutgoingEmergencyConnection_exitingApm_placeCall() {
        when(mDeviceState.isAirplaneModeOn(any())).thenReturn(true);
        Phone testPhone = setupConnectionServiceInApm();

        ArgumentCaptor<RadioOnStateListener.Callback> callback =
                ArgumentCaptor.forClass(RadioOnStateListener.Callback.class);
        verify(mRadioOnHelper).triggerRadioOnAndListen(callback.capture(), eq(true),
                eq(testPhone), eq(false), eq(0));

        assertFalse(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_OUT_OF_SERVICE, false));
        when(mSST.isRadioOn()).thenReturn(true);
        assertTrue(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_OUT_OF_SERVICE, false));

        callback.getValue().onComplete(null, true);

        try {
            doAnswer(invocation -> null).when(mContext).startActivityAsUser(any(), any());
            verify(testPhone).dial(anyString(), any(), any());
        } catch (CallStateException e) {
            // This shouldn't happen
            fail();
        }
        verify(mSatelliteSOSMessageRecommender).onEmergencyCallStarted(any(), anyBoolean());
    }

    /**
     * Test that the TelephonyConnectionService successfully dials an outgoing normal routed
     * emergency call on an in-service sim.
     */
    @Test
    @SmallTest
    public void testCreateOutgoingConnectionForNormalRoutedEmergencyCall()
            throws CallStateException {
        // A whole load of annoying mocks to set up to test this scenario.
        // We'll purposely try to start the call on the limited service phone.
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, NORMAL_ROUTED_EMERGENCY_NUMBER,
                        null))
                .build();

        // First phone is in limited service.
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_EMERGENCY_ONLY,
                true /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone0)
                .getImsRegistrationTech();
        doReturn(0).when(testPhone0).getSubId();
        setupMockEmergencyNumbers(testPhone0, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));

        // Second phone is in full service; this is ultimately the one we want to pick.
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone1)
                .getImsRegistrationTech();
        doReturn(1).when(testPhone1).getSubId();
        setupMockEmergencyNumbers(testPhone1, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));

        // Make sure both phones are going to prefer in service for normal routed ecalls.
        doReturn(true).when(testPhone0).shouldPreferInServiceSimForNormalRoutedEmergencyCall();
        doReturn(true).when(testPhone1).shouldPreferInServiceSimForNormalRoutedEmergencyCall();

        // A whole load of other stuff that needs to be setup for this to work.
        doReturn(GSM_PHONE).when(testPhone0).getPhoneType();
        doReturn(GSM_PHONE).when(testPhone1).getPhoneType();
        List<Phone> phones = new ArrayList<>(2);
        doReturn(true).when(testPhone0).isRadioOn();
        doReturn(true).when(testPhone1).isRadioOn();
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        doReturn(0).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_1));
        doReturn(1).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_2));
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_2, testPhone1);
        setupDeviceConfig(testPhone0, testPhone1, 0);
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(
                eq(NORMAL_ROUTED_EMERGENCY_NUMBER));
        HashMap<Integer, List<EmergencyNumber>> emergencyNumbers = new HashMap<>(1);
        List<EmergencyNumber> numbers = new ArrayList<>();
        numbers.add(MOCK_EMERGENCY_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING);
        emergencyNumbers.put(0 /*subId*/, numbers);
        doReturn(emergencyNumbers).when(mTelephonyManagerProxy).getCurrentEmergencyNumberList();
        doReturn(2).when(mTelephonyManagerProxy).getPhoneCount();

        // All of that for... this.
        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);
        assertNotNull("test connection was not set up correctly.", mConnection);

        // Lets make sure we DID try to place the call on phone 1, which is the in service phone.
        verify(testPhone1).dial(anyString(), any(DialArgs.class), any(Consumer.class));
        // And make sure we DID NOT try to place the call on phone 0, which is in limited service.
        verify(testPhone0, never()).dial(anyString(), any(DialArgs.class), any(Consumer.class));
    }

    /**
     * Test that the TelephonyConnectionService successfully dials an outgoing normal routed
     * emergency call on an in-service sim also tried to enable the 2g network.
     */
    @Test
    @SmallTest
    public void testCreateOutgoingConnection_emergencyCall_radioInterfaceCapabilityNotSupported()
            throws Exception {
        // A whole load of annoying mocks to set up to test this scenario.
        // We'll purposely try to start the call on the limited service phone.
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, NORMAL_ROUTED_EMERGENCY_NUMBER,
                        null))
                .build();

        // First phone is in limited service.
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_EMERGENCY_ONLY,
                true /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone0)
                                                               .getImsRegistrationTech();
        doReturn(0).when(testPhone0).getSubId();
        setupMockEmergencyNumbers(testPhone0, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));

        // Second phone is in full service; this is ultimately the one we want to pick.
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone1)
                                                               .getImsRegistrationTech();
        doReturn(1).when(testPhone1).getSubId();
        setupMockEmergencyNumbers(testPhone1, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));

        // Make sure both phones are going to prefer in service for normal routed ecalls.
        doReturn(true).when(testPhone0).shouldPreferInServiceSimForNormalRoutedEmergencyCall();
        doReturn(true).when(testPhone1).shouldPreferInServiceSimForNormalRoutedEmergencyCall();

        // A whole load of other stuff that needs to be setup for this to work.
        doReturn(GSM_PHONE).when(testPhone0).getPhoneType();
        doReturn(GSM_PHONE).when(testPhone1).getPhoneType();
        List<Phone> phones = new ArrayList<>(2);
        doReturn(true).when(testPhone0).isRadioOn();
        doReturn(true).when(testPhone1).isRadioOn();
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        doReturn(0).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_1));
        doReturn(1).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_2));
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_2, testPhone1);
        setupDeviceConfig(testPhone0, testPhone1, 0);
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(
                eq(NORMAL_ROUTED_EMERGENCY_NUMBER));
        HashMap<Integer, List<EmergencyNumber>> emergencyNumbers = new HashMap<>(1);
        List<EmergencyNumber> numbers = new ArrayList<>();
        numbers.add(MOCK_EMERGENCY_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING);
        emergencyNumbers.put(0 /*subId*/, numbers);
        doReturn(emergencyNumbers).when(mTelephonyManagerProxy).getCurrentEmergencyNumberList();
        doReturn(2).when(mTelephonyManagerProxy).getPhoneCount();

        // All of that for... this.
        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);
        assertNotNull("test connection was not set up correctly.", mConnection);

        // Lets make sure we DID try to place the call on phone 1, which is the in service phone.
        verify(testPhone1).dial(anyString(), any(DialArgs.class), any(Consumer.class));
        // And make sure we DID NOT try to place the call on phone 0, which is in limited service.
        verify(testPhone0, never()).dial(anyString(), any(DialArgs.class), any(Consumer.class));
    }

    @Test
    @SmallTest
    public void testCreateOutgoingConnection_emergencyCall_2gAlreadyEnabled() throws Exception {
        applyRadioCapability(TelephonyManager.CAPABILITY_USES_ALLOWED_NETWORK_TYPES_BITMASK);
        // A whole load of annoying mocks to set up to test this scenario.
        // We'll purposely try to start the call on the limited service phone.
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, NORMAL_ROUTED_EMERGENCY_NUMBER,
                        null))
                .build();

        // First phone is in limited service.
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_EMERGENCY_ONLY,
                true /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone0)
                                                               .getImsRegistrationTech();
        doReturn(0).when(testPhone0).getSubId();
        setupMockEmergencyNumbers(testPhone0, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));

        // Second phone is in full service; this is ultimately the one we want to pick.
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone1)
                                                               .getImsRegistrationTech();
        doReturn(TelephonyManager.NETWORK_TYPE_BITMASK_GSM).when(testPhone1).getAllowedNetworkTypes(
                TelephonyManager.ALLOWED_NETWORK_TYPES_REASON_ENABLE_2G);
        doReturn(1).when(testPhone1).getSubId();
        setupMockEmergencyNumbers(testPhone1, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));

        // Make sure both phones are going to prefer in service for normal routed ecalls.
        doReturn(true).when(testPhone0).shouldPreferInServiceSimForNormalRoutedEmergencyCall();
        doReturn(true).when(testPhone1).shouldPreferInServiceSimForNormalRoutedEmergencyCall();

        // A whole load of other stuff that needs to be setup for this to work.
        doReturn(GSM_PHONE).when(testPhone0).getPhoneType();
        doReturn(GSM_PHONE).when(testPhone1).getPhoneType();
        List<Phone> phones = new ArrayList<>(2);
        doReturn(true).when(testPhone0).isRadioOn();
        doReturn(true).when(testPhone1).isRadioOn();
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        doReturn(0).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_1));
        doReturn(1).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_2));
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_2, testPhone1);
        setupDeviceConfig(testPhone0, testPhone1, 0);
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(
                eq(NORMAL_ROUTED_EMERGENCY_NUMBER));
        HashMap<Integer, List<EmergencyNumber>> emergencyNumbers = new HashMap<>(1);
        List<EmergencyNumber> numbers = new ArrayList<>();
        numbers.add(MOCK_EMERGENCY_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING);
        emergencyNumbers.put(0 /*subId*/, numbers);
        doReturn(emergencyNumbers).when(mTelephonyManagerProxy).getCurrentEmergencyNumberList();
        doReturn(2).when(mTelephonyManagerProxy).getPhoneCount();

        // All of that for... this.
        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);
        assertNotNull("test connection was not set up correctly.", mConnection);

        // Lets make sure we DID try to place the call on phone 1, which is the in service phone.
        verify(testPhone1).dial(anyString(), any(DialArgs.class), any(Consumer.class));
        // And make sure we DID NOT try to place the call on phone 0, which is in limited service.
        verify(testPhone0, never()).dial(anyString(), any(DialArgs.class), any(Consumer.class));
    }

    @Test
    @SmallTest
    public void testCreateOutgoingConnection_emergencyCall_when2gEmergencyDisabledInCarrierConfig()
            throws Exception {
        applyRadioCapability(TelephonyManager.CAPABILITY_USES_ALLOWED_NETWORK_TYPES_BITMASK);
        // A whole load of annoying mocks to set up to test this scenario.
        // We'll purposely try to start the call on the limited service phone.
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, NORMAL_ROUTED_EMERGENCY_NUMBER,
                        null))
                .build();

        // First phone is in limited service.
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_EMERGENCY_ONLY,
                true /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone0)
                                                               .getImsRegistrationTech();
        doReturn(0).when(testPhone0).getSubId();
        setupMockEmergencyNumbers(testPhone0, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));

        // Second phone is in full service; this is ultimately the one we want to pick.
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone1)
                                                               .getImsRegistrationTech();
        doReturn(1).when(testPhone1).getSubId();
        doReturn(TelephonyManager.NETWORK_TYPE_BITMASK_LTE).when(testPhone1).getAllowedNetworkTypes(
                TelephonyManager.ALLOWED_NETWORK_TYPES_REASON_ENABLE_2G);
        setupMockEmergencyNumbers(testPhone1, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));

        // Make sure both phones are going to prefer in service for normal routed ecalls.
        doReturn(true).when(testPhone0).shouldPreferInServiceSimForNormalRoutedEmergencyCall();
        doReturn(true).when(testPhone1).shouldPreferInServiceSimForNormalRoutedEmergencyCall();

        // A whole load of other stuff that needs to be setup for this to work.
        doReturn(GSM_PHONE).when(testPhone0).getPhoneType();
        doReturn(GSM_PHONE).when(testPhone1).getPhoneType();
        List<Phone> phones = new ArrayList<>(2);
        doReturn(true).when(testPhone0).isRadioOn();
        doReturn(true).when(testPhone1).isRadioOn();
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        doReturn(0).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_1));
        doReturn(1).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_2));
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_2, testPhone1);
        setupDeviceConfig(testPhone0, testPhone1, 0);
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(
                eq(NORMAL_ROUTED_EMERGENCY_NUMBER));
        HashMap<Integer, List<EmergencyNumber>> emergencyNumbers = new HashMap<>(1);
        List<EmergencyNumber> numbers = new ArrayList<>();
        numbers.add(MOCK_EMERGENCY_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING);
        emergencyNumbers.put(0 /*subId*/, numbers);
        doReturn(emergencyNumbers).when(mTelephonyManagerProxy).getCurrentEmergencyNumberList();
        doReturn(2).when(mTelephonyManagerProxy).getPhoneCount();

        // All of that for... this.
        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);
        assertNotNull("test connection was not set up correctly.", mConnection);

        // Lets make sure we DID try to place the call on phone 1, which is the in service phone.
        verify(testPhone1).dial(anyString(), any(DialArgs.class), any(Consumer.class));
        // And make sure we DID NOT try to place the call on phone 0, which is in limited service.
        verify(testPhone0, never()).dial(anyString(), any(DialArgs.class), any(Consumer.class));
    }

    @EnableFlags(Flags.FLAG_KEY_2G_TOGGLE_EMERGENCY)
    @Test
    @SmallTest
    public void testCreateOutgoingConnection_emergencyCall_verifyByCarrierConfig()
            throws Exception {
        applyRadioCapability(TelephonyManager.CAPABILITY_USES_ALLOWED_NETWORK_TYPES_BITMASK);
        // A whole load of annoying mocks to set up to test this scenario.
        // We'll purposely try to start the call on the limited service phone.
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, NORMAL_ROUTED_EMERGENCY_NUMBER,
                        null))
                .build();

        // First phone is in limited service.
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_EMERGENCY_ONLY,
                true /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone0)
                                                               .getImsRegistrationTech();
        doReturn(0).when(testPhone0).getSubId();
        setupMockEmergencyNumbers(testPhone0, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));

        // Second phone is in full service; this is ultimately the one we want to pick.
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone1)
                                                               .getImsRegistrationTech();
        doReturn(1).when(testPhone1).getSubId();
        doReturn(TelephonyManager.NETWORK_TYPE_BITMASK_LTE).when(testPhone1).getAllowedNetworkTypes(
                TelephonyManager.ALLOWED_NETWORK_TYPES_REASON_ENABLE_2G);
        setupMockEmergencyNumbers(testPhone1, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));
        getTestContext().getCarrierConfig(testPhone1.getSubId()).putBoolean(
                CarrierConfigManager.KEY_ENABLE_2G_FOR_EMERGENCY_CALL,
                true);

        // Make sure both phones are going to prefer in service for normal routed ecalls.
        doReturn(true).when(testPhone0).shouldPreferInServiceSimForNormalRoutedEmergencyCall();
        doReturn(true).when(testPhone1).shouldPreferInServiceSimForNormalRoutedEmergencyCall();

        // A whole load of other stuff that needs to be setup for this to work.
        doReturn(GSM_PHONE).when(testPhone0).getPhoneType();
        doReturn(GSM_PHONE).when(testPhone1).getPhoneType();
        List<Phone> phones = new ArrayList<>(2);
        doReturn(true).when(testPhone0).isRadioOn();
        doReturn(true).when(testPhone1).isRadioOn();
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        doReturn(0).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_1));
        doReturn(1).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_2));
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_2, testPhone1);
        setupDeviceConfig(testPhone0, testPhone1, 0);
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(
                eq(NORMAL_ROUTED_EMERGENCY_NUMBER));
        HashMap<Integer, List<EmergencyNumber>> emergencyNumbers = new HashMap<>(1);
        List<EmergencyNumber> numbers = new ArrayList<>();
        numbers.add(MOCK_EMERGENCY_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING);
        emergencyNumbers.put(0 /*subId*/, numbers);
        doReturn(emergencyNumbers).when(mTelephonyManagerProxy).getCurrentEmergencyNumberList();
        doReturn(2).when(mTelephonyManagerProxy).getPhoneCount();

        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);
        assertNotNull("test connection was not set up correctly.", mConnection);

        mTestConnectionService.getEnable2gHelper().onComplete(true);

        // Lets make sure we DID try to place the call on phone 1, which is the in service phone.
        verify(testPhone1).dial(anyString(), any(DialArgs.class), any(Consumer.class));
        // And make sure we DID NOT try to place the call on phone 0, which is in limited service.
        verify(testPhone0, never()).dial(anyString(), any(DialArgs.class), any(Consumer.class));
    }

    @EnableFlags(Flags.FLAG_KEY_2G_TOGGLE_EMERGENCY)
    @Test
    @SmallTest
    public void testCreateOutgoingConnection_emergencyCall_phoneCountryIsoMatched()
            throws Exception {
        applyRadioCapability(TelephonyManager.CAPABILITY_USES_ALLOWED_NETWORK_TYPES_BITMASK);
        // A whole load of annoying mocks to set up to test this scenario.
        // We'll purposely try to start the call on the limited service phone.
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, NORMAL_ROUTED_EMERGENCY_NUMBER,
                        null))
                .build();

        // First phone is in limited service.
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_EMERGENCY_ONLY,
                true /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone0)
                                                               .getImsRegistrationTech();
        doReturn(0).when(testPhone0).getSubId();
        setupMockEmergencyNumbers(testPhone0, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));

        // Second phone is in full service; this is ultimately the one we want to pick.
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone1)
                                                               .getImsRegistrationTech();
        doReturn(1).when(testPhone1).getSubId();
        when(mTelephonyManagerProxy.getNetworkCountryIso(eq(testPhone1.getPhoneId()))).thenReturn(
                "in");
        doReturn(TelephonyManager.NETWORK_TYPE_BITMASK_LTE).when(testPhone1).getAllowedNetworkTypes(
                TelephonyManager.ALLOWED_NETWORK_TYPES_REASON_ENABLE_2G);
        setupMockEmergencyNumbers(testPhone1, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));
        getTestContext().getCarrierConfig(testPhone1.getSubId()).putBoolean(
                CarrierConfigManager.KEY_ENABLE_2G_FOR_EMERGENCY_CALL,
                true);

        // Make sure both phones are going to prefer in service for normal routed ecalls.
        doReturn(true).when(testPhone0).shouldPreferInServiceSimForNormalRoutedEmergencyCall();
        doReturn(true).when(testPhone1).shouldPreferInServiceSimForNormalRoutedEmergencyCall();

        // A whole load of other stuff that needs to be setup for this to work.
        doReturn(GSM_PHONE).when(testPhone0).getPhoneType();
        doReturn(GSM_PHONE).when(testPhone1).getPhoneType();
        List<Phone> phones = new ArrayList<>(2);
        doReturn(true).when(testPhone0).isRadioOn();
        doReturn(true).when(testPhone1).isRadioOn();
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        doReturn(0).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_1));
        doReturn(1).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_2));
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_2, testPhone1);
        setupDeviceConfig(testPhone0, testPhone1, 0);
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(
                eq(NORMAL_ROUTED_EMERGENCY_NUMBER));
        when(mMockResources.getStringArray(anyInt())).thenReturn(new String[]{"in"});

        HashMap<Integer, List<EmergencyNumber>> emergencyNumbers = new HashMap<>(1);
        List<EmergencyNumber> numbers = new ArrayList<>();
        numbers.add(MOCK_EMERGENCY_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING);
        emergencyNumbers.put(0 /*subId*/, numbers);
        doReturn(emergencyNumbers).when(mTelephonyManagerProxy).getCurrentEmergencyNumberList();
        doReturn(2).when(mTelephonyManagerProxy).getPhoneCount();

        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);
        assertNotNull("test connection was not set up correctly.", mConnection);

        mTestConnectionService.getEnable2gHelper().onComplete(false);

        // Lets make sure we DID try to place the call on phone 1, which is the in service phone.
        verify(testPhone1).dial(anyString(), any(DialArgs.class), any(Consumer.class));
        // And make sure we DID NOT try to place the call on phone 0, which is in limited service.
        verify(testPhone0, never()).dial(anyString(), any(DialArgs.class), any(Consumer.class));
    }

    @EnableFlags(Flags.FLAG_KEY_2G_TOGGLE_EMERGENCY)
    @Test
    @SmallTest
    public void testCreateOutgoingConnection_emergencyCall_callCanceledByUserBeforeDialExecuted()
            throws Exception {
        applyRadioCapability(TelephonyManager.CAPABILITY_USES_ALLOWED_NETWORK_TYPES_BITMASK);
        // A whole load of annoying mocks to set up to test this scenario.
        // We'll purposely try to start the call on the limited service phone.
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, NORMAL_ROUTED_EMERGENCY_NUMBER,
                        null))
                .build();

        // First phone is in limited service.
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_EMERGENCY_ONLY,
                true /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone0)
                                                               .getImsRegistrationTech();
        doReturn(0).when(testPhone0).getSubId();
        setupMockEmergencyNumbers(testPhone0, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));

        // Second phone is in full service; this is ultimately the one we want to pick.
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone1)
                                                               .getImsRegistrationTech();
        doReturn(1).when(testPhone1).getSubId();
        when(mTelephonyManagerProxy.getNetworkCountryIso(eq(testPhone1.getPhoneId()))).thenReturn(
                "in");
        doReturn(TelephonyManager.NETWORK_TYPE_BITMASK_LTE).when(testPhone1).getAllowedNetworkTypes(
                TelephonyManager.ALLOWED_NETWORK_TYPES_REASON_ENABLE_2G);
        setupMockEmergencyNumbers(testPhone1, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));
        getTestContext().getCarrierConfig(testPhone1.getSubId()).putBoolean(
                CarrierConfigManager.KEY_ENABLE_2G_FOR_EMERGENCY_CALL,
                true);

        // Make sure both phones are going to prefer in service for normal routed ecalls.
        doReturn(true).when(testPhone0).shouldPreferInServiceSimForNormalRoutedEmergencyCall();
        doReturn(true).when(testPhone1).shouldPreferInServiceSimForNormalRoutedEmergencyCall();

        // A whole load of other stuff that needs to be setup for this to work.
        doReturn(GSM_PHONE).when(testPhone0).getPhoneType();
        doReturn(GSM_PHONE).when(testPhone1).getPhoneType();
        List<Phone> phones = new ArrayList<>(2);
        doReturn(true).when(testPhone0).isRadioOn();
        doReturn(true).when(testPhone1).isRadioOn();
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        doReturn(0).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_1));
        doReturn(1).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_2));
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_2, testPhone1);
        setupDeviceConfig(testPhone0, testPhone1, 0);
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(
                eq(NORMAL_ROUTED_EMERGENCY_NUMBER));
        when(mMockResources.getStringArray(anyInt())).thenReturn(new String[]{"in"});

        HashMap<Integer, List<EmergencyNumber>> emergencyNumbers = new HashMap<>(1);
        List<EmergencyNumber> numbers = new ArrayList<>();
        numbers.add(MOCK_EMERGENCY_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING);
        emergencyNumbers.put(0 /*subId*/, numbers);
        doReturn(emergencyNumbers).when(mTelephonyManagerProxy).getCurrentEmergencyNumberList();
        doReturn(2).when(mTelephonyManagerProxy).getPhoneCount();

        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);
        assertNotNull("test connection was not set up correctly.", mConnection);

        mConnection.setDisconnected(new DisconnectCause(DisconnectCause.REJECTED));

        mTestConnectionService.getEnable2gHelper().onComplete(false);

        // Lets make sure we DID try to place the call on phone 1, which is the in service phone.
        verify(testPhone1,  never()).dial(anyString(), any(DialArgs.class), any(Consumer.class));
        // And make sure we DID NOT try to place the call on phone 0, which is in limited service.
        verify(testPhone0, never()).dial(anyString(), any(DialArgs.class), any(Consumer.class));
    }

    @EnableFlags(Flags.FLAG_KEY_2G_TOGGLE_EMERGENCY)
    @Test
    @SmallTest
    public void testCreateOutgoingConnection_emergencyCall_phoneCountryIsoNotMatch()
            throws Exception {
        applyRadioCapability(TelephonyManager.CAPABILITY_USES_ALLOWED_NETWORK_TYPES_BITMASK);
        // A whole load of annoying mocks to set up to test this scenario.
        // We'll purposely try to start the call on the limited service phone.
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, NORMAL_ROUTED_EMERGENCY_NUMBER,
                        null))
                .build();

        // First phone is in limited service.
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_EMERGENCY_ONLY,
                true /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone0)
                                                               .getImsRegistrationTech();
        doReturn(0).when(testPhone0).getSubId();
        setupMockEmergencyNumbers(testPhone0, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));

        // Second phone is in full service; this is ultimately the one we want to pick.
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone1)
                                                               .getImsRegistrationTech();
        doReturn(1).when(testPhone1).getSubId();
        when(mTelephonyManagerProxy.getNetworkCountryIso(eq(testPhone1.getPhoneId()))).thenReturn(
                "in");
        doReturn(TelephonyManager.NETWORK_TYPE_BITMASK_LTE).when(testPhone1).getAllowedNetworkTypes(
                TelephonyManager.ALLOWED_NETWORK_TYPES_REASON_ENABLE_2G);
        setupMockEmergencyNumbers(testPhone1, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));
        getTestContext().getCarrierConfig(testPhone1.getSubId()).putBoolean(
                CarrierConfigManager.KEY_ENABLE_2G_FOR_EMERGENCY_CALL,
                true);

        // Make sure both phones are going to prefer in service for normal routed ecalls.
        doReturn(true).when(testPhone0).shouldPreferInServiceSimForNormalRoutedEmergencyCall();
        doReturn(true).when(testPhone1).shouldPreferInServiceSimForNormalRoutedEmergencyCall();

        // A whole load of other stuff that needs to be setup for this to work.
        doReturn(GSM_PHONE).when(testPhone0).getPhoneType();
        doReturn(GSM_PHONE).when(testPhone1).getPhoneType();
        List<Phone> phones = new ArrayList<>(2);
        doReturn(true).when(testPhone0).isRadioOn();
        doReturn(true).when(testPhone1).isRadioOn();
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        doReturn(0).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_1));
        doReturn(1).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_2));
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_2, testPhone1);
        setupDeviceConfig(testPhone0, testPhone1, 0);
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(
                eq(NORMAL_ROUTED_EMERGENCY_NUMBER));
        when(mMockResources.getStringArray(anyInt())).thenReturn(new String[]{"us"});

        HashMap<Integer, List<EmergencyNumber>> emergencyNumbers = new HashMap<>(1);
        List<EmergencyNumber> numbers = new ArrayList<>();
        numbers.add(MOCK_EMERGENCY_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING);
        emergencyNumbers.put(0 /*subId*/, numbers);
        doReturn(emergencyNumbers).when(mTelephonyManagerProxy).getCurrentEmergencyNumberList();
        doReturn(2).when(mTelephonyManagerProxy).getPhoneCount();

        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);
        assertNotNull("test connection was not set up correctly.", mConnection);

        // Lets make sure we DID try to place the call on phone 1, which is the in service phone.
        verify(testPhone1).dial(anyString(), any(DialArgs.class), any(Consumer.class));
        // And make sure we DID NOT try to place the call on phone 0, which is in limited service.
        verify(testPhone0, never()).dial(anyString(), any(DialArgs.class), any(Consumer.class));
    }

    @Test
    @SmallTest
    @DisableFlags(Flags.FLAG_KEY_2G_TOGGLE_EMERGENCY)
    public void testCreateOutgoingConnection_emergencyCall_disable2gToggleEmergencyFlag()
            throws Exception {
        doReturn(false).when(mFeatureFlags).key2gToggleEmergency();
        applyRadioCapability(TelephonyManager.CAPABILITY_USES_ALLOWED_NETWORK_TYPES_BITMASK);
        // A whole load of annoying mocks to set up to test this scenario.
        // We'll purposely try to start the call on the limited service phone.
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, NORMAL_ROUTED_EMERGENCY_NUMBER,
                        null))
                .build();

        // First phone is in limited service.
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_EMERGENCY_ONLY,
                true /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone0)
                                                               .getImsRegistrationTech();
        doReturn(0).when(testPhone0).getSubId();
        setupMockEmergencyNumbers(testPhone0, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));

        // Second phone is in full service; this is ultimately the one we want to pick.
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        doReturn(ImsRegistrationImplBase.REGISTRATION_TECH_LTE).when(testPhone1)
                                                               .getImsRegistrationTech();
        doReturn(1).when(testPhone1).getSubId();
        setupMockEmergencyNumbers(testPhone1, List.of(MOCK_NORMAL_NUMBER,
                MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING, MOCK_EMERGENCY_NUMBER));

        // Make sure both phones are going to prefer in service for normal routed ecalls.
        doReturn(true).when(testPhone0).shouldPreferInServiceSimForNormalRoutedEmergencyCall();
        doReturn(true).when(testPhone1).shouldPreferInServiceSimForNormalRoutedEmergencyCall();

        // A whole load of other stuff that needs to be setup for this to work.
        doReturn(GSM_PHONE).when(testPhone0).getPhoneType();
        doReturn(GSM_PHONE).when(testPhone1).getPhoneType();
        List<Phone> phones = new ArrayList<>(2);
        doReturn(true).when(testPhone0).isRadioOn();
        doReturn(true).when(testPhone1).isRadioOn();
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        doReturn(0).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_1));
        doReturn(1).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(
                eq(PHONE_ACCOUNT_HANDLE_2));
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_2, testPhone1);
        setupDeviceConfig(testPhone0, testPhone1, 0);
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(
                eq(NORMAL_ROUTED_EMERGENCY_NUMBER));
        HashMap<Integer, List<EmergencyNumber>> emergencyNumbers = new HashMap<>(1);
        List<EmergencyNumber> numbers = new ArrayList<>();
        numbers.add(MOCK_EMERGENCY_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER);
        numbers.add(MOCK_NORMAL_NUMBER_WITH_UNKNOWN_ROUTING);
        emergencyNumbers.put(0 /*subId*/, numbers);
        doReturn(emergencyNumbers).when(mTelephonyManagerProxy).getCurrentEmergencyNumberList();
        doReturn(2).when(mTelephonyManagerProxy).getPhoneCount();

        // All of that for... this.
        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);
        assertNotNull("test connection was not set up correctly.", mConnection);

        // Lets make sure we DID try to place the call on phone 1, which is the in service phone.
        verify(testPhone1).dial(anyString(), any(DialArgs.class), any(Consumer.class));
        // And make sure we DID NOT try to place the call on phone 0, which is in limited service.
        verify(testPhone0, never()).dial(anyString(), any(DialArgs.class), any(Consumer.class));
        verify(testPhone1, never()).getAllowedNetworkTypes(
                TelephonyManager.ALLOWED_NETWORK_TYPES_REASON_ENABLE_2G);
    }

    /**
     * Test that the TelephonyConnectionService successfully turns satellite off before placing the
     * emergency call.
     */
    @Test
    @SmallTest
    public void testCreateOutgoingEmergencyConnection_exitingSatellite_placeCall() {
        when(mSatelliteController.isSatelliteEnabledOrBeingEnabled()).thenReturn(true);
        doReturn(true).when(mMockResources).getBoolean(anyInt());
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(
                anyString());
        Phone testPhone = setupConnectionServiceInApm();

        ArgumentCaptor<RadioOnStateListener.Callback> callback =
                ArgumentCaptor.forClass(RadioOnStateListener.Callback.class);
        verify(mRadioOnHelper).triggerRadioOnAndListen(callback.capture(), eq(true),
                eq(testPhone), eq(false), eq(0));

        assertFalse(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_OUT_OF_SERVICE, false));
        when(mSST.isRadioOn()).thenReturn(true);
        assertFalse(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_OUT_OF_SERVICE, false));
        when(mSatelliteController.isSatelliteEnabledOrBeingEnabled()).thenReturn(false);
        assertTrue(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_OUT_OF_SERVICE, false));

        callback.getValue().onComplete(null, true);

        try {
            doAnswer(invocation -> null).when(mContext).startActivityAsUser(any(), any());
            verify(testPhone).dial(anyString(), any(), any());
        } catch (CallStateException e) {
            // This shouldn't happen
            fail();
        }
        verify(mSatelliteSOSMessageRecommender).onEmergencyCallStarted(any(), anyBoolean());
    }

    /**
     * Test that the TelephonyConnectionService successfully placing the emergency call based on
     * CarrierRoaming mode of Satellite.
     */
    @Test
    @SmallTest
    public void testCreateOutgoingEmergencyConnection_exitingSatellite_EmergencySatellite()
            throws Exception {
        doReturn(true).when(mSatelliteController).isSatelliteEnabledOrBeingEnabled();

        // Set config_turn_off_non_emergency_nb_iot_ntn_satellite_for_emergency_call as true
        doReturn(true).when(mMockResources).getBoolean(anyInt());
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());
        doReturn(false).when(mSatelliteController).isDemoModeEnabled();

        // Satellite is not for emergency, allow EMC
        doReturn(false).when(mSatelliteController).getRequestIsEmergency();
        // Setup outgoing emergency call
        setupConnectionServiceInApm();

        // Verify emergency call go through
        assertNull(mConnection.getDisconnectCause());
    }

    @Test
    @SmallTest
    public void testCreateOutgoingEmergencyConnection_exitingSatellite_OEM() throws Exception {
        doReturn(true).when(mSatelliteController).isSatelliteEnabledOrBeingEnabled();

        // Set config_turn_off_oem_enabled_satellite_during_emergency_call as false
        doReturn(false).when(mMockResources).getBoolean(anyInt());
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());
        doReturn(false).when(mSatelliteController).isDemoModeEnabled();

        // Satellite is for emergency
        doReturn(true).when(mSatelliteController).getRequestIsEmergency();
        doReturn(1).when(mSatelliteController).getSelectedSatelliteSubId();
        SubscriptionInfoInternal info = mock(SubscriptionInfoInternal.class);
        doReturn(info).when(mSubscriptionManagerService).getSubscriptionInfoInternal(1);

        // Setup outgoing emergency call
        setupConnectionServiceInApm();

        // Verify DisconnectCause which not allows emergency call
        assertNotNull(mConnection.getDisconnectCause());
        assertEquals(android.telephony.DisconnectCause.SATELLITE_ENABLED,
                mConnection.getDisconnectCause().getTelephonyDisconnectCause());

        // OEM: config_turn_off_oem_enabled_satellite_during_emergency_call = true
        doReturn(1).when(info).getOnlyNonTerrestrialNetwork();
        doReturn(true).when(mMockResources).getBoolean(anyInt());
        // Setup outgoing emergency call
        setupConnectionServiceInApm();

        // Verify emergency call go through
        assertNull(mConnection.getDisconnectCause());
    }

    @Test
    @SmallTest
    public void testCreateOutgoingEmergencyConnection_exitingSatellite_Carrier() throws Exception {
        doReturn(true).when(mSatelliteController).isSatelliteEnabledOrBeingEnabled();

        // Set config_turn_off_oem_enabled_satellite_during_emergency_call as false
        doReturn(false).when(mMockResources).getBoolean(anyInt());
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());
        doReturn(false).when(mSatelliteController).isDemoModeEnabled();

        // Satellite is for emergency
        doReturn(true).when(mSatelliteController).getRequestIsEmergency();
        doReturn(1).when(mSatelliteController).getSelectedSatelliteSubId();
        SubscriptionInfoInternal info = mock(SubscriptionInfoInternal.class);
        doReturn(info).when(mSubscriptionManagerService).getSubscriptionInfoInternal(1);

        // Carrier: shouldTurnOffCarrierSatelliteForEmergencyCall = false
        doReturn(0).when(info).getOnlyNonTerrestrialNetwork();
        doReturn(false).when(mSatelliteController).shouldTurnOffCarrierSatelliteForEmergencyCall();
        setupConnectionServiceInApm();

        // Verify DisconnectCause which not allows emergency call
        assertNotNull(mConnection.getDisconnectCause());
        assertEquals(android.telephony.DisconnectCause.SATELLITE_ENABLED,
                mConnection.getDisconnectCause().getTelephonyDisconnectCause());

        // Carrier: shouldTurnOffCarrierSatelliteForEmergencyCall = true
        doReturn(true).when(mMockResources).getBoolean(anyInt());
        doReturn(true).when(mSatelliteController).shouldTurnOffCarrierSatelliteForEmergencyCall();
        setupConnectionServiceInApm();

        // Verify emergency call go through
        assertNull(mConnection.getDisconnectCause());
    }

    @Test
    @SmallTest
    public void testCreateOutgoingEmergencyConnection_NonEmergencySatelliteSession() {
        doReturn(true).when(mSatelliteController).isSatelliteEnabledOrBeingEnabled();

        // Set config_turn_off_non_emergency_nb_iot_ntn_satellite_for_emergency_call as false
        doReturn(false).when(mMockResources).getBoolean(anyInt());
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());
        doReturn(false).when(mSatelliteController).isDemoModeEnabled();

        // Satellite is for emergency
        doReturn(false).when(mSatelliteController).getRequestIsEmergency();

        setupConnectionServiceInApm();

        // Verify DisconnectCause which not allows emergency call
        assertNotNull(mConnection.getDisconnectCause());
        assertEquals(android.telephony.DisconnectCause.SATELLITE_ENABLED,
                mConnection.getDisconnectCause().getTelephonyDisconnectCause());
    }

    /**
     * Test that the TelephonyConnectionService successfully turns radio on before placing the
     * call when radio off because bluetooth on and wifi calling is not enabled
     */
    @Test
    @SmallTest
    public void testCreateOutgoingCall_turnOnRadio_bluetoothOn() {
        doReturn(true).when(mDeviceState).isRadioPowerDownAllowedOnBluetooth(any());
        doReturn(PhoneConstants.CELL_ON_FLAG).when(mDeviceState).getCellOnStatus(any());
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_POWER_OFF,
                false /*isEmergencyOnly*/);
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_POWER_OFF,
                false /*isEmergencyOnly*/);
        doReturn(false).when(testPhone0).isRadioOn();
        doReturn(false).when(testPhone0).isWifiCallingEnabled();
        doReturn(false).when(testPhone1).isRadioOn();
        doReturn(false).when(testPhone1).isWifiCallingEnabled();
        List<Phone> phones = new ArrayList<>(2);
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(TEST_ADDRESS)
                .build();
        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);

        verify(mRadioOnHelper).triggerRadioOnAndListen(any(), eq(false),
                eq(testPhone0), eq(false), eq(0));
    }

    /**
     * Test that the TelephonyConnectionService successfully turns radio on before placing the
     * call when phone is null, radio off because bluetooth on and wifi calling is not enabled
     */
    @Test
    @SmallTest
    public void testCreateOutgoingCall_forWearWatch_whenPhoneIsNull() {
        doReturn(-1).when(mPhoneUtilsProxy).getSubIdForPhoneAccountHandle(any());
        doReturn(true).when(mDeviceState).isRadioPowerDownAllowedOnBluetooth(any());
        doReturn(PhoneConstants.CELL_ON_FLAG).when(mDeviceState).getCellOnStatus(any());
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_POWER_OFF,
                false /*isEmergencyOnly*/);
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_POWER_OFF,
                false /*isEmergencyOnly*/);
        doReturn(false).when(testPhone0).isRadioOn();
        doReturn(false).when(testPhone0).isWifiCallingEnabled();
        doReturn(false).when(testPhone1).isRadioOn();
        doReturn(false).when(testPhone1).isWifiCallingEnabled();
        List<Phone> phones = new ArrayList<>(2);
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(TEST_ADDRESS)
                .build();
        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);

        verify(mRadioOnHelper).triggerRadioOnAndListen(any(), eq(false),
                eq(testPhone0), eq(false), eq(0));
    }

    /**
     * Test that the TelephonyConnectionService will not turns radio on before placing the
     * call when radio off because bluetooth on and wifi calling is enabled
     */
    @Test
    @SmallTest
    public void testCreateOutgoingCall_notTurnOnRadio_bluetoothOnWifiCallingEnabled() {
        doReturn(true).when(mDeviceState).isRadioPowerDownAllowedOnBluetooth(any());
        doReturn(PhoneConstants.CELL_ON_FLAG).when(mDeviceState).getCellOnStatus(any());
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_POWER_OFF,
                false /*isEmergencyOnly*/);
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_POWER_OFF,
                false /*isEmergencyOnly*/);
        doReturn(false).when(testPhone0).isRadioOn();
        doReturn(true).when(testPhone0).isWifiCallingEnabled();
        doReturn(false).when(testPhone1).isRadioOn();
        doReturn(true).when(testPhone1).isWifiCallingEnabled();
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setMockPhone(testPhone0);
        setPhonesDialConnection(testPhone0, c.getOriginalConnection());
        List<Phone> phones = new ArrayList<>(2);
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(TEST_ADDRESS)
                .build();
        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);

        verify(mRadioOnHelper, times(0)).triggerRadioOnAndListen(any(),
                eq(true), eq(testPhone0), eq(false), eq(0));
    }

    /**
     * Test that the TelephonyConnectionService does not perform a DDS switch when the carrier
     * supports control-plane fallback.
     */
    @Test
    @SmallTest
    public void testCreateOutgoingEmergencyConnection_delayDial_nocarrierconfig() {
        // Setup test to not support SUPL on the non-DDS subscription
        doReturn(true).when(mDeviceState).isSuplDdsSwitchRequiredForEmergencyCall(any());
        getTestContext().getCarrierConfig(0 /*subId*/).putStringArray(
                CarrierConfigManager.Gps.KEY_ES_SUPL_DATA_PLANE_ONLY_ROAMING_PLMN_STRING_ARRAY,
                null);
        getTestContext().getCarrierConfig(0 /*subId*/).putInt(
                CarrierConfigManager.Gps.KEY_ES_SUPL_CONTROL_PLANE_SUPPORT_INT,
                CarrierConfigManager.Gps.SUPL_EMERGENCY_MODE_TYPE_CP_FALLBACK);
        getTestContext().getCarrierConfig(0 /*subId*/).putString(
                CarrierConfigManager.Gps.KEY_ES_EXTENSION_SEC_STRING, "0");

        Phone testPhone = setupConnectionServiceForDelayDial(
                false /* isRoaming */, false /* setOperatorName */, null /* operator long name*/,
                        null /* operator short name */, null /* operator numeric name */);
        verify(mPhoneSwitcher, never()).overrideDefaultDataForEmergency(anyInt(), anyInt(), any());
    }

    /**
     * Test that the TelephonyConnectionService does not perform a DDS switch when the carrier
     * supports control-plane fallback.
     */
    @Test
    @SmallTest
    public void testCreateOutgoingEmergencyConnection_delayDial_supportsuplondds() {
        // If the non-DDS supports SUPL, don't switch data
        doReturn(false).when(mDeviceState).isSuplDdsSwitchRequiredForEmergencyCall(any());
        getTestContext().getCarrierConfig(0 /*subId*/).putStringArray(
                CarrierConfigManager.Gps.KEY_ES_SUPL_DATA_PLANE_ONLY_ROAMING_PLMN_STRING_ARRAY,
                null);
        getTestContext().getCarrierConfig(0 /*subId*/).putInt(
                CarrierConfigManager.Gps.KEY_ES_SUPL_CONTROL_PLANE_SUPPORT_INT,
                CarrierConfigManager.Gps.SUPL_EMERGENCY_MODE_TYPE_DP_ONLY);
        getTestContext().getCarrierConfig(0 /*subId*/).putString(
                CarrierConfigManager.Gps.KEY_ES_EXTENSION_SEC_STRING, "0");

        Phone testPhone = setupConnectionServiceForDelayDial(
                false /* isRoaming */, false /* setOperatorName */, null /* operator long name*/,
                         null /* operator short name */, null /* operator numeric name */);
        verify(mPhoneSwitcher, never()).overrideDefaultDataForEmergency(anyInt(), anyInt(), any());
    }

    /**
     * Test that the TelephonyConnectionService does not perform a DDS switch when the carrier does
     * not support control-plane fallback CarrierConfig while roaming.
     */
    @Test
    @SmallTest
    public void testCreateOutgoingEmergencyConnection_delayDial_roaming_nocarrierconfig() {
        // Setup test to not support SUPL on the non-DDS subscription
        doReturn(true).when(mDeviceState).isSuplDdsSwitchRequiredForEmergencyCall(any());
        getTestContext().getCarrierConfig(0 /*subId*/).putStringArray(
                CarrierConfigManager.Gps.KEY_ES_SUPL_DATA_PLANE_ONLY_ROAMING_PLMN_STRING_ARRAY,
                null);
        getTestContext().getCarrierConfig(0 /*subId*/).putInt(
                CarrierConfigManager.Gps.KEY_ES_SUPL_CONTROL_PLANE_SUPPORT_INT,
                CarrierConfigManager.Gps.SUPL_EMERGENCY_MODE_TYPE_DP_ONLY);
        getTestContext().getCarrierConfig(0 /*subId*/).putString(
                CarrierConfigManager.Gps.KEY_ES_EXTENSION_SEC_STRING, "0");

        Phone testPhone = setupConnectionServiceForDelayDial(
                true /* isRoaming */, false /* setOperatorName */, null /* operator long name*/,
                         null /* operator short name */, null /* operator numeric name */);
        verify(mPhoneSwitcher, never()).overrideDefaultDataForEmergency(anyInt(), anyInt(), any());
    }

    /**
     * Test that the TelephonyConnectionService does perform a DDS switch even though the carrier
     * supports control-plane fallback CarrierConfig and the roaming partner is configured to look
     * like a home network.
     */
    @Test
    @SmallTest
    public void testCreateOutgoingEmergencyConnection_delayDial_roamingcarrierconfig() {
        doReturn(true).when(mDeviceState).isSuplDdsSwitchRequiredForEmergencyCall(any());
        // Setup voice roaming scenario
        String testRoamingOperator = "001001";
        // Setup test to not support SUPL on the non-DDS subscription
        String[] roamingPlmns = new String[1];
        roamingPlmns[0] = testRoamingOperator;
        getTestContext().getCarrierConfig(0 /*subId*/).putStringArray(
                CarrierConfigManager.Gps.KEY_ES_SUPL_DATA_PLANE_ONLY_ROAMING_PLMN_STRING_ARRAY,
                roamingPlmns);
        getTestContext().getCarrierConfig(0 /*subId*/).putInt(
                CarrierConfigManager.Gps.KEY_ES_SUPL_CONTROL_PLANE_SUPPORT_INT,
                CarrierConfigManager.Gps.SUPL_EMERGENCY_MODE_TYPE_CP_FALLBACK);
        getTestContext().getCarrierConfig(0 /*subId*/).putString(
                CarrierConfigManager.Gps.KEY_ES_EXTENSION_SEC_STRING, "0");

        Phone testPhone = setupConnectionServiceForDelayDial(
                false /* isRoaming */, true /* setOperatorName */,
                        "TestTel" /* operator long name*/, "TestTel" /* operator short name */,
                                testRoamingOperator /* operator numeric name */);
        verify(mPhoneSwitcher).overrideDefaultDataForEmergency(eq(0) /*phoneId*/ ,
                eq(0) /*extensionTime*/, any());
    }

    /**
     * Test that the TelephonyConnectionService does perform a DDS switch even though the carrier
     * supports control-plane fallback CarrierConfig if we are roaming and the roaming partner is
     * configured to use data plane only SUPL.
     */
    @Test
    @SmallTest
    public void testCreateOutgoingEmergencyConnection_delayDial__roaming_roamingcarrierconfig() {
        // Setup test to not support SUPL on the non-DDS subscription
        doReturn(true).when(mDeviceState).isSuplDdsSwitchRequiredForEmergencyCall(any());
        // Setup voice roaming scenario
        String testRoamingOperator = "001001";
        String[] roamingPlmns = new String[1];
        roamingPlmns[0] = testRoamingOperator;
        getTestContext().getCarrierConfig(0 /*subId*/).putStringArray(
                CarrierConfigManager.Gps.KEY_ES_SUPL_DATA_PLANE_ONLY_ROAMING_PLMN_STRING_ARRAY,
                roamingPlmns);
        getTestContext().getCarrierConfig(0 /*subId*/).putInt(
                CarrierConfigManager.Gps.KEY_ES_SUPL_CONTROL_PLANE_SUPPORT_INT,
                CarrierConfigManager.Gps.SUPL_EMERGENCY_MODE_TYPE_CP_FALLBACK);
        getTestContext().getCarrierConfig(0 /*subId*/).putString(
                CarrierConfigManager.Gps.KEY_ES_EXTENSION_SEC_STRING, "0");

        Phone testPhone = setupConnectionServiceForDelayDial(
                false /* isRoaming */, true /* setOperatorName */,
                        "TestTel" /* operator long name*/, "TestTel" /* operator short name */,
                                testRoamingOperator /* operator numeric name */);
        verify(mPhoneSwitcher).overrideDefaultDataForEmergency(eq(0) /*phoneId*/ ,
                eq(0) /*extensionTime*/, any());
    }

    /**
     * Verifies for an incoming call on the same SIM that we don't set
     * {@link android.telecom.Connection#EXTRA_ANSWERING_DROPS_FG_CALL} on the incoming call extras.
     * @throws Exception
     */
    @Test
    @SmallTest
    public void testIncomingDoesntRequestDisconnect() throws Exception {
        setupForCallTest();

        mBinderStub.createConnection(PHONE_ACCOUNT_HANDLE_1, "TC@1",
                new ConnectionRequest(PHONE_ACCOUNT_HANDLE_1, Uri.parse("tel:16505551212"),
                        new Bundle()),
                true, false, null);
        waitForHandlerAction(mTestConnectionService.getHandler(), TIMEOUT_MS);
        assertEquals(1, mTestConnectionService.getAllConnections().size());

        // Make sure the extras do not indicate that it answering will disconnect another call.
        android.telecom.Connection connection = (android.telecom.Connection)
                mTestConnectionService.getAllConnections().toArray()[0];
        assertFalse(connection.getExtras() != null && connection.getExtras().containsKey(
                android.telecom.Connection.EXTRA_ANSWERING_DROPS_FG_CALL));
    }

    /**
     * Verifies where there is another call on the same sub, we don't set
     * {@link android.telecom.Connection#EXTRA_ANSWERING_DROPS_FG_CALL} on the incoming call extras.
     * @throws Exception
     */
    @Test
    @SmallTest
    public void testSecondCallSameSubWontDisconnect() throws Exception {
        // Previous test gets us into a good enough state
        testIncomingDoesntRequestDisconnect();

        when(mCall.getState()).thenReturn(Call.State.ACTIVE);
        when(mCall2.getState()).thenReturn(Call.State.WAITING);
        when(mCall2.getLatestConnection()).thenReturn(mInternalConnection2);
        when(mPhone0.getRingingCall()).thenReturn(mCall2);

        mBinderStub.createConnection(PHONE_ACCOUNT_HANDLE_1, "TC@2",
                new ConnectionRequest(PHONE_ACCOUNT_HANDLE_1, Uri.parse("tel:16505551213"),
                        new Bundle()),
                true, false, null);
        waitForHandlerAction(mTestConnectionService.getHandler(), TIMEOUT_MS);
        assertEquals(2, mTestConnectionService.getAllConnections().size());

        // None of the connections should have the extra set.
        assertEquals(0, mTestConnectionService.getAllConnections().stream()
                .filter(c -> c.getExtras() != null && c.getExtras().containsKey(
                        android.telecom.Connection.EXTRA_ANSWERING_DROPS_FG_CALL))
                .count());
    }

    /**
     * For virtual DSDA-enabled devices, verifies where there is another call on the same sub, we
     * don't set {@link android.telecom.Connection#EXTRA_ANSWERING_DROPS_FG_CALL} on the incoming
     * call extras.
     * @throws Exception
     */
    @Test
    @SmallTest
    public void testSecondCallDifferentSubWontDisconnectForDsdaDevice() throws Exception {
        // Re-uses existing test for setup, then configures device as virtual DSDA for test duration
        testIncomingDoesntRequestDisconnect();
        when(mTelephonyManagerProxy.isConcurrentCallsPossible()).thenReturn(true);

        when(mCall.getState()).thenReturn(Call.State.ACTIVE);
        when(mCall2.getState()).thenReturn(Call.State.WAITING);
        when(mCall2.getLatestConnection()).thenReturn(mInternalConnection2);
        // At this point the call is ringing on the second phone.
        when(mPhone0.getRingingCall()).thenReturn(null);
        when(mPhone1.getRingingCall()).thenReturn(mCall2);

        mBinderStub.createConnection(PHONE_ACCOUNT_HANDLE_2, "TC@2",
                new ConnectionRequest(PHONE_ACCOUNT_HANDLE_2, Uri.parse("tel:16505551213"),
                        new Bundle()),
                true, false, null);
        waitForHandlerAction(mTestConnectionService.getHandler(), TIMEOUT_MS);
        assertEquals(2, mTestConnectionService.getAllConnections().size());

        // None of the connections should have the extra set.
        assertEquals(0, mTestConnectionService.getAllConnections().stream()
                .filter(c -> c.getExtras() != null && c.getExtras().containsKey(
                        android.telecom.Connection.EXTRA_ANSWERING_DROPS_FG_CALL))
                .count());
    }

    private static final PhoneAccountHandle SUB1_HANDLE = new PhoneAccountHandle(
            new ComponentName("test", "class"), "1");
    private static final PhoneAccountHandle SUB2_HANDLE = new PhoneAccountHandle(
            new ComponentName("test", "class"), "2");

    @Test
    @SmallTest
    public void testDontDisconnectSameSub() {
        ArrayList<android.telecom.Connection> tcs = new ArrayList<>();
        SimpleTelephonyConnection tc1 = createTestConnection(SUB1_HANDLE, 0, false);
        tcs.add(tc1);
        TelephonyConnectionService.maybeDisconnectCallsOnOtherSubs(
                tcs, SUB1_HANDLE, false, mTelephonyManagerProxy);
        // Would've preferred to use mockito, but can't mock out TelephonyConnection/Connection
        // easily.
        assertFalse(tc1.wasDisconnected);
    }

    @Test
    @SmallTest
    public void testDontDisconnectEmergency() {
        ArrayList<android.telecom.Connection> tcs = new ArrayList<>();
        SimpleTelephonyConnection tc1 = createTestConnection(SUB1_HANDLE, 0, true);
        tcs.add(tc1);
        TelephonyConnectionService.maybeDisconnectCallsOnOtherSubs(
                tcs, SUB2_HANDLE, false, mTelephonyManagerProxy);
        // Other call is an emergency call, so don't disconnect it.
        assertFalse(tc1.wasDisconnected);
    }

    @Test
    @SmallTest
    public void testDontDisconnectExternal() {
        ArrayList<android.telecom.Connection> tcs = new ArrayList<>();
        SimpleTelephonyConnection tc1 = createTestConnection(SUB1_HANDLE,
                android.telecom.Connection.PROPERTY_IS_EXTERNAL_CALL, false);
        tcs.add(tc1);
        TelephonyConnectionService.maybeDisconnectCallsOnOtherSubs(
                tcs, SUB2_HANDLE, false, mTelephonyManagerProxy);
        // Other call is an external call, so don't disconnect it.
        assertFalse(tc1.wasDisconnected);
    }

    @Test
    @SmallTest
    public void testDisconnectDifferentSub() {
        ArrayList<android.telecom.Connection> tcs = new ArrayList<>();
        SimpleTelephonyConnection tc1 = createTestConnection(SUB1_HANDLE, 0, false);
        tcs.add(tc1);
        TelephonyConnectionService.maybeDisconnectCallsOnOtherSubs(
                tcs, SUB2_HANDLE, false, mTelephonyManagerProxy);
        assertTrue(tc1.wasDisconnected);
    }

    @Test
    @SmallTest
    public void testDisconnectDifferentSubTwoCalls() {
        ArrayList<android.telecom.Connection> tcs = new ArrayList<>();
        SimpleTelephonyConnection tc1 = createTestConnection(SUB1_HANDLE, 0, false);
        SimpleTelephonyConnection tc2 = createTestConnection(SUB1_HANDLE, 0, false);

        tcs.add(tc1);
        tcs.add(tc2);
        TelephonyConnectionService.maybeDisconnectCallsOnOtherSubs(
                tcs, SUB2_HANDLE, false, mTelephonyManagerProxy);
        assertTrue(tc1.wasDisconnected);
        assertTrue(tc2.wasDisconnected);
    }

    /**
     * Verifies that DSDA or virtual DSDA-enabled devices can support active non-emergency calls on
     * separate subs, when the extra EXTRA_ANSWERING_DROPS_FG_CALL is not set on the incoming call.
     */
    @Test
    @SmallTest
    public void testDontDisconnectDifferentSubForVirtualDsdaDevice() {
        when(mTelephonyManagerProxy.isConcurrentCallsPossible()).thenReturn(true);

        ArrayList<android.telecom.Connection> tcs = new ArrayList<>();
        SimpleTelephonyConnection tc1 = createTestConnection(SUB1_HANDLE, 0, false);
        tcs.add(tc1);
        TelephonyConnectionService.maybeDisconnectCallsOnOtherSubs(
                tcs, SUB2_HANDLE, false, mTelephonyManagerProxy);
        assertFalse(tc1.wasDisconnected);
    }

    /**
     * Verifies that DSDA or virtual DSDA-enabled devices will disconnect the existing call when the
     * call extra EXTRA_ANSWERING_DROPS_FG_CALL is set on the incoming call on a different sub.
     */
    @DisableFlags(Flags.FLAG_DYNAMIC_DROPS_FG_CALL_EXTRA)
    @Test
    @SmallTest
    public void testDisconnectDifferentSubForVirtualDsdaDevice_ifCallExtraSet() {
        when(mTelephonyManagerProxy.isConcurrentCallsPossible()).thenReturn(true);

        ArrayList<android.telecom.Connection> tcs = new ArrayList<>();
        SimpleTelephonyConnection tc1 = createTestConnection(SUB1_HANDLE, 0, false);
        tcs.add(tc1);
        TelephonyConnectionService.maybeDisconnectCallsOnOtherSubs(
                tcs, SUB2_HANDLE, true, mTelephonyManagerProxy);
        assertTrue(tc1.wasDisconnected);
    }

    @EnableFlags(Flags.FLAG_DYNAMIC_DROPS_FG_CALL_EXTRA)
    @Test
    @SmallTest
    public void testDontDisconnectDifferentSubForVirtualDsdaDevice_ifCallExtraSet_FlagEnabled() {
        when(mTelephonyManagerProxy.isConcurrentCallsPossible()).thenReturn(true);

        ArrayList<android.telecom.Connection> tcs = new ArrayList<>();
        SimpleTelephonyConnection tc1 = createTestConnection(SUB1_HANDLE, 0, false);
        tcs.add(tc1);
        TelephonyConnectionService.maybeDisconnectCallsOnOtherSubs(
                tcs, SUB2_HANDLE, true, mTelephonyManagerProxy);
        assertFalse(tc1.wasDisconnected);
    }

    // For 'Virtual DSDA' devices, if there is an existing call on sub1, an outgoing call on sub2
    // will place the sub1 call on hold.
    @Test
    @SmallTest
    public void testOutgoingCallOnOtherSubPutsFirstCallOnHoldForVirtualDsdaDevice()
            throws Exception {
        setupForCallTest();
        when(mTelephonyManagerProxy.isConcurrentCallsPossible()).thenReturn(true);
        doNothing().when(mContext).startActivityAsUser(any(), any());

        mBinderStub.createConnection(PHONE_ACCOUNT_HANDLE_1, "TC@1",
                new ConnectionRequest(PHONE_ACCOUNT_HANDLE_1, Uri.parse("tel:16505551212"),
                        new Bundle()),
                true, false, null);
        waitForHandlerAction(mTestConnectionService.getHandler(), TIMEOUT_MS);
        assertEquals(1, mTestConnectionService.getAllConnections().size());

        TelephonyConnection connection1 = (TelephonyConnection)
                mTestConnectionService.getAllConnections().toArray()[0];

        TelephonyConnection connection2 = (TelephonyConnection) mTestConnectionService
                .onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_2,
                        createConnectionRequest(PHONE_ACCOUNT_HANDLE_2, "1234", "TC@2"));
        assertNotNull("test connection was not set up correctly.", connection2);

        // Simulates that connection1 is placed on HOLD.
        connection1.setTelephonyConnectionOnHold();

        verify(mPhone1).dial(anyString(), any(), any());
        assertEquals(connection1.getState(), android.telecom.Connection.STATE_HOLDING);
    }

    // For 'Virtual DSDA' devices, if the carrier config 'KEY_ALLOW_HOLD_CALL_DURING_EMERGENCY_BOOL'
    // is not configured, or set to true, an outgoing emergency call will place the existing call on
    // a different sub on hold.
    @Test
    @SmallTest
    public void testEmergencyCallOnOtherSubPutsFirstCallOnHoldForVirtualDsdaDevice()
            throws Exception {
        setupForCallTest();
        when(mTelephonyManagerProxy.isConcurrentCallsPossible()).thenReturn(true);
        doNothing().when(mContext).startActivityAsUser(any(), any());

        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());
        mBinderStub.createConnection(PHONE_ACCOUNT_HANDLE_1, "TC@1",
                new ConnectionRequest(PHONE_ACCOUNT_HANDLE_1, Uri.parse("tel:16505551212"),
                        new Bundle()),
                true, false, null);
        waitForHandlerAction(mTestConnectionService.getHandler(), TIMEOUT_MS);
        assertEquals(1, mTestConnectionService.getAllConnections().size());

        TelephonyConnection connection1 = (TelephonyConnection)
                mTestConnectionService.getAllConnections().toArray()[0];

        // Simulates an outgoing emergency call.
        TelephonyConnection connection2 = (TelephonyConnection) mTestConnectionService
                .onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_2,
                        createConnectionRequest(PHONE_ACCOUNT_HANDLE_2,
                                TEST_EMERGENCY_NUMBER, "TC@2"));
        assertNotNull("test connection was not set up correctly.", connection2);

        // Simulates that connection1 is placed on HOLD.
        connection1.setTelephonyConnectionOnHold();

        verify(mPhone1).dial(anyString(), any(), any());
        assertEquals(connection1.getState(), android.telecom.Connection.STATE_HOLDING);
    }

    // For 'Virtual DSDA' devices If the carrier config 'KEY_ALLOW_HOLD_CALL_DURING_EMERGENCY_BOOL'
    // is explicitly configured false, an outgoing emergency call will disconnect all existing
    // calls, across subscriptions.
    @Test
    @SmallTest
    public void testEmergencyCallOnOtherSubDisconnectsExistingCallForVirtualDsdaDevice()
            throws Exception {
        setupForCallTest();
        when(mTelephonyManagerProxy.isConcurrentCallsPossible()).thenReturn(true);
        doNothing().when(mContext).startActivityAsUser(any(), any());

        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());
        getTestContext().getCarrierConfig(0 /*subId*/).putBoolean(
                CarrierConfigManager.KEY_ALLOW_HOLD_CALL_DURING_EMERGENCY_BOOL, false);

        mBinderStub.createConnection(PHONE_ACCOUNT_HANDLE_1, "TC@1",
                new ConnectionRequest(PHONE_ACCOUNT_HANDLE_1, Uri.parse("tel:16505551212"),
                        new Bundle()),
                true, false, null);
        waitForHandlerAction(mTestConnectionService.getHandler(), TIMEOUT_MS);
        assertEquals(1, mTestConnectionService.getAllConnections().size());

        TelephonyConnection connection1 = (TelephonyConnection)
                mTestConnectionService.getAllConnections().toArray()[0];

        // Simulates an outgoing emergency call.
        TelephonyConnection connection2 = (TelephonyConnection) mTestConnectionService
                .onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_2,
                        createConnectionRequest(PHONE_ACCOUNT_HANDLE_2,
                                TEST_EMERGENCY_NUMBER, "TC@2"));
        assertNotNull("test connection was not set up correctly.", connection2);

        verify(mPhone1).dial(anyString(), any(), any());
        assertEquals(connection1.getState(), android.telecom.Connection.STATE_DISCONNECTED);
    }

    /**
     * For DSDA devices, verifies that calls on other subs are disconnected based on the passed in
     * phone account
     */
    @Test
    @SmallTest
    public void testDisconnectCallsOnOtherSubs() throws Exception {
        setupForCallTest();
        when(mTelephonyManagerProxy.isConcurrentCallsPossible()).thenReturn(true);
        doNothing().when(mContext).startActivityAsUser(any(), any());

        mBinderStub.createConnection(PHONE_ACCOUNT_HANDLE_1, "TC@1",
                new ConnectionRequest(PHONE_ACCOUNT_HANDLE_1, Uri.parse("tel:16505551212"),
                        new Bundle()),
                true, false, null);
        waitForHandlerAction(mTestConnectionService.getHandler(), TIMEOUT_MS);
        assertEquals(1, mTestConnectionService.getAllConnections().size());

        TelephonyConnection cn = (TelephonyConnection)
                mTestConnectionService.getAllConnections().toArray()[0];
        cn.setActive();

        List<Conferenceable> conferenceables = mTestConnectionService
                .disconnectAllConferenceablesOnOtherSubs(PHONE_ACCOUNT_HANDLE_2);
        assertFalse(conferenceables.isEmpty());
        assertEquals(conferenceables.getFirst(), cn);
        assertEquals(cn.getState(), android.telecom.Connection.STATE_DISCONNECTED);
    }

    /**
     * Verifies that TelephonyManager is used to determine whether a connection is Emergency when
     * creating an outgoing connection.
     */
    @Test
    @SmallTest
    public void testIsEmergencyDeterminedByTelephonyManager() {
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(TEST_ADDRESS)
                .build();
        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);

        verify(mTelephonyManagerProxy)
                .isCurrentEmergencyNumber(TEST_ADDRESS.getSchemeSpecificPart());
    }

    @Test
    public void testDomainSelectionCs() throws Exception {
        setupForCallTest();

        int selectedDomain = DOMAIN_CS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(true));
        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mSatelliteSOSMessageRecommender, times(2)).onEmergencyCallStarted(any(),
                anyBoolean());
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());

        android.telecom.Connection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertEquals(TELECOM_CALL_ID1, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(selectedDomain,
                dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
    }

    @Test
    public void testDomainSelectionPs() throws Exception {
        setupForCallTest();

        int selectedDomain = DOMAIN_PS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(true));
        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mSatelliteSOSMessageRecommender, times(2)).onEmergencyCallStarted(any(),
                anyBoolean());
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());

        android.telecom.Connection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertEquals(TELECOM_CALL_ID1, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(selectedDomain,
                dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
    }

    @Test
    public void testDomainSelectionCsForTty() throws Exception {
        setupForCallTest();

        ImsManager imsManager = Mockito.mock(ImsManager.class);
        doReturn(false).when(imsManager).isNonTtyOrTtyOnVolteEnabled();

        int selectedDomain = DOMAIN_PS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(true));
        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mSatelliteSOSMessageRecommender, times(2)).onEmergencyCallStarted(any(),
                anyBoolean());
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());

        android.telecom.Connection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertEquals(TELECOM_CALL_ID1, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(selectedDomain,
                dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
    }

    @Test
    public void testDomainSelectionRedialCs() throws Exception {
        setupForCallTest();

        int preciseDisconnectCause = com.android.internal.telephony.CallFailCause.ERROR_UNSPECIFIED;
        int disconnectCause = android.telephony.DisconnectCause.ERROR_UNSPECIFIED;
        int selectedDomain = DOMAIN_CS;

        TestTelephonyConnection c = setupForReDialForDomainSelection(
                mPhone0, selectedDomain, preciseDisconnectCause, disconnectCause, true);

        assertTrue(mTestConnectionService.maybeReselectDomain(c, null, true,
                android.telephony.DisconnectCause.NOT_VALID));
        verify(mEmergencyCallDomainSelectionConnection).reselectDomain(any());
        verify(mEmergencyCallDomainSelectionConnection).setDisconnectCause(
                eq(disconnectCause), eq(preciseDisconnectCause), any());

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        doReturn(mInternalConnection).when(mPhone0).dial(anyString(), any(), any());

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(selectedDomain,
                dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
    }

    @Test
    public void testDomainSelectionRedialPs() throws Exception {
        setupForCallTest();

        int preciseDisconnectCause = com.android.internal.telephony.CallFailCause.ERROR_UNSPECIFIED;
        int disconnectCause = android.telephony.DisconnectCause.ERROR_UNSPECIFIED;
        int selectedDomain = DOMAIN_PS;

        TestTelephonyConnection c = setupForReDialForDomainSelection(
                mPhone0, selectedDomain, preciseDisconnectCause, disconnectCause, true);

        assertTrue(mTestConnectionService.maybeReselectDomain(c, null, false,
                android.telephony.DisconnectCause.ICC_ERROR));
        verify(mEmergencyCallDomainSelectionConnection).reselectDomain(any());
        verify(mEmergencyCallDomainSelectionConnection).setDisconnectCause(
                eq(android.telephony.DisconnectCause.ICC_ERROR),
                eq(com.android.internal.telephony.CallFailCause.NOT_VALID),
                any());

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        doReturn(mInternalConnection).when(mPhone0).dial(anyString(), any(), any());

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(selectedDomain,
                dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
    }

    @Test
    public void testDomainSelectionRedialFailedWithException() throws Exception {
        setupForCallTest();

        int preciseDisconnectCause = com.android.internal.telephony.CallFailCause.ERROR_UNSPECIFIED;
        int disconnectCause = android.telephony.DisconnectCause.ERROR_UNSPECIFIED;
        int selectedDomain = DOMAIN_CS;

        TestTelephonyConnection c = setupForReDialForDomainSelection(
                mPhone0, selectedDomain, preciseDisconnectCause, disconnectCause, true);

        CallStateException cse = new CallStateException(CallStateException.ERROR_CALLING_DISABLED,
                "Calling disabled via ro.telephony.disable-call property");
        doThrow(cse).when(mPhone0).dial(anyString(), any(), any());

        assertTrue(mTestConnectionService.maybeReselectDomain(c, null, true,
                android.telephony.DisconnectCause.NOT_VALID));
        verify(mEmergencyCallDomainSelectionConnection).reselectDomain(any());
        verify(mEmergencyCallDomainSelectionConnection).cancelSelection();
        verify(mEmergencyStateTracker).endCall(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_EMERGENCY_EXIT_MULTI_CALL)
    public void testUnmanagedEmergencyCallDisconnectTriggersEndCall() throws Exception {
        setupForCallTest();

        int preciseDisconnectCause = com.android.internal.telephony.CallFailCause.ERROR_UNSPECIFIED;
        int disconnectCause = android.telephony.DisconnectCause.ERROR_UNSPECIFIED;
        int selectedDomain = DOMAIN_CS;

        TestTelephonyConnection c = setupForReDialForDomainSelection(
                mPhone0, selectedDomain, preciseDisconnectCause, disconnectCause, true);

        // Invalidate the managed emergency connection.
        mTestConnectionService.setEmergencyConnection(null);
        doReturn(true).when(mFeatureFlags).enforceEmergencyExitMultiCall();
        doReturn(true).when(mEmergencyStateTracker).hasActiveCall(eq(c));

        assertFalse(mTestConnectionService.maybeReselectDomain(c, null, true,
                android.telephony.DisconnectCause.NOT_VALID));
        verify(mEmergencyStateTracker).endCall(eq(c));
    }

    @Test
    public void testDomainSelectionRejectIncoming() throws Exception {
        setupForCallTest();

        int selectedDomain = DOMAIN_CS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);

        doReturn(mInternalConnection2).when(mCall).getLatestConnection();
        doReturn(Call.State.INCOMING).when(mCall).getState();
        doReturn(mCall).when(mPhone0).getRingingCall();

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(true));
        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());

        android.telecom.Connection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertEquals(TELECOM_CALL_ID1, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);

        ArgumentCaptor<Connection.Listener> listenerCaptor =
                ArgumentCaptor.forClass(Connection.Listener.class);

        verify(mInternalConnection2).addListener(listenerCaptor.capture());
        verify(mCall).hangup();
        verify(mPhone0, never()).dial(anyString(), any(), any());

        Connection.Listener listener = listenerCaptor.getValue();

        assertNotNull(listener);

        listener.onDisconnect(0);

        verify(mSatelliteSOSMessageRecommender, times(2)).onEmergencyCallStarted(any(),
                anyBoolean());

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());

        DialArgs dialArgs = argsCaptor.getValue();

        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(selectedDomain,
                dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
    }

    @Test
    public void testDomainSelectionRedialRejectIncoming() throws Exception {
        setupForCallTest();

        int preciseDisconnectCause = com.android.internal.telephony.CallFailCause.ERROR_UNSPECIFIED;
        int disconnectCause = android.telephony.DisconnectCause.ERROR_UNSPECIFIED;
        int selectedDomain = DOMAIN_CS;

        TestTelephonyConnection c = setupForReDialForDomainSelection(
                mPhone0, selectedDomain, preciseDisconnectCause, disconnectCause, true);

        doReturn(mInternalConnection2).when(mCall).getLatestConnection();
        doReturn(Call.State.DISCONNECTING).when(mCall).getState();
        doReturn(mCall).when(mPhone0).getRingingCall();

        assertTrue(mTestConnectionService.maybeReselectDomain(c, null, true,
                android.telephony.DisconnectCause.NOT_VALID));
        verify(mEmergencyCallDomainSelectionConnection).reselectDomain(any());

        ArgumentCaptor<Connection.Listener> listenerCaptor =
                ArgumentCaptor.forClass(Connection.Listener.class);

        verify(mInternalConnection2).addListener(listenerCaptor.capture());
        verify(mCall).hangup();
        verify(mPhone0, never()).dial(anyString(), any(), any());

        Connection.Listener listener = listenerCaptor.getValue();

        assertNotNull(listener);

        listener.onDisconnect(0);

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(selectedDomain,
                dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
    }

    @Test
    public void testDomainSelectionNormalRoutingEmergencyNumber() throws Exception {
        setupForCallTest();
        int selectedDomain = DOMAIN_PS;
        EmergencyNumber emergencyNumber = new EmergencyNumber(TEST_EMERGENCY_NUMBER, "", "",
                EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_UNSPECIFIED,
                Collections.emptyList(),
                EmergencyNumber.EMERGENCY_NUMBER_SOURCE_DATABASE,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL);

        setupForDialForDomainSelection(mPhone0, selectedDomain, false);
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());
        doReturn(emergencyNumber).when(mEmergencyNumberTracker).getEmergencyNumber(anyString());
        doReturn(Arrays.asList(emergencyNumber)).when(mEmergencyNumberTracker).getEmergencyNumbers(
                anyString());

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        ArgumentCaptor<TelephonyConnection> connectionCaptor =
                ArgumentCaptor.forClass(TelephonyConnection.class);
        ArgumentCaptor<Consumer<Boolean>> consumerCaptor = ArgumentCaptor
                .forClass(Consumer.class);

        verify(mEmergencyStateTracker).startNormalRoutingEmergencyCall(eq(mPhone0),
                connectionCaptor.capture(), consumerCaptor.capture());

        TelephonyConnection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertNotNull(mTestConnectionService.getNormalRoutingEmergencyConnection());
        assertEquals(mTestConnectionService.getNormalRoutingEmergencyConnection(), tc);

        verify(mDomainSelectionResolver, never())
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(false));
        verify(mNormalCallDomainSelectionConnection, never()).createNormalConnection(any(), any());

        Consumer<Boolean> consumer = consumerCaptor.getValue();

        assertNotNull(consumer);

        consumer.accept(true);

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(false));
        verify(mNormalCallDomainSelectionConnection).createNormalConnection(any(), any());
        verify(mSatelliteSOSMessageRecommender).onEmergencyCallStarted(any(), anyBoolean());

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(
                selectedDomain, dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
    }

    @Test
    public void testDomainSelectionNormalRoutingEmergencyNumberAndDiscarded() throws Exception {
        setupForCallTest();
        int selectedDomain = DOMAIN_PS;

        EmergencyNumber emergencyNumber = new EmergencyNumber(TEST_EMERGENCY_NUMBER, "", "",
                EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_UNSPECIFIED,
                Collections.emptyList(),
                EmergencyNumber.EMERGENCY_NUMBER_SOURCE_DATABASE,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL);

        setupForDialForDomainSelection(mPhone0, selectedDomain, false);
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());
        doReturn(emergencyNumber).when(mEmergencyNumberTracker).getEmergencyNumber(anyString());
        doReturn(Arrays.asList(emergencyNumber)).when(mEmergencyNumberTracker).getEmergencyNumbers(
                anyString());

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        ArgumentCaptor<TelephonyConnection> connectionCaptor =
                ArgumentCaptor.forClass(TelephonyConnection.class);
        ArgumentCaptor<Consumer<Boolean>> consumerCaptor = ArgumentCaptor
                .forClass(Consumer.class);

        verify(mEmergencyStateTracker).startNormalRoutingEmergencyCall(eq(mPhone0),
                connectionCaptor.capture(), consumerCaptor.capture());

        TelephonyConnection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertNotNull(mTestConnectionService.getNormalRoutingEmergencyConnection());
        assertEquals(mTestConnectionService.getNormalRoutingEmergencyConnection(), tc);

        verify(mDomainSelectionResolver, never())
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(false));
        verify(mNormalCallDomainSelectionConnection, never()).createNormalConnection(any(), any());

        Consumer<Boolean> consumer = consumerCaptor.getValue();

        assertNotNull(consumer);

        // Discard dialing
        tc.hangup(android.telephony.DisconnectCause.LOCAL);

        consumer.accept(true);

        verify(mDomainSelectionResolver, never())
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(false));
        verify(mNormalCallDomainSelectionConnection, never()).createNormalConnection(any(), any());
    }

    @Test
    public void testDomainSelectionDialedSimEmergencyNumberOnlyFalse() throws Exception {
        setupForCallTest();

        int selectedDomain = DOMAIN_PS;

        EmergencyNumber emergencyNumber = new EmergencyNumber(TEST_EMERGENCY_NUMBER, "", "",
                EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_UNSPECIFIED,
                Collections.emptyList(),
                EmergencyNumber.EMERGENCY_NUMBER_SOURCE_DATABASE,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY);

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);
        doReturn(emergencyNumber).when(mEmergencyNumberTracker).getEmergencyNumber(anyString());
        doReturn(Arrays.asList(emergencyNumber)).when(mEmergencyNumberTracker).getEmergencyNumbers(
                anyString());
        doReturn(false).when(mEmergencyNumberTracker).isEmergencyNumber(anyString());
        getTestContext().getCarrierConfig(0 /*subId*/).putBoolean(
                CarrierConfigManager.KEY_USE_ONLY_DIALED_SIM_ECC_LIST_BOOL, false);

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(true));
        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mSatelliteSOSMessageRecommender, times(2)).onEmergencyCallStarted(any(),
                anyBoolean());
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());

        android.telecom.Connection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertEquals(TELECOM_CALL_ID1, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(selectedDomain,
                dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
    }

    @Test
    public void testDomainSelectionDialedSimEmergencyNumberOnlyTrue() throws Exception {
        setupForCallTest();
        int selectedDomain = DOMAIN_PS;

        EmergencyNumber emergencyNumber = new EmergencyNumber(TEST_EMERGENCY_NUMBER, "", "",
                EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_UNSPECIFIED,
                Collections.emptyList(),
                EmergencyNumber.EMERGENCY_NUMBER_SOURCE_DATABASE,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY);

        setupForDialForDomainSelection(mPhone0, selectedDomain, false);
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());
        doReturn(emergencyNumber).when(mEmergencyNumberTracker).getEmergencyNumber(anyString());
        doReturn(Arrays.asList(emergencyNumber)).when(mEmergencyNumberTracker).getEmergencyNumbers(
                anyString());
        doReturn(false).when(mEmergencyNumberTracker).isEmergencyNumber(anyString());
        getTestContext().getCarrierConfig(0 /*subId*/).putBoolean(
                CarrierConfigManager.KEY_USE_ONLY_DIALED_SIM_ECC_LIST_BOOL, true);

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        ArgumentCaptor<TelephonyConnection> connectionCaptor =
                ArgumentCaptor.forClass(TelephonyConnection.class);
        ArgumentCaptor<Consumer<Boolean>> consumerCaptor = ArgumentCaptor
                .forClass(Consumer.class);

        verify(mEmergencyStateTracker).startNormalRoutingEmergencyCall(eq(mPhone0),
                connectionCaptor.capture(), consumerCaptor.capture());

        TelephonyConnection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertNotNull(mTestConnectionService.getNormalRoutingEmergencyConnection());
        assertEquals(mTestConnectionService.getNormalRoutingEmergencyConnection(), tc);

        verify(mDomainSelectionResolver, never())
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(false));
        verify(mNormalCallDomainSelectionConnection, never()).createNormalConnection(any(), any());

        Consumer<Boolean> consumer = consumerCaptor.getValue();

        assertNotNull(consumer);

        consumer.accept(true);

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(false));
        verify(mNormalCallDomainSelectionConnection).createNormalConnection(any(), any());
        verify(mSatelliteSOSMessageRecommender).onEmergencyCallStarted(any(), anyBoolean());

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(
                selectedDomain, dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
    }

    @Test
    public void testDomainSelectionNormalRoutingEmergencyNumber_exitingApm_InService()
            throws Exception {
        when(mDeviceState.isAirplaneModeOn(any())).thenReturn(true);
        Phone testPhone = setupConnectionServiceInApmForDomainSelection(true);

        ArgumentCaptor<RadioOnStateListener.Callback> callback =
                ArgumentCaptor.forClass(RadioOnStateListener.Callback.class);
        verify(mRadioOnHelper).triggerRadioOnAndListen(callback.capture(), eq(true),
                eq(testPhone), eq(false), eq(TIMEOUT_TO_DYNAMIC_ROUTING_MS));

        ServiceState ss = new ServiceState();
        ss.setState(ServiceState.STATE_OUT_OF_SERVICE);
        when(testPhone.getServiceState()).thenReturn(ss);
        when(mSST.getServiceState()).thenReturn(ss);

        assertFalse(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_OUT_OF_SERVICE, false));

        when(mSST.isRadioOn()).thenReturn(true);

        assertFalse(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_OUT_OF_SERVICE, false));

        Phone otherPhone = makeTestPhone(1, ServiceState.STATE_OUT_OF_SERVICE, false);
        when(otherPhone.getServiceState()).thenReturn(ss);

        // Radio on is OK for other phone
        assertTrue(callback.getValue()
                .isOkToCall(otherPhone, ServiceState.STATE_OUT_OF_SERVICE, false));

        ss.setState(ServiceState.STATE_IN_SERVICE);

        assertTrue(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_IN_SERVICE, false));

        mConnection.setDisconnected(null);
    }

    @Test
    public void testDomainSelectionNormalRoutingEmergencyNumber_exitingApm_Timeout()
            throws Exception {
        when(mDeviceState.isAirplaneModeOn(any())).thenReturn(true);
        Phone testPhone = setupConnectionServiceInApmForDomainSelection(true);
        ArgumentCaptor<RadioOnStateListener.Callback> callback =
                ArgumentCaptor.forClass(RadioOnStateListener.Callback.class);
        verify(mRadioOnHelper).triggerRadioOnAndListen(callback.capture(), eq(true),
                eq(testPhone), eq(false), eq(TIMEOUT_TO_DYNAMIC_ROUTING_MS));

        ServiceState ss = new ServiceState();
        ss.setState(ServiceState.STATE_OUT_OF_SERVICE);
        when(testPhone.getServiceState()).thenReturn(ss);
        when(mSST.getServiceState()).thenReturn(ss);
        when(mSST.isRadioOn()).thenReturn(true);

        assertFalse(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_OUT_OF_SERVICE, false));
        assertTrue(callback.getValue()
                .onTimeout(testPhone, ServiceState.STATE_OUT_OF_SERVICE, false));

        mConnection.setDisconnected(null);
    }

    @Test
    public void testDomainSelectionNormalRoutingEmergencyNumber_exitingApm_CombinedAttach()
            throws Exception {
        when(mDeviceState.isAirplaneModeOn(any())).thenReturn(true);
        Phone testPhone = setupConnectionServiceInApmForDomainSelection(true);

        ArgumentCaptor<RadioOnStateListener.Callback> callback =
                ArgumentCaptor.forClass(RadioOnStateListener.Callback.class);
        verify(mRadioOnHelper).triggerRadioOnAndListen(callback.capture(), eq(true),
                eq(testPhone), eq(false), eq(TIMEOUT_TO_DYNAMIC_ROUTING_MS));

        ServiceState ss = new ServiceState();
        ss.setState(ServiceState.STATE_IN_SERVICE);
        when(testPhone.getServiceState()).thenReturn(ss);
        when(mSST.getServiceState()).thenReturn(ss);
        when(mSST.isRadioOn()).thenReturn(true);

        DataSpecificRegistrationInfo dsri = new DataSpecificRegistrationInfo.Builder(3)
                .setLteAttachResultType(DataSpecificRegistrationInfo.LTE_ATTACH_TYPE_COMBINED)
                .build();

        NetworkRegistrationInfo nri = new NetworkRegistrationInfo.Builder()
                .setTransportType(AccessNetworkConstants.TRANSPORT_TYPE_WWAN)
                .setDomain(NetworkRegistrationInfo.DOMAIN_PS)
                .setAccessNetworkTechnology(TelephonyManager.NETWORK_TYPE_LTE)
                .setRegistrationState(NetworkRegistrationInfo.REGISTRATION_STATE_HOME)
                .setDataSpecificInfo(dsri)
                .build();
        ss.addNetworkRegistrationInfo(nri);

        assertTrue(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_IN_SERVICE, false));

        mConnection.setDisconnected(null);
    }

    @Test
    public void testDomainSelectionNormalRoutingEmergencyNumber_exitingApm_PsOnly()
            throws Exception {
        when(mDeviceState.isAirplaneModeOn(any())).thenReturn(true);
        Phone testPhone = setupConnectionServiceInApmForDomainSelection(true);

        ArgumentCaptor<RadioOnStateListener.Callback> callback =
                ArgumentCaptor.forClass(RadioOnStateListener.Callback.class);
        verify(mRadioOnHelper).triggerRadioOnAndListen(callback.capture(), eq(true),
                eq(testPhone), eq(false), eq(TIMEOUT_TO_DYNAMIC_ROUTING_MS));

        ServiceState ss = new ServiceState();
        ss.setState(ServiceState.STATE_IN_SERVICE);
        when(testPhone.getServiceState()).thenReturn(ss);
        when(mSST.getServiceState()).thenReturn(ss);
        when(mSST.isRadioOn()).thenReturn(true);

        DataSpecificRegistrationInfo dsri = new DataSpecificRegistrationInfo.Builder(3)
                .build();

        NetworkRegistrationInfo nri = new NetworkRegistrationInfo.Builder()
                .setTransportType(AccessNetworkConstants.TRANSPORT_TYPE_WWAN)
                .setDomain(NetworkRegistrationInfo.DOMAIN_PS)
                .setAccessNetworkTechnology(TelephonyManager.NETWORK_TYPE_LTE)
                .setRegistrationState(NetworkRegistrationInfo.REGISTRATION_STATE_HOME)
                .setDataSpecificInfo(dsri)
                .build();
        ss.addNetworkRegistrationInfo(nri);

        assertFalse(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_IN_SERVICE, false));
        assertTrue(callback.getValue()
                .onTimeout(testPhone, ServiceState.STATE_IN_SERVICE, false));

        mConnection.setDisconnected(null);
    }

    @Test
    public void testDomainSelectionNormalRoutingEmergencyNumber_exitingApm_PsOnly_ImsRegistered()
            throws Exception {
        when(mDeviceState.isAirplaneModeOn(any())).thenReturn(true);
        Phone testPhone = setupConnectionServiceInApmForDomainSelection(true);

        ArgumentCaptor<RadioOnStateListener.Callback> callback =
                ArgumentCaptor.forClass(RadioOnStateListener.Callback.class);
        verify(mRadioOnHelper).triggerRadioOnAndListen(callback.capture(), eq(true),
                eq(testPhone), eq(false), eq(TIMEOUT_TO_DYNAMIC_ROUTING_MS));

        ServiceState ss = new ServiceState();
        ss.setState(ServiceState.STATE_IN_SERVICE);
        when(testPhone.getServiceState()).thenReturn(ss);
        when(mSST.getServiceState()).thenReturn(ss);
        when(mSST.isRadioOn()).thenReturn(true);

        DataSpecificRegistrationInfo dsri = new DataSpecificRegistrationInfo.Builder(3)
                .build();

        NetworkRegistrationInfo nri = new NetworkRegistrationInfo.Builder()
                .setTransportType(AccessNetworkConstants.TRANSPORT_TYPE_WWAN)
                .setDomain(NetworkRegistrationInfo.DOMAIN_PS)
                .setAccessNetworkTechnology(TelephonyManager.NETWORK_TYPE_LTE)
                .setRegistrationState(NetworkRegistrationInfo.REGISTRATION_STATE_HOME)
                .setDataSpecificInfo(dsri)
                .build();
        ss.addNetworkRegistrationInfo(nri);

        assertFalse(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_IN_SERVICE, false));
        assertTrue(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_IN_SERVICE, true));

        mConnection.setDisconnected(null);
    }

    @Test
    public void testDomainSelectionNormalRoutingEmergencyNumber_exitingApm_DiscardDialing()
            throws Exception {
        when(mDeviceState.isAirplaneModeOn(any())).thenReturn(true);
        Phone testPhone = setupConnectionServiceInApmForDomainSelection(true);

        ArgumentCaptor<RadioOnStateListener.Callback> callback =
                ArgumentCaptor.forClass(RadioOnStateListener.Callback.class);
        verify(mRadioOnHelper).triggerRadioOnAndListen(callback.capture(), eq(true),
                eq(testPhone), eq(false), eq(TIMEOUT_TO_DYNAMIC_ROUTING_MS));

        mConnection.setDisconnected(null);

        assertTrue(callback.getValue()
                .isOkToCall(testPhone, ServiceState.STATE_POWER_OFF, false));
    }

    @Test
    public void testDomainSelectionNormalToEmergencyCs() throws Exception {
        setupForCallTest();

        int preciseDisconnectCause = com.android.internal.telephony.CallFailCause.ERROR_UNSPECIFIED;
        int disconnectCause = android.telephony.DisconnectCause.ERROR_UNSPECIFIED;
        int eccCategory = EMERGENCY_SERVICE_CATEGORY_POLICE;
        int selectedDomain = DOMAIN_CS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);
        doReturn(mPhone0).when(mImsPhone).getDefaultPhone();
        doReturn(mInternalConnection).when(mPhone0).dial(anyString(), any(), any());

        TestTelephonyConnection c = setupForReDialForDomainSelection(
                mImsPhone, selectedDomain, preciseDisconnectCause, disconnectCause, false);
        c.setEmergencyServiceCategory(eccCategory);
        c.setAddress(TEST_ADDRESS, TelecomManager.PRESENTATION_ALLOWED);

        ImsReasonInfo reasonInfo = new ImsReasonInfo(CODE_SIP_ALTERNATE_EMERGENCY_CALL, 0, null);
        assertTrue(mTestConnectionService.maybeReselectDomain(c, reasonInfo, true,
                android.telephony.DisconnectCause.NOT_VALID));

        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(true));
        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mSatelliteSOSMessageRecommender).onEmergencyCallStarted(any(), anyBoolean());
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());

        android.telecom.Connection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertEquals(TELECOM_CALL_ID1, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(selectedDomain,
                dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
        assertTrue(dialArgs.isEmergency);
        assertEquals(eccCategory, dialArgs.eccCategory);
        assertEquals(PhoneConstants.EMERGENCY_ROUTING_UPDATE_CAUSE_ALTERNATE_SERVICE,
                dialArgs.intentExtras.getInt(
                        PhoneConstants.EXTRA_EMERGENCY_ROUTING_UPDATE_CAUSE,
                        PhoneConstants.EMERGENCY_ROUTING_UPDATE_CAUSE_UNSPECIFIED));
    }

    @Test
    public void testDomainSelectionNormalToEmergencyPs() throws Exception {
        setupForCallTest();

        int preciseDisconnectCause = com.android.internal.telephony.CallFailCause.ERROR_UNSPECIFIED;
        int disconnectCause = android.telephony.DisconnectCause.ERROR_UNSPECIFIED;
        int eccCategory = EMERGENCY_SERVICE_CATEGORY_POLICE;
        int selectedDomain = DOMAIN_PS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);
        doReturn(mPhone0).when(mImsPhone).getDefaultPhone();
        doReturn(mInternalConnection).when(mPhone0).dial(anyString(), any(), any());

        TestTelephonyConnection c = setupForReDialForDomainSelection(
                mImsPhone, selectedDomain, preciseDisconnectCause, disconnectCause, false);
        c.setEmergencyServiceCategory(eccCategory);
        c.setAddress(TEST_ADDRESS, TelecomManager.PRESENTATION_ALLOWED);

        ImsReasonInfo reasonInfo = new ImsReasonInfo(CODE_SIP_ALTERNATE_EMERGENCY_CALL, 0, null);
        assertTrue(mTestConnectionService.maybeReselectDomain(c, reasonInfo, true,
                android.telephony.DisconnectCause.NOT_VALID));

        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(true));
        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mSatelliteSOSMessageRecommender).onEmergencyCallStarted(any(), anyBoolean());
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());

        android.telecom.Connection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertEquals(TELECOM_CALL_ID1, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(selectedDomain,
                dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
        assertTrue(dialArgs.isEmergency);
        assertEquals(eccCategory, dialArgs.eccCategory);
        assertEquals(PhoneConstants.EMERGENCY_ROUTING_UPDATE_CAUSE_ALTERNATE_SERVICE,
                dialArgs.intentExtras.getInt(
                        PhoneConstants.EXTRA_EMERGENCY_ROUTING_UPDATE_CAUSE,
                        PhoneConstants.EMERGENCY_ROUTING_UPDATE_CAUSE_UNSPECIFIED));
    }

    @Test
    public void testDomainSelectionUpdateEmergencyCallRoutingWithSourceModification()
            throws Exception {
        setupForCallTest();

        int preciseDisconnectCause = com.android.internal.telephony.CallFailCause.ERROR_UNSPECIFIED;
        int disconnectCause = android.telephony.DisconnectCause.ERROR_UNSPECIFIED;
        int eccCategory = EMERGENCY_SERVICE_CATEGORY_POLICE;
        int selectedDomain = DOMAIN_PS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);
        doReturn(mPhone0).when(mImsPhone).getDefaultPhone();
        doReturn(mInternalConnection).when(mPhone0).dial(anyString(), any(), any());

        TestTelephonyConnection c = setupForReDialForDomainSelection(
                mImsPhone, selectedDomain, preciseDisconnectCause, disconnectCause, false);
        c.setEmergencyServiceCategory(eccCategory);
        c.setAddress(TEST_ADDRESS, TelecomManager.PRESENTATION_ALLOWED);

        ImsReasonInfo reasonInfo = new ImsReasonInfo(CODE_SIP_ALTERNATE_EMERGENCY_CALL, 0, null);
        assertTrue(mTestConnectionService.maybeReselectDomain(c, reasonInfo, true,
                android.telephony.DisconnectCause.NOT_VALID));

        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(true));
        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mSatelliteSOSMessageRecommender).onEmergencyCallStarted(any(), anyBoolean());
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());

        android.telecom.Connection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertEquals(TELECOM_CALL_ID1, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(selectedDomain,
                dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
        assertTrue(dialArgs.isEmergency);
        assertEquals(eccCategory, dialArgs.eccCategory);
        assertEquals(dialArgs.intentExtras.getInt(
                PhoneConstants.EXTRA_EMERGENCY_ROUTING_UPDATE_CAUSE,
                PhoneConstants.EMERGENCY_ROUTING_UPDATE_CAUSE_UNSPECIFIED),
                        PhoneConstants.EMERGENCY_ROUTING_UPDATE_CAUSE_ALTERNATE_SERVICE);
    }

    @Test
    public void testDomainSelectionUpdateEmergencyCallRoutingButSourceKept() throws Exception {
        setupForCallTest();
        int selectedDomain = DOMAIN_PS;

        EmergencyNumber emergencyNumber = new EmergencyNumber(TEST_EMERGENCY_NUMBER, "us", "",
                EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_UNSPECIFIED,
                Collections.emptyList(),
                EmergencyNumber.EMERGENCY_NUMBER_SOURCE_DATABASE,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_UNKNOWN);

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);
        doReturn(emergencyNumber).when(mEmergencyNumberTracker).getEmergencyNumber(anyString());
        doReturn(Arrays.asList(emergencyNumber)).when(mEmergencyNumberTracker).getEmergencyNumbers(
                anyString());

        doReturn(true).when(mDynamicRoutingController).isDynamicRoutingEnabled();
        doReturn(EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY)
                .when(mDynamicRoutingController).getEmergencyCallRouting(
                        eq(mPhone0), eq(TEST_EMERGENCY_NUMBER),
                        anyBoolean(), anyBoolean(), anyBoolean());

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(true));
        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());

        android.telecom.Connection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertEquals(TELECOM_CALL_ID1, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertEquals(dialArgs.intentExtras.getInt(
                PhoneConstants.EXTRA_EMERGENCY_ROUTING_UPDATE_CAUSE,
                PhoneConstants.EMERGENCY_ROUTING_UPDATE_CAUSE_UNSPECIFIED),
                        PhoneConstants.EMERGENCY_ROUTING_UPDATE_CAUSE_DYNAMIC_ROUTING);
    }

    @Test
    public void testDomainSelectionSwitchPhones() throws Exception {
        setupForCallTest();

        doReturn(CompletableFuture.completedFuture(EMERGENCY_PERM_FAILURE))
                .when(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), any(), eq(false));
        doReturn(CompletableFuture.completedFuture(NOT_DISCONNECTED))
                .when(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone1), any(), eq(false));

        doReturn(mEmergencyCallDomainSelectionConnection).when(mDomainSelectionResolver)
                .getDomainSelectionConnection(any(), anyInt(), eq(true));
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());

        doReturn(true).when(mDomainSelectionResolver).isDomainSelectionSupported();

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        ArgumentCaptor<DomainSelectionService.SelectionAttributes> attrCaptor =
                ArgumentCaptor.forClass(
                        DomainSelectionService.SelectionAttributes.class);

        verify(mEmergencyStateTracker).startEmergencyCall(eq(mPhone0), any(), anyBoolean());
        verify(mEmergencyStateTracker).startEmergencyCall(eq(mPhone1), any(), anyBoolean());
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(
                attrCaptor.capture(), any());

        DomainSelectionService.SelectionAttributes attr = attrCaptor.getValue();

        assertEquals(mPhone1.getPhoneId(), attr.getSlotIndex());
    }

    @Test
    public void testOnSelectionTerminatedPerm() throws Exception {
        setupForCallTest();

        doReturn(mEmergencyCallDomainSelectionConnection).when(mDomainSelectionResolver)
                .getDomainSelectionConnection(any(), anyInt(), eq(true));
        doReturn(mPhone0).when(mEmergencyCallDomainSelectionConnection).getPhone();
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());

        doReturn(true).when(mDomainSelectionResolver).isDomainSelectionSupported();
        doReturn(mImsPhone).when(mPhone0).getImsPhone();

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        ArgumentCaptor<DomainSelectionConnection.DomainSelectionConnectionCallback> callbackCaptor =
                ArgumentCaptor.forClass(
                        DomainSelectionConnection.DomainSelectionConnectionCallback.class);

        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(
                any(), callbackCaptor.capture());

        DomainSelectionConnection.DomainSelectionConnectionCallback callback =
                callbackCaptor.getValue();

        assertNotNull(callback);

        EmergencyCallDomainSelectionConnection ecdsc =
                Mockito.mock(EmergencyCallDomainSelectionConnection.class);
        doReturn(ecdsc).when(mDomainSelectionResolver)
                .getDomainSelectionConnection(any(), anyInt(), eq(true));

        callback.onSelectionTerminated(EMERGENCY_PERM_FAILURE);

        ArgumentCaptor<DomainSelectionService.SelectionAttributes> attrCaptor =
                ArgumentCaptor.forClass(
                        DomainSelectionService.SelectionAttributes.class);

        verify(ecdsc).createEmergencyConnection(attrCaptor.capture(), any());

        DomainSelectionService.SelectionAttributes attr = attrCaptor.getValue();

        assertEquals(mPhone1.getPhoneId(), attr.getSlotIndex());
    }

    @Test
    public void testOnSelectionTerminatedTemp() throws Exception {
        setupForCallTest();
        doReturn(mEmergencyCallDomainSelectionConnection).when(mDomainSelectionResolver)
                .getDomainSelectionConnection(any(), anyInt(), eq(true));
        doReturn(mPhone0).when(mEmergencyCallDomainSelectionConnection).getPhone();
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());

        doReturn(true).when(mDomainSelectionResolver).isDomainSelectionSupported();
        doReturn(mImsPhone).when(mPhone0).getImsPhone();

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        ArgumentCaptor<DomainSelectionConnection.DomainSelectionConnectionCallback> callbackCaptor =
                ArgumentCaptor.forClass(
                        DomainSelectionConnection.DomainSelectionConnectionCallback.class);

        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(
                any(), callbackCaptor.capture());

        DomainSelectionConnection.DomainSelectionConnectionCallback callback =
                callbackCaptor.getValue();

        assertNotNull(callback);

        EmergencyCallDomainSelectionConnection ecdsc =
                Mockito.mock(EmergencyCallDomainSelectionConnection.class);
        doReturn(ecdsc).when(mDomainSelectionResolver)
                .getDomainSelectionConnection(any(), anyInt(), eq(true));

        callback.onSelectionTerminated(EMERGENCY_TEMP_FAILURE);

        ArgumentCaptor<DomainSelectionService.SelectionAttributes> attrCaptor =
                ArgumentCaptor.forClass(
                        DomainSelectionService.SelectionAttributes.class);

        verify(ecdsc).createEmergencyConnection(attrCaptor.capture(), any());

        DomainSelectionService.SelectionAttributes attr = attrCaptor.getValue();

        assertEquals(mPhone1.getPhoneId(), attr.getSlotIndex());
    }

    @Test
    public void testOnSelectionTerminatedUnspecified() throws Exception {
        setupForCallTest();

        doReturn(mEmergencyCallDomainSelectionConnection).when(mDomainSelectionResolver)
                .getDomainSelectionConnection(any(), anyInt(), eq(true));
        doReturn(mPhone0).when(mEmergencyCallDomainSelectionConnection).getPhone();
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());

        doReturn(true).when(mDomainSelectionResolver).isDomainSelectionSupported();
        doReturn(mImsPhone).when(mPhone0).getImsPhone();

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        TelephonyConnection c = mTestConnectionService.getEmergencyConnection();

        assertNotNull(c);
        assertNull(c.getOriginalConnection());

        ArgumentCaptor<DomainSelectionConnection.DomainSelectionConnectionCallback> callbackCaptor =
                ArgumentCaptor.forClass(
                        DomainSelectionConnection.DomainSelectionConnectionCallback.class);

        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(
                any(), callbackCaptor.capture());

        DomainSelectionConnection.DomainSelectionConnectionCallback callback =
                callbackCaptor.getValue();

        assertNotNull(callback);

        callback.onSelectionTerminated(ERROR_UNSPECIFIED);

        verify(mEmergencyCallDomainSelectionConnection).cancelSelection();
        verify(mEmergencyStateTracker).endCall(eq(c));

        android.telecom.DisconnectCause disconnectCause = c.getDisconnectCause();

        assertNotNull(disconnectCause);
        assertEquals(ERROR_UNSPECIFIED, disconnectCause.getTelephonyDisconnectCause());
    }

    @Test
    public void testEmergencyCallOnSelectionTerminated() throws Exception {
        setupForCallTest();
        setupImsPhoneCall(mPhone0, Call.State.DIALING, true);

        doReturn(mEmergencyCallDomainSelectionConnection).when(mDomainSelectionResolver)
                .getDomainSelectionConnection(any(), anyInt(), eq(true));
        doReturn(mPhone0).when(mEmergencyCallDomainSelectionConnection).getPhone();
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());
        doReturn(true).when(mDomainSelectionResolver).isDomainSelectionSupported();

        mConnection = mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        TelephonyConnection c = (TelephonyConnection) mConnection;

        assertNotNull(c);
        assertNull(c.getOriginalConnection());

        c.setOriginalConnection(mImsPhoneConnection);
        assertEquals(PROPERTY_IS_RTT, c.getConnectionProperties() & PROPERTY_IS_RTT);

        ArgumentCaptor<DomainSelectionConnection.DomainSelectionConnectionCallback> callbackCaptor =
                ArgumentCaptor.forClass(
                        DomainSelectionConnection.DomainSelectionConnectionCallback.class);

        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(
                any(), callbackCaptor.capture());

        DomainSelectionConnection.DomainSelectionConnectionCallback callback =
                callbackCaptor.getValue();

        assertNotNull(callback);

        replaceInstance(TelephonyConnection.class, "mOriginalConnection", c, null);
        callback.onSelectionTerminated(ERROR_UNSPECIFIED);

        verify(mEmergencyCallDomainSelectionConnection).cancelSelection();
        verify(mEmergencyStateTracker).endCall(eq(c));

        android.telecom.DisconnectCause disconnectCause = c.getDisconnectCause();

        assertNotNull(disconnectCause);
        assertEquals(ERROR_UNSPECIFIED, disconnectCause.getTelephonyDisconnectCause());
        // The connection properties are updated when the domain selection is terminated.
        assertEquals(0, c.getConnectionProperties() & PROPERTY_IS_RTT);
    }

    @Test
    public void testNormalCallOnSelectionTerminated() throws Exception {
        setupForCallTest();
        setupImsPhoneCall(mPhone0, Call.State.DIALING, true);
        setPhonesDialConnection(mPhone0, mImsPhoneConnection);
        setupForDialForDomainSelection(mPhone0, DOMAIN_PS, false);

        mConnection = mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "1234", TELECOM_CALL_ID1));

        TelephonyConnection c = (TelephonyConnection) mConnection;

        assertNotNull(c);

        if (c.getOriginalConnection() == null) {
            c.setOriginalConnection(mImsPhoneConnection);
        }
        assertEquals(PROPERTY_IS_RTT, c.getConnectionProperties() & PROPERTY_IS_RTT);

        ArgumentCaptor<DomainSelectionConnection.DomainSelectionConnectionCallback> callbackCaptor =
                ArgumentCaptor.forClass(
                        DomainSelectionConnection.DomainSelectionConnectionCallback.class);

        verify(mNormalCallDomainSelectionConnection).createNormalConnection(
                any(), callbackCaptor.capture());

        DomainSelectionConnection.DomainSelectionConnectionCallback callback =
                callbackCaptor.getValue();

        assertNotNull(callback);

        replaceInstance(TelephonyConnection.class, "mOriginalConnection", c, null);
        callback.onSelectionTerminated(ERROR_UNSPECIFIED);

        verify(mNormalCallDomainSelectionConnection).finishSelection();

        android.telecom.DisconnectCause disconnectCause = c.getDisconnectCause();
        assertNotNull(disconnectCause);
        assertEquals(ERROR_UNSPECIFIED, disconnectCause.getTelephonyDisconnectCause());
        // The connection properties are updated when the domain selection is terminated.
        assertEquals(0, c.getConnectionProperties() & PROPERTY_IS_RTT);
    }

    @Test
    public void testNormalCallOnSelectionTerminated_dscCleared() throws Exception {
        setupForCallTest();
        setupImsPhoneCall(mPhone0, Call.State.DIALING, true);
        setPhonesDialConnection(mPhone0, mImsPhoneConnection);
        setupForDialForDomainSelection(mPhone0, DOMAIN_PS, false);

        mConnection = mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "1234", TELECOM_CALL_ID1));

        TelephonyConnection c = (TelephonyConnection) mConnection;

        assertNotNull(c);

        if (c.getOriginalConnection() == null) {
            c.setOriginalConnection(mImsPhoneConnection);
        }
        assertEquals(PROPERTY_IS_RTT, c.getConnectionProperties() & PROPERTY_IS_RTT);

        ArgumentCaptor<DomainSelectionConnection.DomainSelectionConnectionCallback> callbackCaptor =
                ArgumentCaptor.forClass(
                        DomainSelectionConnection.DomainSelectionConnectionCallback.class);

        verify(mNormalCallDomainSelectionConnection).createNormalConnection(
                any(), callbackCaptor.capture());

        DomainSelectionConnection.DomainSelectionConnectionCallback callback =
                callbackCaptor.getValue();

        assertNotNull(callback);

        replaceInstance(TelephonyConnection.class, "mOriginalConnection", c, null);
        replaceInstance(TelephonyConnectionService.class,
                "mDomainSelectionConnection", mTestConnectionService, null);
        callback.onSelectionTerminated(ERROR_UNSPECIFIED);

        // The connection properties are updated when the domain selection is terminated.
        assertEquals(0, c.getConnectionProperties() & PROPERTY_IS_RTT);
    }

    @Test
    public void testDomainSelectionDialFailedByException() throws Exception {
        setupForCallTest();

        int selectedDomain = DOMAIN_CS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);

        CallStateException cse = new CallStateException(CallStateException.ERROR_CALLING_DISABLED,
                "Calling disabled via ro.telephony.disable-call property");
        doThrow(cse).when(mPhone0).dial(anyString(), any(), any());

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        verify(mEmergencyStateTracker)
                .startEmergencyCall(any(), any(), anyBoolean());
        verify(mEmergencyCallDomainSelectionConnection).cancelSelection();
        verify(mEmergencyStateTracker).endCall(any());
    }

    @Test
    public void testDomainSelectionLocalHangupStartEmergencyCall() throws Exception {
        setupForCallTest();

        int selectedDomain = DOMAIN_CS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);

        CompletableFuture<Integer> future = new CompletableFuture<>();
        doReturn(future).when(mEmergencyStateTracker)
                .startEmergencyCall(any(), any(), eq(false));

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), any(), eq(false));

        // dialing is canceled
        mTestConnectionService.onLocalHangup(mTestConnectionService.getEmergencyConnection());

        // startEmergencyCall has completed
        future.complete(NOT_DISCONNECTED);

        // verify that createEmergencyConnection is discarded
        verify(mEmergencyCallDomainSelectionConnection, never())
                .createEmergencyConnection(any(), any());
    }

    @Test
    public void testDomainSelectionLocalHangupCreateEmergencyConnection() throws Exception {
        setupForCallTest();

        int selectedDomain = DOMAIN_CS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);

        CompletableFuture<Integer> future = new CompletableFuture<>();
        doReturn(future).when(mEmergencyCallDomainSelectionConnection)
                .createEmergencyConnection(any(), any());

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());

        // dialing is canceled
        mTestConnectionService.onLocalHangup(mTestConnectionService.getEmergencyConnection());

        // domain selection has completed
        future.complete(selectedDomain);

        // verify that dialing is discarded
        verify(mPhone0, never()).dial(anyString(), any(), any());
    }

    @Test
    public void testDomainSelectionRedialLocalHangupReselectDomain() throws Exception {
        setupForCallTest();

        int preciseDisconnectCause = com.android.internal.telephony.CallFailCause.ERROR_UNSPECIFIED;
        int disconnectCause = android.telephony.DisconnectCause.ERROR_UNSPECIFIED;
        int selectedDomain = DOMAIN_CS;

        TestTelephonyConnection c = setupForReDialForDomainSelection(
                mPhone0, selectedDomain, preciseDisconnectCause, disconnectCause, true);

        CompletableFuture<Integer> future = new CompletableFuture<>();
        doReturn(future).when(mEmergencyCallDomainSelectionConnection)
                .reselectDomain(any());

        assertTrue(mTestConnectionService.maybeReselectDomain(c, null, true,
                android.telephony.DisconnectCause.NOT_VALID));
        verify(mEmergencyCallDomainSelectionConnection).reselectDomain(any());

        // dialing is canceled
        mTestConnectionService.onLocalHangup(c);

        // domain selection has completed
        future.complete(selectedDomain);

        // verify that dialing is discarded
        verify(mPhone0, times(0)).dial(anyString(), any(), any());
    }

    @Test
    public void testDomainSelectionNormalToEmergencyLocalHangupStartEmergencyCall()
            throws Exception {
        setupForCallTest();

        int preciseDisconnectCause = com.android.internal.telephony.CallFailCause.ERROR_UNSPECIFIED;
        int disconnectCause = android.telephony.DisconnectCause.ERROR_UNSPECIFIED;
        int eccCategory = EMERGENCY_SERVICE_CATEGORY_POLICE;
        int selectedDomain = DOMAIN_CS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);
        doReturn(mPhone0).when(mImsPhone).getDefaultPhone();

        TestTelephonyConnection c = setupForReDialForDomainSelection(
                mImsPhone, selectedDomain, preciseDisconnectCause, disconnectCause, false);
        c.setEmergencyServiceCategory(eccCategory);
        c.setAddress(TEST_ADDRESS, TelecomManager.PRESENTATION_ALLOWED);

        CompletableFuture<Integer> future = new CompletableFuture<>();
        doReturn(future).when(mEmergencyStateTracker)
                .startEmergencyCall(any(), any(), eq(false));

        ImsReasonInfo reasonInfo = new ImsReasonInfo(CODE_SIP_ALTERNATE_EMERGENCY_CALL, 0, null);
        assertTrue(mTestConnectionService.maybeReselectDomain(c, reasonInfo, true,
                android.telephony.DisconnectCause.NOT_VALID));

        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);

        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mSatelliteSOSMessageRecommender).onEmergencyCallStarted(any(), anyBoolean());

        android.telecom.Connection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertEquals(TELECOM_CALL_ID1, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);

        // dialing is canceled
        mTestConnectionService.onLocalHangup(c);

        // startEmergencyCall has completed
        future.complete(NOT_DISCONNECTED);

        // verify that createEmergencyConnection is discarded
        verify(mEmergencyCallDomainSelectionConnection, times(0))
                .createEmergencyConnection(any(), any());
    }

    @Test
    public void testDomainSelectionNormalToEmergencyLocalHangupCreateEmergencyConnection()
            throws Exception {
        setupForCallTest();

        int preciseDisconnectCause = com.android.internal.telephony.CallFailCause.ERROR_UNSPECIFIED;
        int disconnectCause = android.telephony.DisconnectCause.ERROR_UNSPECIFIED;
        int eccCategory = EMERGENCY_SERVICE_CATEGORY_POLICE;
        int selectedDomain = DOMAIN_CS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);
        doReturn(mPhone0).when(mImsPhone).getDefaultPhone();

        TestTelephonyConnection c = setupForReDialForDomainSelection(
                mImsPhone, selectedDomain, preciseDisconnectCause, disconnectCause, false);
        c.setEmergencyServiceCategory(eccCategory);
        c.setAddress(TEST_ADDRESS, TelecomManager.PRESENTATION_ALLOWED);

        CompletableFuture<Integer> future = new CompletableFuture<>();
        doReturn(future).when(mEmergencyCallDomainSelectionConnection)
                .createEmergencyConnection(any(), any());

        ImsReasonInfo reasonInfo = new ImsReasonInfo(CODE_SIP_ALTERNATE_EMERGENCY_CALL, 0, null);
        assertTrue(mTestConnectionService.maybeReselectDomain(c, reasonInfo, true,
                android.telephony.DisconnectCause.NOT_VALID));

        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());

        // dialing is canceled
        mTestConnectionService.onLocalHangup(c);

        // domain selection has completed
        future.complete(selectedDomain);

        // verify that dialing is discarded
        verify(mPhone0, never()).dial(anyString(), any(), any());
    }

    @Test
    public void testDomainSelectionNormalCallInitiatesReselectionWithRttAttribute()
            throws Exception {
        setupForCallTest();

        int preciseDisconnectCause = com.android.internal.telephony.CallFailCause.ERROR_UNSPECIFIED;
        int disconnectCause = android.telephony.DisconnectCause.ERROR_UNSPECIFIED;
        int selectedDomain = DOMAIN_CS;

        TestTelephonyConnection c = setupForReDialForDomainSelection(
                mPhone0, selectedDomain, preciseDisconnectCause, disconnectCause, false);

        setupImsPhoneCall(mPhone0, Call.State.DIALING, true /* rttEnabled */);
        c.setOriginalConnection(mImsPhoneConnection);

        ImsReasonInfo reasonInfo = new ImsReasonInfo(
                ImsReasonInfo.CODE_LOCAL_CALL_CS_RETRY_REQUIRED, 0, null);

        assertTrue(mTestConnectionService.maybeReselectDomain(c, reasonInfo, true,
                android.telephony.DisconnectCause.NOT_VALID));

        ArgumentCaptor<DomainSelectionService.SelectionAttributes> attrCaptor =
                ArgumentCaptor.forClass(DomainSelectionService.SelectionAttributes.class);
        verify(mNormalCallDomainSelectionConnection).reselectDomain(attrCaptor.capture());
        assertTrue(attrCaptor.getValue().isRttCall());
    }

    @Test
    public void testDomainSelectionListenOriginalConnectionConfigChange() throws Exception {
        setupForCallTest();

        int selectedDomain = DOMAIN_PS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(true));
        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mSatelliteSOSMessageRecommender, times(2)).onEmergencyCallStarted(any(),
                anyBoolean());
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());
        verify(mPhone0).dial(anyString(), any(), any());

        android.telecom.Connection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertEquals(TELECOM_CALL_ID1, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);

        TestTelephonyConnection c = new TestTelephonyConnection();
        mTestConnectionService.setEmergencyConnection(c);
        c.setTelecomCallId(TELECOM_CALL_ID1);
        c.setIsImsConnection(true);
        Connection orgConn = c.getOriginalConnection();
        doReturn(PhoneConstants.PHONE_TYPE_IMS).when(orgConn).getPhoneType();

        TelephonyConnection.TelephonyConnectionListener connectionListener =
                mTestConnectionService.getEmergencyConnectionListener();
        TelephonyConnection.TelephonyConnectionListener connectionSatelliteListener =
                mTestConnectionService.getEmergencyConnectionSatelliteListener();

        connectionListener.onOriginalConnectionConfigured(c);

        verify(mEmergencyStateTracker, times(1)).onEmergencyCallDomainUpdated(
                eq(PhoneConstants.PHONE_TYPE_IMS), eq(c));

        verify(mEmergencyStateTracker, times(0)).onEmergencyCallStateChanged(
                any(), eq(c));
        verify(mSatelliteSOSMessageRecommender, times(2))
                .onEmergencyCallConnectionStateChanged(eq(TELECOM_CALL_ID1), anyInt());

        c.setActive();
        doReturn(Call.State.ACTIVE).when(orgConn).getState();
        connectionListener.onStateChanged(c, c.getState());
        connectionSatelliteListener.onStateChanged(c, c.getState());

        // ACTIVE sate is notified
        verify(mEmergencyStateTracker, times(1)).onEmergencyCallStateChanged(
                eq(Call.State.ACTIVE), eq(c));
        verify(mSatelliteSOSMessageRecommender, times(1))
                .onEmergencyCallConnectionStateChanged(eq(TELECOM_CALL_ID1),
                        eq(android.telecom.Connection.STATE_ACTIVE));

        // state change to HOLDING
        c.setOnHold();
        doReturn(Call.State.HOLDING).when(orgConn).getState();
        connectionListener.onStateChanged(c, c.getState());
        connectionSatelliteListener.onStateChanged(c, c.getState());

        // state change not notified any more after CONNECTED once
        verify(mEmergencyStateTracker, times(1)).onEmergencyCallStateChanged(
                any(), eq(c));
        verify(mSatelliteSOSMessageRecommender, times(3))
                .onEmergencyCallConnectionStateChanged(eq(TELECOM_CALL_ID1), anyInt());

        // state change to ACTIVE again
        c.setActive();
        doReturn(Call.State.ACTIVE).when(orgConn).getState();
        connectionListener.onStateChanged(c, c.getState());
        connectionSatelliteListener.onStateChanged(c, c.getState());

        // state change not notified any more after CONNECTED once
        verify(mEmergencyStateTracker, times(1)).onEmergencyCallStateChanged(
                any(), eq(c));
        verify(mSatelliteSOSMessageRecommender, times(3))
                .onEmergencyCallConnectionStateChanged(eq(TELECOM_CALL_ID1), anyInt());

        // SRVCC happens
        c.setIsImsConnection(false);
        orgConn = c.getOriginalConnection();
        doReturn(PhoneConstants.PHONE_TYPE_GSM).when(orgConn).getPhoneType();
        connectionListener.onOriginalConnectionConfigured(c);

         // domain change notified
        verify(mEmergencyStateTracker, times(1)).onEmergencyCallDomainUpdated(
                eq(PhoneConstants.PHONE_TYPE_GSM), eq(c));

        // state change to DISCONNECTED
        c.setDisconnected(null);
        doReturn(Call.State.DISCONNECTED).when(orgConn).getState();
        connectionListener.onStateChanged(c, c.getState());
        connectionSatelliteListener.onStateChanged(c, c.getState());

        // state change not notified
        verify(mEmergencyStateTracker, times(1)).onEmergencyCallStateChanged(
                any(), eq(c));
        verify(mSatelliteSOSMessageRecommender, times(3))
                .onEmergencyCallConnectionStateChanged(eq(TELECOM_CALL_ID1), anyInt());
    }

    @Test
    public void testDomainSelectionListenOriginalConnectionPropertiesChange() throws Exception {
        setupForCallTest();

        int selectedDomain = DOMAIN_PS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(true));
        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());
        verify(mPhone0).dial(anyString(), any(), any());

        android.telecom.Connection tc = connectionCaptor.getValue();

        assertNotNull(tc);
        assertEquals(TELECOM_CALL_ID1, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);

        TestTelephonyConnection c = new TestTelephonyConnection();
        mTestConnectionService.setEmergencyConnection(c);
        c.setIsImsConnection(true);
        Connection orgConn = c.getOriginalConnection();
        doReturn(PhoneConstants.PHONE_TYPE_IMS).when(orgConn).getPhoneType();

        TelephonyConnection.TelephonyConnectionListener connectionListener =
                mTestConnectionService.getEmergencyConnectionListener();

        doReturn(Call.State.DISCONNECTING).when(orgConn).getState();
        connectionListener.onConnectionPropertiesChanged(c, PROPERTY_WIFI);

        verify(mEmergencyStateTracker, times(0)).onEmergencyCallPropertiesChanged(
                anyInt(), any());

        doReturn(Call.State.ACTIVE).when(orgConn).getState();
        connectionListener.onConnectionPropertiesChanged(c, PROPERTY_WIFI);

        verify(mEmergencyStateTracker, times(1)).onEmergencyCallPropertiesChanged(
                eq(PROPERTY_WIFI), eq(c));

        connectionListener.onConnectionPropertiesChanged(c, 0);

        verify(mEmergencyStateTracker, times(1)).onEmergencyCallPropertiesChanged(
                eq(0), eq(c));
    }

    @Test
    public void testDomainSelectionTempFailure() throws Exception {
        setupForCallTest();

        int preciseDisconnectCause =
                com.android.internal.telephony.CallFailCause.EMERGENCY_TEMP_FAILURE;
        int disconnectCause = android.telephony.DisconnectCause.EMERGENCY_TEMP_FAILURE;
        int selectedDomain = DOMAIN_CS;

        TestTelephonyConnection c = setupForReDialForDomainSelection(
                mPhone0, selectedDomain, preciseDisconnectCause, disconnectCause, true);

        doReturn(new CompletableFuture()).when(mEmergencyCallDomainSelectionConnection)
                .reselectDomain(any());

        assertTrue(mTestConnectionService.maybeReselectDomain(c, null, true,
                android.telephony.DisconnectCause.NOT_VALID));
        verify(mEmergencyCallDomainSelectionConnection).reselectDomain(any());
    }

    @Test
    public void testDomainSelectionPermFailure() throws Exception {
        setupForCallTest();

        int preciseDisconnectCause =
                com.android.internal.telephony.CallFailCause.EMERGENCY_PERM_FAILURE;
        int disconnectCause = android.telephony.DisconnectCause.EMERGENCY_PERM_FAILURE;
        int selectedDomain = DOMAIN_CS;

        TestTelephonyConnection c = setupForReDialForDomainSelection(
                mPhone0, selectedDomain, preciseDisconnectCause, disconnectCause, true);

        doReturn(new CompletableFuture()).when(mEmergencyCallDomainSelectionConnection)
                .reselectDomain(any());

        assertTrue(mTestConnectionService.maybeReselectDomain(c, null, true,
                android.telephony.DisconnectCause.NOT_VALID));
        verify(mEmergencyCallDomainSelectionConnection).reselectDomain(any());
    }

    @Test
    public void testDomainSelectionAddCsEmergencyCallWhenImsCallActive() throws Exception {
        setupForCallTest();
        doReturn(1).when(mPhone0).getSubId();
        doReturn(1).when(mImsPhone).getSubId();
        ImsPhoneCall imsPhoneCall = Mockito.mock(ImsPhoneCall.class);
        ImsPhoneConnection imsPhoneConnection = Mockito.mock(ImsPhoneConnection.class);
        when(imsPhoneCall.getPhone()).thenReturn(mImsPhone);
        when(imsPhoneConnection.getCall()).thenReturn(imsPhoneCall);
        when(imsPhoneConnection.getPhoneType()).thenReturn(PhoneConstants.PHONE_TYPE_IMS);

        // PROPERTY_IS_EXTERNAL_CALL: to avoid extra processing that is not related to this test.
        SimpleTelephonyConnection tc1 = createTestConnection(PHONE_ACCOUNT_HANDLE_1,
                android.telecom.Connection.PROPERTY_IS_EXTERNAL_CALL, false);
        // IMS connection is set.
        tc1.setOriginalConnection(imsPhoneConnection);
        mTestConnectionService.addExistingConnection(PHONE_ACCOUNT_HANDLE_1, tc1);

        assertEquals(1, mTestConnectionService.getAllConnections().size());
        TelephonyConnection connection1 = (TelephonyConnection)
                mTestConnectionService.getAllConnections().toArray()[0];
        assertEquals(tc1, connection1);

        // Add a CS emergency call.
        String telecomCallId2 = "TC2";
        int selectedDomain = DOMAIN_CS;
        setupForDialForDomainSelection(mPhone0, selectedDomain, true);
        getTestContext().getCarrierConfig(0 /*subId*/).putBoolean(
                CarrierConfigManager.KEY_ALLOW_HOLD_CALL_DURING_EMERGENCY_BOOL, true);

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, telecomCallId2));

        // Hang up the active IMS call due to CS emergency call.
        ArgumentCaptor<Connection.Listener> listenerCaptor =
                ArgumentCaptor.forClass(Connection.Listener.class);
        verify(imsPhoneConnection).addListener(listenerCaptor.capture());
        assertTrue(tc1.wasDisconnected);

        // Call disconnection completed.
        Connection.Listener listener = listenerCaptor.getValue();
        assertNotNull(listener);
        listener.onDisconnect(0);

        // Continue to proceed the outgoing emergency call after active call is disconnected.
        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);
        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(true));
        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mSatelliteSOSMessageRecommender, times(2))
                .onEmergencyCallStarted(any(), anyBoolean());
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());
        verify(mPhone0).dial(anyString(), any(), any());

        android.telecom.Connection tc = connectionCaptor.getValue();
        assertNotNull(tc);
        assertEquals(telecomCallId2, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);
    }

    @Test
    public void testDomainSelectionAddImsEmergencyCallWhenCsCallActive() throws Exception {
        setupForCallTest();

        // PROPERTY_IS_EXTERNAL_CALL: to avoid extra processing that is not related to this test.
        SimpleTelephonyConnection tc1 = createTestConnection(PHONE_ACCOUNT_HANDLE_1,
                android.telecom.Connection.PROPERTY_IS_EXTERNAL_CALL, false);
        // CS connection is set.
        tc1.setOriginalConnection(mInternalConnection);
        mTestConnectionService.addExistingConnection(PHONE_ACCOUNT_HANDLE_1, tc1);

        assertEquals(1, mTestConnectionService.getAllConnections().size());
        TelephonyConnection connection1 = (TelephonyConnection)
                mTestConnectionService.getAllConnections().toArray()[0];
        assertEquals(tc1, connection1);

        // Add an IMS emergency call.
        String telecomCallId2 = "TC2";
        int selectedDomain = DOMAIN_PS;
        setupForDialForDomainSelection(mPhone0, selectedDomain, true);
        getTestContext().getCarrierConfig(0 /*subId*/).putBoolean(
                CarrierConfigManager.KEY_ALLOW_HOLD_CALL_DURING_EMERGENCY_BOOL, true);

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, telecomCallId2));

        // Hang up the active CS call due to IMS emergency call.
        ArgumentCaptor<Connection.Listener> listenerCaptor =
                ArgumentCaptor.forClass(Connection.Listener.class);
        verify(mInternalConnection).addListener(listenerCaptor.capture());
        assertTrue(tc1.wasDisconnected);

        // Call disconnection completed.
        Connection.Listener listener = listenerCaptor.getValue();
        assertNotNull(listener);
        listener.onDisconnect(0);

        // Continue to proceed the outgoing emergency call after active call is disconnected.
        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);
        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(true));
        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mSatelliteSOSMessageRecommender, times(2))
                .onEmergencyCallStarted(any(), anyBoolean());
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());
        verify(mPhone0).dial(anyString(), any(), any());

        android.telecom.Connection tc = connectionCaptor.getValue();
        assertNotNull(tc);
        assertEquals(telecomCallId2, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);
    }

    @Test
    public void testDomainSelectionAddVoWifiEmergencyCallWhenImsCallActive() throws Exception {
        setupForCallTest();
        doReturn(1).when(mPhone0).getSubId();
        doReturn(1).when(mImsPhone).getSubId();
        ImsPhoneCall imsPhoneCall = Mockito.mock(ImsPhoneCall.class);
        ImsPhoneConnection imsPhoneConnection = Mockito.mock(ImsPhoneConnection.class);
        when(imsPhoneCall.getPhone()).thenReturn(mImsPhone);
        when(imsPhoneConnection.getCall()).thenReturn(imsPhoneCall);
        when(imsPhoneConnection.getPhoneType()).thenReturn(PhoneConstants.PHONE_TYPE_IMS);

        // PROPERTY_IS_EXTERNAL_CALL: to avoid extra processing that is not related to this test.
        SimpleTelephonyConnection tc1 = createTestConnection(PHONE_ACCOUNT_HANDLE_1,
                android.telecom.Connection.PROPERTY_IS_EXTERNAL_CALL, false);
        // IMS connection is set.
        tc1.setOriginalConnection(imsPhoneConnection);
        mTestConnectionService.addExistingConnection(PHONE_ACCOUNT_HANDLE_1, tc1);

        assertEquals(1, mTestConnectionService.getAllConnections().size());
        TelephonyConnection connection1 = (TelephonyConnection)
                mTestConnectionService.getAllConnections().toArray()[0];
        assertEquals(tc1, connection1);

        // Add VoWifi emergency call.
        String telecomCallId2 = "TC2";
        int selectedDomain = PhoneConstants.DOMAIN_NON_3GPP_PS;
        setupForDialForDomainSelection(mPhone0, selectedDomain, true);
        getTestContext().getCarrierConfig(0 /*subId*/).putBoolean(
                CarrierConfigManager.KEY_ALLOW_HOLD_CALL_DURING_EMERGENCY_BOOL, true);

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, telecomCallId2));

        // Maintain the active IMS call because VoWifi emergency call is made.
        ArgumentCaptor<Connection.Listener> listenerCaptor =
                ArgumentCaptor.forClass(Connection.Listener.class);
        verify(imsPhoneConnection, never()).addListener(listenerCaptor.capture());
        assertFalse(tc1.wasDisconnected);

        // Continue to proceed the outgoing emergency call without active call disconnection.
        ArgumentCaptor<android.telecom.Connection> connectionCaptor =
                ArgumentCaptor.forClass(android.telecom.Connection.class);
        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(true));
        verify(mEmergencyStateTracker)
                .startEmergencyCall(eq(mPhone0), connectionCaptor.capture(), eq(false));
        verify(mSatelliteSOSMessageRecommender, times(2))
                .onEmergencyCallStarted(any(), anyBoolean());
        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());
        verify(mPhone0).dial(anyString(), any(), any());

        android.telecom.Connection tc = connectionCaptor.getValue();
        assertNotNull(tc);
        assertEquals(telecomCallId2, tc.getTelecomCallId());
        assertEquals(mTestConnectionService.getEmergencyConnection(), tc);
    }

    @Test
    @SmallTest
    public void testDomainSelectionMaybeDisconnectCallsOnOtherDomainWhenNoActiveCalls() {
        SimpleTelephonyConnection ec = createTestConnection(PHONE_ACCOUNT_HANDLE_1, 0, true);
        Consumer<Boolean> consumer = (result) -> {
            if (!result) {
                fail("Unexpected result=" + result);
            }
        };
        CompletableFuture<Void> unused =
                TelephonyConnectionService.maybeDisconnectCallsOnOtherDomain(mPhone0,
                        ec, DOMAIN_PS, Collections.emptyList(), Collections.emptyList(), consumer);

        assertTrue(unused.isDone());
    }

    @Test
    @SmallTest
    public void testDomainSelectionMaybeDisconnectCallsOnOtherDomainWhenConferenceOnly() {
        setupForCallTest();
        ArrayList<android.telecom.Conference> conferences = new ArrayList<>();
        SimpleTelephonyConnection tc1 = createTestConnection(PHONE_ACCOUNT_HANDLE_1, 0, false);
        SimpleConference conference = createTestConference(PHONE_ACCOUNT_HANDLE_1, 0);
        tc1.setOriginalConnection(mInternalConnection);
        conference.addConnection(tc1);
        conferences.add(conference);

        SimpleTelephonyConnection ec = createTestConnection(PHONE_ACCOUNT_HANDLE_1, 0, true);
        Consumer<Boolean> consumer = (result) -> {
            if (!result) {
                fail("Unexpected result=" + result);
            }
        };
        CompletableFuture<Void> unused =
                TelephonyConnectionService.maybeDisconnectCallsOnOtherDomain(
                        mPhone0, ec, DOMAIN_PS, Collections.emptyList(), conferences, consumer);

        assertTrue(unused.isDone());
        assertTrue(conference.wasDisconnected);
    }

    @Test
    @SmallTest
    public void testDomainSelectionMaybeDisconnectCallsOnOtherDomainWhenActiveCall() {
        setupForCallTest();
        ArrayList<android.telecom.Connection> connections = new ArrayList<>();
        ArrayList<android.telecom.Conference> conferences = new ArrayList<>();
        SimpleTelephonyConnection tc1 = createTestConnection(PHONE_ACCOUNT_HANDLE_1, 0, false);
        SimpleConference conference = createTestConference(PHONE_ACCOUNT_HANDLE_1, 0);
        tc1.setOriginalConnection(mInternalConnection);
        connections.add(tc1);
        conference.addConnection(tc1);
        conferences.add(conference);

        SimpleTelephonyConnection ec = createTestConnection(PHONE_ACCOUNT_HANDLE_1, 0, true);
        Consumer<Boolean> consumer = (result) -> {
            if (!result) {
                fail("Unexpected result=" + result);
            }
        };
        CompletableFuture<Void> unused =
                TelephonyConnectionService.maybeDisconnectCallsOnOtherDomain(
                        mPhone0, ec, DOMAIN_PS, connections, conferences, consumer);

        assertFalse(unused.isDone());
        assertTrue(tc1.wasDisconnected);
        assertTrue(conference.wasDisconnected);

        ArgumentCaptor<Connection.Listener> listenerCaptor =
                ArgumentCaptor.forClass(Connection.Listener.class);
        verify(mInternalConnection).addListener(listenerCaptor.capture());

        // Call disconnection completed.
        Connection.Listener listener = listenerCaptor.getValue();
        assertNotNull(listener);
        listener.onDisconnect(0);

        assertTrue(unused.isDone());
    }

    @Test
    @SmallTest
    public void testDomainSelectionMaybeDisconnectCallsOnOtherDomainWhenExceptionOccurs() {
        setupForCallTest();
        ArrayList<android.telecom.Connection> connections = new ArrayList<>();
        SimpleTelephonyConnection tc1 = createTestConnection(PHONE_ACCOUNT_HANDLE_1, 0, false);
        tc1.setOriginalConnection(mInternalConnection);
        connections.add(tc1);
        doThrow(new NullPointerException("Intended: Connection is null"))
                .when(mInternalConnection).addListener(any());

        SimpleTelephonyConnection ec = createTestConnection(PHONE_ACCOUNT_HANDLE_1, 0, true);
        Consumer<Boolean> consumer = (result) -> {
            if (result) {
                fail("Unexpected result=" + result);
            }
        };
        CompletableFuture<Void> unused =
                TelephonyConnectionService.maybeDisconnectCallsOnOtherDomain(
                        mPhone0, ec, DOMAIN_PS, connections, Collections.emptyList(), consumer);

        assertTrue(unused.isDone());
        assertFalse(tc1.wasDisconnected);
    }

    @Test
    @EnableFlags(Flags.FLAG_DISCONNECT_OTHER_DOMAIN_CALLS_ON_EMERGENCY_REDIAL)
    public void testOnEmergencyRedialOnDomainDisconnectsCallsOnOtherDomain() throws Exception {
        doReturn(true).when(mFeatureFlags).disconnectOtherDomainCallsOnEmergencyRedial();
        setupForCallTest();
        // Clear ringing call to avoid checkAndRejectIncomingCall blocking
        doReturn(null).when(mPhone0).getRingingCall();
        doReturn(1).when(mPhone0).getSubId();
        doReturn(1).when(mImsPhone).getSubId();
        ImsPhoneCall imsPhoneCall = Mockito.mock(ImsPhoneCall.class);
        ImsPhoneConnection imsPhoneConnection = Mockito.mock(ImsPhoneConnection.class);
        when(imsPhoneCall.getPhone()).thenReturn(mImsPhone);
        when(imsPhoneConnection.getCall()).thenReturn(imsPhoneCall);
        when(imsPhoneConnection.getPhoneType()).thenReturn(PhoneConstants.PHONE_TYPE_IMS);

        // IMS active call.
        // PROPERTY_IS_EXTERNAL_CALL: to avoid extra processing that is not related to this test.
        SimpleTelephonyConnection tc1 = createTestConnection(PHONE_ACCOUNT_HANDLE_1,
                android.telecom.Connection.PROPERTY_IS_EXTERNAL_CALL, false);
        // IMS connection is set.
        tc1.setOriginalConnection(imsPhoneConnection);
        mTestConnectionService.addExistingConnection(PHONE_ACCOUNT_HANDLE_1, tc1);

        assertEquals(1, mTestConnectionService.getAllConnections().size());
        TelephonyConnection connection1 = (TelephonyConnection)
                mTestConnectionService.getAllConnections().toArray()[0];
        assertEquals(tc1, connection1);

        int selectedDomain = DOMAIN_CS;
        TestTelephonyConnection ec = setupForReDialForDomainSelection(
                mPhone0, selectedDomain,
                com.android.internal.telephony.CallFailCause.ERROR_UNSPECIFIED,
                ERROR_UNSPECIFIED, true);

        // Reselect domain. This should trigger onEmergencyRedialOnDomain
        assertTrue(mTestConnectionService.maybeReselectDomain(ec, null, true,
                android.telephony.DisconnectCause.NOT_VALID));

        // Verify that maybeDisconnectCallsOnOtherDomain was called and hung up tc1.
        assertTrue(tc1.wasDisconnected);

        // Verify that emergency call hasn't been placed yet because tc1 is still disconnecting.
        verify(mPhone0, never()).dial(anyString(), any(), any());

        // Call disconnection completed.
        ArgumentCaptor<Connection.Listener> listenerCaptor =
                ArgumentCaptor.forClass(Connection.Listener.class);
        verify(imsPhoneConnection).addListener(listenerCaptor.capture());

        Connection.Listener listener = listenerCaptor.getValue();
        assertNotNull(listener);
        listener.onDisconnect(0);

        // Now emergency call should be placed on CS.
        verify(mPhone0).dial(anyString(), any(), any());
    }

    @Test
    public void testDomainSelectionWithMmiCode() {
        //UT domain selection should not be handled by new domain selector.
        doNothing().when(mContext).startActivityAsUser(any(), any());
        setupForCallTest();
        setupForDialForDomainSelection(mPhone0, 0, false);
        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "*%2321%23", TELECOM_CALL_ID1));

        verifyNoMoreInteractions(mNormalCallDomainSelectionConnection);
    }

    @Test
    public void testNormalCallPsDomainSelection() throws Exception {
        setupForCallTest();
        int selectedDomain = DOMAIN_PS;
        setupForDialForDomainSelection(mPhone0, selectedDomain, false);

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "1234", TELECOM_CALL_ID1));

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(false));
        verify(mNormalCallDomainSelectionConnection).createNormalConnection(any(), any());
        verify(mSatelliteSOSMessageRecommender, never()).onEmergencyCallStarted(any(),
                anyBoolean());

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(
                selectedDomain, dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
    }

    @Test
    public void testNormalCallCsDomainSelection() throws Exception {
        setupForCallTest();
        int selectedDomain = DOMAIN_CS;
        setupForDialForDomainSelection(mPhone0, selectedDomain, false);

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "1234", TELECOM_CALL_ID1));

        verify(mDomainSelectionResolver)
                .getDomainSelectionConnection(eq(mPhone0), eq(SELECTOR_TYPE_CALLING), eq(false));
        verify(mNormalCallDomainSelectionConnection).createNormalConnection(any(), any());
        verify(mSatelliteSOSMessageRecommender, never()).onEmergencyCallStarted(any(),
                anyBoolean());

        ArgumentCaptor<DialArgs> argsCaptor = ArgumentCaptor.forClass(DialArgs.class);

        verify(mPhone0).dial(anyString(), argsCaptor.capture(), any());
        DialArgs dialArgs = argsCaptor.getValue();
        assertNotNull("DialArgs param is null", dialArgs);
        assertNotNull("intentExtras is null", dialArgs.intentExtras);
        assertTrue(dialArgs.intentExtras.containsKey(PhoneConstants.EXTRA_DIAL_DOMAIN));
        assertEquals(
                selectedDomain, dialArgs.intentExtras.getInt(PhoneConstants.EXTRA_DIAL_DOMAIN, -1));
    }

    @Test
    public void testNormalCallSatelliteEnabled() {
        setupForCallTest();
        doReturn(true).when(mSatelliteController).isSatelliteEnabledOrBeingEnabled();

        mConnection = mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "1234", TELECOM_CALL_ID1));
        DisconnectCause disconnectCause = mConnection.getDisconnectCause();
        assertEquals(android.telephony.DisconnectCause.SATELLITE_ENABLED,
                disconnectCause.getTelephonyDisconnectCause());
        assertEquals(DISCONNECT_REASON_SATELLITE_ENABLED, disconnectCause.getReason());
    }

    @Test
    public void testEmergencyCallSatelliteEnabled_blockEmergencyCall() {
        setupForCallTest();
        doReturn(true).when(mSatelliteController).isSatelliteEnabledOrBeingEnabled();
        doReturn(false).when(mMockResources).getBoolean(anyInt());
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(
                anyString());

        // Simulates an outgoing emergency call.
        mConnection = mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));
        DisconnectCause disconnectCause = mConnection.getDisconnectCause();
        assertEquals(android.telephony.DisconnectCause.SATELLITE_ENABLED,
                disconnectCause.getTelephonyDisconnectCause());
        assertEquals(DISCONNECT_REASON_SATELLITE_ENABLED, disconnectCause.getReason());
    }

    @Test
    public void testNormalCallUsingNonTerrestrialNetwork_enableFlag() throws Exception {
        setupForCallTest();
        // Call is not supported while using satellite
        when(mSatelliteController.isInSatelliteModeForCarrierRoaming(any())).thenReturn(true);
        when(mSatelliteController.getCapabilitiesForCarrierRoamingSatelliteMode(any()))
                .thenReturn(List.of(NetworkRegistrationInfo.SERVICE_TYPE_DATA));

        mConnection = mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "1234", TELECOM_CALL_ID1));
        DisconnectCause disconnectCause = mConnection.getDisconnectCause();
        assertEquals(android.telephony.DisconnectCause.SATELLITE_ENABLED,
                disconnectCause.getTelephonyDisconnectCause());
        assertEquals(DISCONNECT_REASON_CARRIER_ROAMING_SATELLITE_MODE, disconnectCause.getReason());

        // Call is supported while using satellite
        when(mSatelliteController.getCapabilitiesForCarrierRoamingSatelliteMode(any()))
                .thenReturn(List.of(NetworkRegistrationInfo.SERVICE_TYPE_VOICE));

        // UnsupportedOperationException is thrown as we cannot perform actual call
        assertThrows(UnsupportedOperationException.class, () -> mTestConnectionService
                .onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "1234", "TC@2")));
    }

    @Test
    public void testNormalCallUsingSatelliteConnectedWithinHysteresisTime() throws Exception {
        // Call is not supported when device is connected to satellite within hysteresis time
        setupForCallTest();
        when(mSatelliteController.isInSatelliteModeForCarrierRoaming(any())).thenReturn(true);
        when(mSatelliteController.getCapabilitiesForCarrierRoamingSatelliteMode(any()))
                .thenReturn(List.of(NetworkRegistrationInfo.SERVICE_TYPE_DATA));

        mConnection = mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "1234", TELECOM_CALL_ID1));
        DisconnectCause disconnectCause = mConnection.getDisconnectCause();
        assertEquals(android.telephony.DisconnectCause.SATELLITE_ENABLED,
                disconnectCause.getTelephonyDisconnectCause());
        assertEquals(DISCONNECT_REASON_CARRIER_ROAMING_SATELLITE_MODE, disconnectCause.getReason());

        // Call is supported when device is connected to satellite within hysteresis time
        setupForCallTest();
        when(mSatelliteController.getCapabilitiesForCarrierRoamingSatelliteMode(any())).thenReturn(
                List.of(NetworkRegistrationInfo.SERVICE_TYPE_VOICE));

        // UnsupportedOperationException is thrown as we cannot perform actual call
        assertThrows(UnsupportedOperationException.class, () -> mTestConnectionService
                .onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                        createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "1234", "TC@2")));
    }

    @Test
    public void testNormalCallUsingNonTerrestrialNetwork_canMakeWifiCall() throws Exception {
        setupForCallTest();
        // Call is not supported while using satellite
        when(mSatelliteController.isInSatelliteModeForCarrierRoaming(any())).thenReturn(true);
        when(mSatelliteController.getCapabilitiesForCarrierRoamingSatelliteMode(any()))
                .thenReturn(List.of(NetworkRegistrationInfo.SERVICE_TYPE_DATA));
        // Wi-Fi call is possible
        doReturn(true).when(mImsPhone).canMakeWifiCall();
        when(mPhone0.getImsPhone()).thenReturn(mImsPhone);

        // UnsupportedOperationException is thrown as we cannot perform actual call
        assertThrows(UnsupportedOperationException.class, () -> mTestConnectionService
                .onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "1234", TELECOM_CALL_ID1)));
    }

    @Test
    public void testNormalCallWhenEligibilityIsTrue() throws Exception {
        setupForCallTest();

        // Carrier roaming ntn eligibility is true and call is not supported
        when(mSatelliteController.getLastNotifiedNtnEligibility(any())).thenReturn(true);
        when(mSatelliteController.getCapabilitiesForCarrierRoamingSatelliteMode(any()))
                .thenReturn(List.of(NetworkRegistrationInfo.SERVICE_TYPE_DATA));

        mConnection = mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "1234", TELECOM_CALL_ID1));
        DisconnectCause disconnectCause = mConnection.getDisconnectCause();
        assertEquals(android.telephony.DisconnectCause.SATELLITE_ENABLED,
                disconnectCause.getTelephonyDisconnectCause());
        assertEquals(DISCONNECT_REASON_CARRIER_ROAMING_SATELLITE_MODE, disconnectCause.getReason());

        // Carrier roaming ntn eligibility is true and call is supported
        setupForCallTest();
        when(mSatelliteController.getCapabilitiesForCarrierRoamingSatelliteMode(any())).thenReturn(
                List.of(NetworkRegistrationInfo.SERVICE_TYPE_VOICE));

        // UnsupportedOperationException is thrown as we cannot perform actual call
        assertThrows(UnsupportedOperationException.class, () -> mTestConnectionService
                .onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                        createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "1234", "TC@2")));
    }

    private ImsConference createImsConference(PhoneAccountHandle phoneAccountHandle,
            boolean isFullConference) {
        com.android.internal.telephony.Connection mockOriginalConn =
                mock(com.android.internal.telephony.Connection.class);
        when(mockOriginalConn.getState()).thenReturn(Call.State.ACTIVE);
        TestTelephonyConnection hostConn = new TestTelephonyConnection();
        hostConn.setOriginalConnection(mockOriginalConn);
        return new ImsConference(
                mock(TelecomAccountRegistry.class),
                mock(TelephonyConnectionServiceProxy.class),
                hostConn,
                phoneAccountHandle,
                () -> true,
                new ImsConference.CarrierConfiguration.Builder().build()) {
            @Override
            public boolean isFullConference() {
                return isFullConference;
            }
        };
    }

    @Test
    public void testCreateOutgoingConnection_mmiMergeCommand_flagEnabled_diffPhoneAccount()
            throws Exception {
        setupForCallTest();
        // Enable flag and setup an active call on Phone 0
        doReturn(true).when(mFeatureFlags).limitConferenceSizeViaMmi();
        when(mPhone0.getState()).thenReturn(PhoneConstants.State.OFFHOOK);
        doReturn(PHONE_ACCOUNT_HANDLE_1).when(mPhoneUtilsProxy).makePstnPhoneAccountHandle(mPhone0);
        doReturn(mInternalConnection).when(mPhone0).dial(anyString(), any(), any());

        // Setup a full IMS conference associated with a different phone account (Phone 1)
        ImsConference mockImsConference = createImsConference(PHONE_ACCOUNT_HANDLE_2, true);
        mTestConnectionService.addConference(mockImsConference);

        // When conference belongs to a different phone account, dialing MMI "3" proceeds
        mConnection = mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "3", "TC@2"));
        assertNotNull(mConnection);
        verify(mPhone0).dial(eq("3"), any(), any());
    }

    @Test
    public void testCreateOutgoingConnection_mmiMergeCommand_flagEnabled_conferenceNotFull()
            throws Exception {
        setupForCallTest();
        // Enable flag and setup an active call on Phone 0
        doReturn(true).when(mFeatureFlags).limitConferenceSizeViaMmi();
        when(mPhone0.getState()).thenReturn(PhoneConstants.State.OFFHOOK);
        doReturn(PHONE_ACCOUNT_HANDLE_1).when(mPhoneUtilsProxy).makePstnPhoneAccountHandle(mPhone0);
        doReturn(mInternalConnection).when(mPhone0).dial(anyString(), any(), any());

        // Setup an IMS conference that is NOT full
        ImsConference mockImsConference = createImsConference(PHONE_ACCOUNT_HANDLE_1, false);
        mTestConnectionService.addConference(mockImsConference);

        // When conference is not full, dialing MMI "3" proceeds without failure
        mConnection = mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "3", "TC@2"));
        assertNotNull(mConnection);
        verify(mPhone0).dial(eq("3"), any(), any());
    }

    @Test
    public void testCreateOutgoingConnection_mmiMergeCommand_flagDisabled_conferenceFull()
            throws Exception {
        setupForCallTest();
        // Disable flag and setup an active call on Phone 0
        doReturn(false).when(mFeatureFlags).limitConferenceSizeViaMmi();
        when(mPhone0.getState()).thenReturn(PhoneConstants.State.OFFHOOK);
        doReturn(PHONE_ACCOUNT_HANDLE_1).when(mPhoneUtilsProxy).makePstnPhoneAccountHandle(mPhone0);
        doReturn(mInternalConnection).when(mPhone0).dial(anyString(), any(), any());

        // Setup a full IMS conference matching Phone 0 account
        ImsConference mockImsConference = createImsConference(PHONE_ACCOUNT_HANDLE_1, true);
        mTestConnectionService.addConference(mockImsConference);

        // When flag is disabled, dialing MMI "3" proceeds as before without rejecting
        mConnection = mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "3", "TC@2"));
        assertNotNull(mConnection);
        verify(mPhone0).dial(eq("3"), any(), any());
    }

    @Test
    public void testCreateOutgoingConnection_mmiMergeCommand_flagEnabled_phoneIdle()
            throws Exception {
        setupForCallTest();
        // Enable flag with phone in IDLE state
        doReturn(true).when(mFeatureFlags).limitConferenceSizeViaMmi();
        when(mPhone0.getState()).thenReturn(PhoneConstants.State.IDLE);
        doReturn(PHONE_ACCOUNT_HANDLE_1).when(mPhoneUtilsProxy).makePstnPhoneAccountHandle(mPhone0);
        doReturn(mInternalConnection).when(mPhone0).dial(anyString(), any(), any());

        // Setup a full IMS conference matching Phone 0 account
        ImsConference mockImsConference = createImsConference(PHONE_ACCOUNT_HANDLE_1, true);
        mTestConnectionService.addConference(mockImsConference);

        // When phone is IDLE, "3" is not an in-call merge command and proceeds
        mConnection = mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1, "3", "TC@2"));
        assertNotNull(mConnection);
        verify(mPhone0).dial(eq("3"), any(), any());
    }

    @Test
    public void testIsAvailableForEmergencyCallsNotForCrossSim() {
        Phone mockPhone = Mockito.mock(Phone.class);
        when(mockPhone.getImsRegistrationTech()).thenReturn(
                ImsRegistrationImplBase.REGISTRATION_TECH_CROSS_SIM);
        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY));
        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL));
        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_UNKNOWN));
    }

    /**
     * A private network is data only and has no PSTN interconnect, so it must never be preferred
     * for an emergency call even when it reports IN_SERVICE.
     */
    @Test
    @SmallTest
    public void testIsAvailableForEmergencyCallsNotForPrivateNetwork() {
        Phone privatePhone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setSubscriptionPrivateNetwork(privatePhone, PRIVATE_NETWORK_SUB_ID, true);

        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(privatePhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY));
        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(privatePhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL));
        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(privatePhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_UNKNOWN));
    }

    /**
     * CBRS subscriptions are opportunistic subscriptions, not private networks, so they must keep
     * their existing emergency call behaviour.
     */
    @Test
    @SmallTest
    public void testIsAvailableForEmergencyCallsForCbrsSubscription() {
        Phone cbrsPhone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setSubscriptionPrivateNetwork(cbrsPhone, CBRS_SUB_ID, false);

        assertTrue(mTestConnectionService.isAvailableForEmergencyCalls(cbrsPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY));
        assertTrue(mTestConnectionService.isAvailableForEmergencyCalls(cbrsPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL));
    }

    /**
     * A Phone registered to cross-SIM calling is normally skipped because the sub on the other
     * slot carries the call over cellular. When every other sub is a private network there is no
     * such sub, so the cross-SIM Phone must be retained.
     */
    @Test
    @SmallTest
    public void testIsAvailableForEmergencyCallsCrossSimWithOnlyPrivateNetworkPeers() {
        Phone privatePhone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setSubscriptionPrivateNetwork(privatePhone, PRIVATE_NETWORK_SUB_ID, true);
        Phone crossSimPhone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setSubscriptionPrivateNetwork(crossSimPhone, PUBLIC_SUB_ID, false);
        when(crossSimPhone.getImsRegistrationTech()).thenReturn(
                ImsRegistrationImplBase.REGISTRATION_TECH_CROSS_SIM);
        setPhones(List.of(privatePhone, crossSimPhone));

        assertTrue(mTestConnectionService.isAvailableForEmergencyCalls(crossSimPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY));
    }

    /**
     * A cross-SIM Phone is still skipped when another sub (here a CBRS sub) can carry the call
     * over cellular.
     */
    @Test
    @SmallTest
    public void testIsAvailableForEmergencyCallsCrossSimWithNonPrivateNetworkPeer() {
        Phone cbrsPhone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setSubscriptionPrivateNetwork(cbrsPhone, CBRS_SUB_ID, false);
        Phone crossSimPhone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setSubscriptionPrivateNetwork(crossSimPhone, PUBLIC_SUB_ID, false);
        when(crossSimPhone.getImsRegistrationTech()).thenReturn(
                ImsRegistrationImplBase.REGISTRATION_TECH_CROSS_SIM);
        setPhones(List.of(cbrsPhone, crossSimPhone));

        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(crossSimPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY));
    }

    /**
     * Prerequisites:
     * - MSIM device, slot 0 holds a private network sub and is the default voice sub
     * - Slot 1 holds a public sub which is registered to cross-SIM calling
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 1 phone (b/492151987).
     */
    @Test
    @SmallTest
    public void testPrivateNetworkDefaultVoiceSimNotUsedForEmergencyCall() {
        Phone privatePhone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setSubscriptionPrivateNetwork(privatePhone, PRIVATE_NETWORK_SUB_ID, true);
        Phone crossSimPhone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setSubscriptionPrivateNetwork(crossSimPhone, PUBLIC_SUB_ID, false);
        when(crossSimPhone.getImsRegistrationTech()).thenReturn(
                ImsRegistrationImplBase.REGISTRATION_TECH_CROSS_SIM);
        setPhones(List.of(privatePhone, crossSimPhone));
        setDefaultPhone(privatePhone);
        setupDeviceConfig(privatePhone, crossSimPhone, SLOT_0_PHONE_ID);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(crossSimPhone, resultPhone);
    }

    /**
     * Prerequisites:
     * - Single SIM device whose only sub is a private network
     *
     * Result: getFirstPhoneForEmergencyCall still returns that phone; the private network veto
     * only applies while a better candidate may exist.
     */
    @Test
    @SmallTest
    public void testPrivateNetworkOnlySimStillUsedForEmergencyCall() {
        Phone privatePhone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setSubscriptionPrivateNetwork(privatePhone, PRIVATE_NETWORK_SUB_ID, true);
        setPhones(List.of(privatePhone));
        setDefaultPhone(privatePhone);
        when(mTelephonyManagerProxy.getPhoneCount()).thenReturn(1);
        when(mPhoneFactoryProxy.getPhone(eq(SLOT_0_PHONE_ID))).thenReturn(privatePhone);
        when(mSubscriptionManagerProxy.getDefaultVoicePhoneId()).thenReturn(SLOT_0_PHONE_ID);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(privatePhone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM device, slot 0 holds a private network sub and is the default voice sub
     * - Slot 1 holds a public sub which is cellular out of service and registered to cross-SIM
     *   calling over slot 0 data
     * - Both slots have the same capability
     *
     * Result: getFirstPhoneForEmergencyCall returns the slot 1 phone. No phone is available, so
     * selection falls through to the capability sort, which must not break the tie in favour of
     * the private network sub in slot 0 (b/492151987).
     */
    @Test
    @SmallTest
    public void testPrivateNetworkNotUsedForEmergencyCallWhenCrossSimOutOfService() {
        Phone crossSimPhone = setupPrivateNetworkAndOutOfServiceCrossSimPhones().get(1);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(crossSimPhone, resultPhone);
    }

    /**
     * An opportunistic subscription is data only and must not be preferred for an emergency call
     * even when it reports IN_SERVICE (b/570161069).
     */
    @Test
    @SmallTest
    public void testIsAvailableForEmergencyCallsNotForOpportunisticSubscription() {
        Phone opportunisticPhone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setActiveSubscription(opportunisticPhone, CBRS_SUB_ID, false /*isPrivateNetwork*/,
                true /*isOpportunistic*/);

        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(opportunisticPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY));
        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(opportunisticPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL));
        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(opportunisticPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_UNKNOWN));
    }

    /**
     * A Phone registered to cross-SIM calling is retained when every other active subscription is
     * opportunistic (data only) and cannot carry an emergency call (b/570161069).
     */
    @Test
    @SmallTest
    public void testIsAvailableForEmergencyCallsCrossSimWithOnlyOpportunisticPeers() {
        Phone opportunisticPhone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setActiveSubscription(opportunisticPhone, CBRS_SUB_ID, false /*isPrivateNetwork*/,
                true /*isOpportunistic*/);
        Phone crossSimPhone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setActiveSubscription(crossSimPhone, PUBLIC_SUB_ID, false /*isPrivateNetwork*/,
                false /*isOpportunistic*/);
        when(crossSimPhone.getImsRegistrationTech()).thenReturn(
                ImsRegistrationImplBase.REGISTRATION_TECH_CROSS_SIM);
        setPhones(List.of(opportunisticPhone, crossSimPhone));

        assertTrue(mTestConnectionService.isAvailableForEmergencyCalls(crossSimPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY));
    }

    /**
     * Prerequisites:
     * - MSIM device, slot 0 holds an IN_SERVICE opportunistic data eSIM and is the default voice
     *   slot
     * - Slot 1 holds a public sub which is cellular out of service and registered to cross-SIM
     *   calling over slot 0 data
     * - Both slots have the same capability
     *
     * Result: getFirstPhoneForEmergencyCall returns slot 1 (public cross-SIM phone) rather than
     * breaking the tie in favor of the opportunistic data-only SIM on slot 0 (b/570161069).
     */
    @Test
    @SmallTest
    public void testOpportunisticSimNotUsedForEmergencyCallWhenCrossSimOutOfService() {
        Phone crossSimPhone = setupDataOnlyAndOutOfServiceCrossSimPhones(
                CBRS_SUB_ID, false /*isPrivateNetwork*/, true /*isOpportunistic*/).get(1);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(crossSimPhone, resultPhone);
    }

    /**
     * Prerequisites:
     * - MSIM device, slot 0 holds the default voice primary SIM which is cellular out of service
     *   and not registered to cross-SIM calling
     * - Slot 1 holds an IN_SERVICE opportunistic data eSIM
     *
     * Result: getFirstPhoneForEmergencyCall returns slot 0 (primary voice phone) rather than
     * selecting the IN_SERVICE opportunistic data-only SIM on slot 1 (b/570161069).
     */
    @Test
    @SmallTest
    public void testOpportunisticSimNotUsedForEmergencyCallWhenPrimaryOutOfService() {
        Phone primaryPhone = makeTestPhone(SLOT_0_PHONE_ID,
                ServiceState.STATE_OUT_OF_SERVICE, false /*isEmergencyOnly*/);
        setActiveSubscription(primaryPhone, PUBLIC_SUB_ID, false /*isPrivateNetwork*/,
                false /*isOpportunistic*/);
        Phone opportunisticPhone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setActiveSubscription(opportunisticPhone, CBRS_SUB_ID, false /*isPrivateNetwork*/,
                true /*isOpportunistic*/);
        setPhones(List.of(primaryPhone, opportunisticPhone));
        setupDeviceConfig(primaryPhone, opportunisticPhone, SLOT_0_PHONE_ID);
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        setPhoneRadioAccessFamily(primaryPhone, RadioAccessFamily.RAF_LTE);
        setPhoneRadioAccessFamily(opportunisticPhone, RadioAccessFamily.RAF_LTE);

        Phone resultPhone = mTestConnectionService.getFirstPhoneForEmergencyCall();

        assertEquals(primaryPhone, resultPhone);
    }

    /**
     * A slot without an active subscription cannot carry a call, so it must not count as a
     * non-private peer that forces the cross-SIM Phone to be skipped.
     */
    @Test
    @SmallTest
    public void testIsAvailableForEmergencyCallsCrossSimIgnoresInactivePeerSlot() {
        Phone privatePhone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setSubscriptionPrivateNetwork(privatePhone, PRIVATE_NETWORK_SUB_ID, true);
        Phone crossSimPhone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setSubscriptionPrivateNetwork(crossSimPhone, PUBLIC_SUB_ID, false);
        when(crossSimPhone.getImsRegistrationTech()).thenReturn(
                ImsRegistrationImplBase.REGISTRATION_TECH_CROSS_SIM);
        Phone inactivePhone = makeTestPhone(SLOT_2_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        when(inactivePhone.getSubId()).thenReturn(SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        setPhones(List.of(privatePhone, crossSimPhone, inactivePhone));

        assertTrue(mTestConnectionService.isAvailableForEmergencyCalls(crossSimPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY));
    }

    @Test
    public void testIsAvailableForEmergencyCallsUsingNonTerrestrialNetwork_enableFlag() {
        // Call is not supported while using satellite
        when(mSatelliteController.isInSatelliteModeForCarrierRoaming(any())).thenReturn(true);
        when(mSatelliteController.getCapabilitiesForCarrierRoamingSatelliteMode(any()))
                .thenReturn(List.of(NetworkRegistrationInfo.SERVICE_TYPE_DATA));
        Phone mockPhone = Mockito.mock(Phone.class);
        ServiceState ss = new ServiceState();
        ss.setEmergencyOnly(true);
        ss.setState(ServiceState.STATE_EMERGENCY_ONLY);
        when(mockPhone.getServiceState()).thenReturn(ss);
        when(mPhoneFactoryProxy.getPhones()).thenReturn(new Phone[] {mockPhone});

        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY));
        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL));
        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_UNKNOWN));
    }

    @Test
    public void testIsAvailableForEmergencyCallsUsingNTN_CellularAvailable() {
        // Call is not supported while using satellite
        when(mSatelliteController.isInSatelliteModeForCarrierRoaming(any())).thenReturn(true);
        when(mSatelliteController.getCapabilitiesForCarrierRoamingSatelliteMode(any()))
                .thenReturn(List.of(NetworkRegistrationInfo.SERVICE_TYPE_DATA));

        Phone mockPhone = Mockito.mock(Phone.class);
        ServiceState ss = new ServiceState();
        ss.setEmergencyOnly(true);
        ss.setState(ServiceState.STATE_EMERGENCY_ONLY);
        when(mockPhone.getServiceState()).thenReturn(ss);

        // Phone2 is in limited service
        Phone mockPhone2 = Mockito.mock(Phone.class);
        ServiceState ss2 = new ServiceState();
        ss2.setEmergencyOnly(true);
        ss2.setState(ServiceState.STATE_EMERGENCY_ONLY);
        when(mockPhone2.getServiceState()).thenReturn(ss2);

        Phone[] phones = {mockPhone, mockPhone2};
        when(mPhoneFactoryProxy.getPhones()).thenReturn(phones);

        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY));
        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL));
        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_UNKNOWN));
    }

    @Test
    public void testIsAvailableForEmergencyCallsUsingNTN_CellularNotAvailable() {
        // Call is not supported while using satellite
        when(mSatelliteController.isInSatelliteModeForCarrierRoaming(any())).thenReturn(true);
        when(mSatelliteController.getCapabilitiesForCarrierRoamingSatelliteMode(any()))
                .thenReturn(List.of(NetworkRegistrationInfo.SERVICE_TYPE_DATA));

        NetworkRegistrationInfo nri = new NetworkRegistrationInfo.Builder()
                .setIsNonTerrestrialNetwork(true)
                .setAvailableServices(List.of(NetworkRegistrationInfo.SERVICE_TYPE_DATA))
                .build();
        Phone mockPhone = Mockito.mock(Phone.class);
        ServiceState ss = new ServiceState();
        ss.addNetworkRegistrationInfo(nri);
        ss.setEmergencyOnly(true);
        ss.setState(ServiceState.STATE_EMERGENCY_ONLY);
        when(mockPhone.getServiceState()).thenReturn(ss);

        // Phone2 is out of service
        Phone mockPhone2 = Mockito.mock(Phone.class);
        ServiceState ss2 = new ServiceState();
        ss2.setEmergencyOnly(false);
        ss2.setState(ServiceState.STATE_OUT_OF_SERVICE);
        when(mockPhone2.getServiceState()).thenReturn(ss2);

        Phone[] phones = {mockPhone, mockPhone2};
        when(mPhoneFactoryProxy.getPhones()).thenReturn(phones);

        assertTrue(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY));
        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL));
        assertTrue(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_UNKNOWN));
    }

    @Test
    public void testIsAvailableForEmergencyCallsForEmergencyRoutingInEmergencyOnly() {
        ServiceState mockService = Mockito.mock(ServiceState.class);
        when(mockService.isEmergencyOnly()).thenReturn(true);
        when(mockService.getState()).thenReturn(ServiceState.STATE_EMERGENCY_ONLY);

        Phone mockPhone = Mockito.mock(Phone.class);
        when(mockPhone.getImsRegistrationTech()).thenReturn(
                ImsRegistrationImplBase.REGISTRATION_TECH_LTE);
        when(mockPhone.getServiceState()).thenReturn(mockService);

        assertTrue(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY));
        assertFalse(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL));
        assertTrue(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_UNKNOWN));
    }

    @Test
    public void testIsAvailableForEmergencyCallsForEmergencyRoutingInService() {
        ServiceState mockService = Mockito.mock(ServiceState.class);
        when(mockService.isEmergencyOnly()).thenReturn(false);
        when(mockService.getState()).thenReturn(ServiceState.STATE_IN_SERVICE);

        Phone mockPhone = Mockito.mock(Phone.class);
        when(mockPhone.getImsRegistrationTech()).thenReturn(
                ImsRegistrationImplBase.REGISTRATION_TECH_LTE);
        when(mockPhone.getServiceState()).thenReturn(mockService);

        assertTrue(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY));
        assertTrue(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL));
        assertTrue(mTestConnectionService.isAvailableForEmergencyCalls(mockPhone,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_UNKNOWN));
    }

    /**
     * Verify that is the carrier config indicates that the carrier does not prefer to use an in
     * service sim for a normal routed emergency call that we'll get no result.
     */
    @Test
    public void testGetPhoneForNormalRoutedEmergencyCallWhenCarrierDoesntSupport() {
        ServiceState mockService = Mockito.mock(ServiceState.class);
        when(mockService.isEmergencyOnly()).thenReturn(false);
        when(mockService.getState()).thenReturn(ServiceState.STATE_IN_SERVICE);

        Phone mockPhone = Mockito.mock(Phone.class);
        when(mockPhone.shouldPreferInServiceSimForNormalRoutedEmergencyCall()).thenReturn(
                false);
        setupMockEmergencyNumbers(mockPhone, List.of(MOCK_NORMAL_NUMBER));
        when(mPhoneFactoryProxy.getPhones()).thenReturn(new Phone[] {mockPhone});

        assertNull(mTestConnectionService.getPhoneForNormalRoutedEmergencyCall(
                NORMAL_ROUTED_EMERGENCY_NUMBER));
    }

    /**
     * Verify that is the carrier config indicates that the carrier prefers to use an in service sim
     * for a normal routed emergency call that we'll get the in service sim that supports it.
     */
    @Test
    public void testGetPhoneForNormalRoutedEmergencyCallWhenCarrierDoesSupport() {
        ServiceState mockService = Mockito.mock(ServiceState.class);
        when(mockService.isEmergencyOnly()).thenReturn(false);
        when(mockService.getState()).thenReturn(ServiceState.STATE_IN_SERVICE);

        Phone mockPhone = Mockito.mock(Phone.class);
        when(mockPhone.shouldPreferInServiceSimForNormalRoutedEmergencyCall()).thenReturn(
                true);
        when(mockPhone.getServiceState()).thenReturn(mockService);
        setupMockEmergencyNumbers(mockPhone, List.of(MOCK_NORMAL_NUMBER));
        when(mPhoneFactoryProxy.getPhones()).thenReturn(new Phone[] {mockPhone});

        assertEquals(mockPhone,
                mTestConnectionService.getPhoneForNormalRoutedEmergencyCall(
                        NORMAL_ROUTED_EMERGENCY_NUMBER));
    }

    /**
     * Verify where there are two sims, one in limited service, and another in full service, if the
     * carrier prefers to use an in-service sim, we choose the in-service sim.
     */
    @Test
    public void testGetPhoneForNormalRoutedEmergencyCallWhenCarrierDoesSupportMultiSim() {
        ServiceState mockInService = Mockito.mock(ServiceState.class);
        when(mockInService.isEmergencyOnly()).thenReturn(false);
        when(mockInService.getState()).thenReturn(ServiceState.STATE_IN_SERVICE);
        ServiceState mockLimitedService = Mockito.mock(ServiceState.class);
        when(mockLimitedService.isEmergencyOnly()).thenReturn(true);
        when(mockLimitedService.getState()).thenReturn(ServiceState.STATE_EMERGENCY_ONLY);

        Phone mockInservicePhone = Mockito.mock(Phone.class);
        when(mockInservicePhone.shouldPreferInServiceSimForNormalRoutedEmergencyCall()).thenReturn(
                true);
        when(mockInservicePhone.getServiceState()).thenReturn(mockInService);
        setupMockEmergencyNumbers(mockInservicePhone, List.of(MOCK_NORMAL_NUMBER));

        Phone mockLimitedServicePhone = Mockito.mock(Phone.class);
        when(mockLimitedServicePhone.shouldPreferInServiceSimForNormalRoutedEmergencyCall())
                .thenReturn(true);
        when(mockLimitedServicePhone.getServiceState()).thenReturn(mockLimitedService);
        setupMockEmergencyNumbers(mockLimitedServicePhone, List.of(MOCK_NORMAL_NUMBER));

        when(mPhoneFactoryProxy.getPhones()).thenReturn(new Phone[] {mockLimitedServicePhone,
                mockInservicePhone});

        assertEquals(mockInservicePhone,
                mTestConnectionService.getPhoneForNormalRoutedEmergencyCall(
                        NORMAL_ROUTED_EMERGENCY_NUMBER));
    }

    /**
     * Verify where there are two sims, we choose the sim in emergency callback mode for the
     * next emergency call.
     */
    @Test
    public void testGetPhoneInEmergencyCallbackModeMultiSim() {
        Phone mockPhone1 = Mockito.mock(Phone.class);
        Phone mockPhone2 = Mockito.mock(Phone.class);

        when(mPhoneFactoryProxy.getPhones()).thenReturn(
                new Phone[] {mockPhone1, mockPhone2});

        doReturn(false).when(mEmergencyStateTracker).isInEcm(eq(mockPhone1));
        doReturn(true).when(mEmergencyStateTracker).isInEcm(eq(mockPhone2));

        // Only applicable for AP domain seleciton service
        assertNull(mTestConnectionService.getPhoneInEmergencyCallbackMode());

        doReturn(true).when(mDomainSelectionResolver).isDomainSelectionSupported();

        assertEquals(mockPhone2,
                mTestConnectionService.getPhoneInEmergencyCallbackMode());
    }

    @Test
    public void testDomainSelectionEmergencyCallFailed_nonEmergencyNumber() throws Exception {
        setupForCallTest();

        int selectedDomain = DOMAIN_PS;

        setupForDialForDomainSelection(mPhone0, selectedDomain, true);

        CompletableFuture<Integer> future = new CompletableFuture<>();
        doReturn(future).when(mEmergencyCallDomainSelectionConnection)
                .createEmergencyConnection(any(), any());

        mTestConnectionService.onCreateOutgoingConnection(PHONE_ACCOUNT_HANDLE_1,
                createConnectionRequest(PHONE_ACCOUNT_HANDLE_1,
                        TEST_EMERGENCY_NUMBER, TELECOM_CALL_ID1));

        verify(mEmergencyCallDomainSelectionConnection).createEmergencyConnection(any(), any());

        // Dialed emergency number is recognized as a non-emergency number.
        doReturn(false).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());

        TelephonyConnection c = mTestConnectionService.getEmergencyConnection();
        // domain selection has completed
        future.complete(selectedDomain);

        // verify that dialing is discarded
        verify(mPhone0, never()).dial(anyString(), any(), any());
        verify(mEmergencyCallDomainSelectionConnection).cancelSelection();
        verify(mEmergencyStateTracker).endCall(any());
        assertEquals(c.getDisconnectCause().getCode(), DisconnectCause.ERROR);
    }

    @Test
    public void testAddConnectionToConferenceController_nullPhone_doesNotThrowNpe() {
        SimpleTelephonyConnection connection = new SimpleTelephonyConnection();
        com.android.internal.telephony.Connection originalConnection =
                mock(com.android.internal.telephony.Connection.class);
        Call mockCall = mock(Call.class);
        when(mockCall.getPhone()).thenReturn(null);
        when(originalConnection.getCall()).thenReturn(mockCall);
        connection.setOriginalConnection(originalConnection);

        // When phone is null (connection died), method should return early without throwing NPE
        mTestConnectionService.addConnectionToConferenceController(connection);

        // Verify connection was never added to conference controller
        assertFalse(mTestConnectionService.getAllConnections().contains(connection));
    }

    @Test
    public void testAddConnectionToConferenceController_gsmPhone_success() {
        SimpleTelephonyConnection connection = new SimpleTelephonyConnection();
        com.android.internal.telephony.Connection originalConnection =
                mock(com.android.internal.telephony.Connection.class);
        Call mockCall = mock(Call.class);
        Phone mockPhone = mock(Phone.class);
        when(mockPhone.getPhoneType()).thenReturn(TelephonyManager.PHONE_TYPE_GSM);
        when(mockCall.getPhone()).thenReturn(mockPhone);
        when(originalConnection.getCall()).thenReturn(mockCall);
        connection.setOriginalConnection(originalConnection);

        mTestConnectionService.addConnectionToConferenceController(connection);
        // Method completes normally and routes GSM connection to telephony conference controller
        verify(mockPhone).getPhoneType();
    }

    private void applyRadioCapability(String capability) throws Exception {
        RadioInterfaceCapabilityController radioController = mock(
                RadioInterfaceCapabilityController.class);
        replaceInstance(RadioInterfaceCapabilityController.class, "sInstance", null,
                radioController);
        doReturn(new HashSet<>(Arrays.asList(capability))).when(radioController).getCapabilities();
    }

    private void setupMockEmergencyNumbers(Phone mockPhone, List<EmergencyNumber> numbers) {
        EmergencyNumberTracker emergencyNumberTracker = Mockito.mock(EmergencyNumberTracker.class);
        // Yuck.  There should really be a fake emergency number class which makes it easy to inject
        // the numbers for testing.
        ArrayMap<String, List<EmergencyNumber>> numbersMap = new ArrayMap<>();
        for (EmergencyNumber number : numbers) {
            when(emergencyNumberTracker.getEmergencyNumber(eq(number.getNumber())))
                    .thenReturn(number);
            if (!numbersMap.containsKey(number.getNumber())) {
                numbersMap.put(number.getNumber(), new ArrayList<>());
            }
            numbersMap.get(number.getNumber()).add(number);
        }
        // Double yuck.
        for (Map.Entry<String, List<EmergencyNumber>> entry : numbersMap.entrySet()) {
            when(emergencyNumberTracker.getEmergencyNumbers(eq(entry.getKey()))).thenReturn(
                    entry.getValue());
        }
        when(mockPhone.getEmergencyNumberTracker()).thenReturn(emergencyNumberTracker);
    }

    private void setupForDialForDomainSelection(Phone mockPhone, int domain, boolean isEmergency) {
        if (isEmergency) {
            doReturn(mEmergencyCallDomainSelectionConnection).when(mDomainSelectionResolver)
                    .getDomainSelectionConnection(any(), anyInt(), eq(true));
            doReturn(CompletableFuture.completedFuture(domain))
                    .when(mEmergencyCallDomainSelectionConnection)
                    .createEmergencyConnection(any(), any());
            doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());
        } else {
            doReturn(mNormalCallDomainSelectionConnection).when(mDomainSelectionResolver)
                    .getDomainSelectionConnection(any(), eq(SELECTOR_TYPE_CALLING), eq(false));
            doReturn(CompletableFuture.completedFuture(domain))
                    .when(mNormalCallDomainSelectionConnection)
                    .createNormalConnection(any(), any());
            doReturn(false).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());
        }

        doReturn(true).when(mDomainSelectionResolver).isDomainSelectionSupported();
        doReturn(mImsPhone).when(mockPhone).getImsPhone();
    }

    private Phone setupConnectionServiceInApmForDomainSelection(boolean normalRouting) {
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(TEST_ADDRESS)
                .build();
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_POWER_OFF,
                false /*isEmergencyOnly*/);
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_POWER_OFF,
                false /*isEmergencyOnly*/);
        doReturn(GSM_PHONE).when(testPhone0).getPhoneType();
        doReturn(GSM_PHONE).when(testPhone1).getPhoneType();
        List<Phone> phones = new ArrayList<>(2);
        doReturn(false).when(testPhone0).isRadioOn();
        doReturn(false).when(testPhone1).isRadioOn();
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        setupDeviceConfig(testPhone0, testPhone1, 0);
        setupForDialForDomainSelection(testPhone0, DOMAIN_CS, false);

        EmergencyNumber emergencyNumber;
        if (normalRouting) {
            emergencyNumber = new EmergencyNumber(TEST_ADDRESS.getSchemeSpecificPart(), "", "",
                    EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_UNSPECIFIED,
                    Collections.emptyList(),
                    EmergencyNumber.EMERGENCY_NUMBER_SOURCE_DATABASE,
                    EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL);
        } else {
            emergencyNumber = setupEmergencyNumber(TEST_ADDRESS);
        }
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(anyString());
        doReturn(emergencyNumber).when(mEmergencyNumberTracker).getEmergencyNumber(anyString());
        doReturn(Arrays.asList(emergencyNumber)).when(mEmergencyNumberTracker).getEmergencyNumbers(
                anyString());
        doReturn(2).when(mTelephonyManagerProxy).getPhoneCount();

        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);
        assertNotNull("test connection was not set up correctly.", mConnection);

        return testPhone0;
    }

    private TestTelephonyConnection setupForReDialForDomainSelection(
            Phone mockPhone, int domain, int preciseDisconnectCause,
            int disconnectCause, boolean fromEmergency) throws Exception {
        TestTelephonyConnection c = new TestTelephonyConnection();
        try {
            if (fromEmergency) {
                doReturn(CompletableFuture.completedFuture(domain))
                        .when(mEmergencyCallDomainSelectionConnection)
                        .reselectDomain(any());
                replaceInstance(TelephonyConnectionService.class,
                        "mEmergencyCallDomainSelectionConnection",
                        mTestConnectionService, mEmergencyCallDomainSelectionConnection);
                replaceInstance(TelephonyConnectionService.class, "mEmergencyConnection",
                        mTestConnectionService, c);
            } else {
                doReturn(CompletableFuture.completedFuture(domain))
                        .when(mNormalCallDomainSelectionConnection).reselectDomain(any());
                replaceInstance(TelephonyConnectionService.class, "mDomainSelectionConnection",
                        mTestConnectionService, mNormalCallDomainSelectionConnection);
            }
        } catch (Exception e) {
            // This shouldn't happen
            fail();
        }

        doReturn(true).when(mDomainSelectionResolver).isDomainSelectionSupported();

        c.setTelecomCallId(TELECOM_CALL_ID1);
        c.setMockPhone(mockPhone);
        c.setAddress(TEST_ADDRESS, TelecomManager.PRESENTATION_ALLOWED);

        Connection oc = c.getOriginalConnection();
        doReturn(disconnectCause).when(oc).getDisconnectCause();
        doReturn(preciseDisconnectCause).when(oc).getPreciseDisconnectCause();

        return c;
    }

    private void setupImsPhoneCall(Phone mockPhone, Call.State state, boolean rttEnabled) {
        doReturn(mImsPhone).when(mockPhone).getImsPhone();
        doReturn(mContext).when(mImsPhone).getContext();
        doReturn(mImsPhone).when(mImsPhoneCall).getPhone();
        doReturn(mImsPhoneCall).when(mImsPhoneConnection).getCall();
        doReturn(PhoneConstants.PHONE_TYPE_IMS).when(mImsPhoneConnection).getPhoneType();
        doReturn(rttEnabled).when(mImsPhoneConnection).isRttEnabledForCall();

        doReturn(state).when(mImsPhoneCall).getState();
        doReturn(state).when(mImsPhoneConnection).getState();
    }

    private SimpleTelephonyConnection createTestConnection(PhoneAccountHandle handle,
            int properties, boolean isEmergency) {
        SimpleTelephonyConnection connection = new SimpleTelephonyConnection();
        connection.setShouldTreatAsEmergencyCall(isEmergency);
        connection.setConnectionProperties(properties);
        connection.setPhoneAccountHandle(handle);
        return connection;
    }

    private SimpleConference createTestConference(PhoneAccountHandle handle, int properties) {
        SimpleConference conference = new SimpleConference(handle);
        conference.setConnectionProperties(properties);
        return conference;
    }

    /**
     * Setup the mess of mocks for {@link #testSecondCallSameSubWontDisconnect()} and
     * {@link #testIncomingDoesntRequestDisconnect()}.
     */
    private void setupForCallTest() {
        // Setup a bunch of stuff.  Blech.
        mTestConnectionService.setReadyForTest();
        mPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        when(mCall.getState()).thenReturn(Call.State.INCOMING);
        when(mCall.getPhone()).thenReturn(mPhone0);
        when(mPhone0.getRingingCall()).thenReturn(mCall);
        mPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        when(mCall2.getPhone()).thenReturn(mPhone1);
        List<Phone> phones = new ArrayList<>(2);
        doReturn(true).when(mPhone0).isRadioOn();
        doReturn(true).when(mPhone1).isRadioOn();
        doReturn(GSM_PHONE).when(mPhone0).getPhoneType();
        doReturn(GSM_PHONE).when(mPhone1).getPhoneType();
        phones.add(mPhone0);
        phones.add(mPhone1);
        setPhones(phones);
        when(mPhoneUtilsProxy.getSubIdForPhoneAccountHandle(eq(PHONE_ACCOUNT_HANDLE_1)))
                .thenReturn(0);
        when(mSubscriptionManagerProxy.getPhoneId(0)).thenReturn(0);
        when(mPhoneFactoryProxy.getPhone(eq(0))).thenReturn(mPhone0);
        when(mPhoneUtilsProxy.getSubIdForPhoneAccountHandle(eq(PHONE_ACCOUNT_HANDLE_2)))
                .thenReturn(1);
        when(mSubscriptionManagerProxy.getPhoneId(1)).thenReturn(1);
        when(mPhoneFactoryProxy.getPhone(eq(1))).thenReturn(mPhone1);
        setupDeviceConfig(mPhone0, mPhone1, 1);

        when(mInternalConnection.getCall()).thenReturn(mCall);
        when(mInternalConnection.getState()).thenReturn(Call.State.ACTIVE);
        when(mInternalConnection2.getCall()).thenReturn(mCall2);
        when(mInternalConnection2.getState()).thenReturn(Call.State.WAITING);
    }

    /**
     * Set up a mock MSIM device with TEST_ADDRESS set as an emergency number.
     * @param isRoaming whether it is roaming
     * @param setOperatorName whether operator name needs to set
     * @param operatorNameLongName the operator long name if needs to set
     * @param operatorNameShortName the operator short name if needs to set
     * @param operatorNameNumeric the operator numeric name if needs to set
     * @return the Phone associated with slot 0.
     */
    private Phone setupConnectionServiceForDelayDial(boolean isRoaming, boolean setOperatorName,
            String operatorNameLongName, String operatorNameShortName,
                    String operatorNameNumeric) {
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(TEST_ADDRESS)
                .build();
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        List<Phone> phones = new ArrayList<>(2);
        doReturn(true).when(testPhone0).isRadioOn();
        doReturn(true).when(testPhone1).isRadioOn();
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        setupDeviceConfig(testPhone0, testPhone1, 1);
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(
                TEST_ADDRESS.getSchemeSpecificPart());
        HashMap<Integer, List<EmergencyNumber>> emergencyNumbers = new HashMap<>(1);
        List<EmergencyNumber> numbers = new ArrayList<>();
        numbers.add(setupEmergencyNumber(TEST_ADDRESS));
        emergencyNumbers.put(0 /*subId*/, numbers);
        doReturn(emergencyNumbers).when(mTelephonyManagerProxy).getCurrentEmergencyNumberList();
        doReturn(2).when(mTelephonyManagerProxy).getPhoneCount();
        testPhone0.getServiceState().setRoaming(isRoaming);
        if (setOperatorName) {
            testPhone0.getServiceState().setOperatorName(operatorNameLongName,
                    operatorNameShortName, operatorNameNumeric);
        }
        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);
        assertNotNull("test connection was not set up correctly.", mConnection);
        return testPhone0;
    }

    /**
     * Set up a mock MSIM device with TEST_ADDRESS set as an emergency number in airplane mode.
     * @return the Phone associated with slot 0.
     */
    private Phone setupConnectionServiceInApm() {
        ConnectionRequest connectionRequest = new ConnectionRequest.Builder()
                .setAccountHandle(PHONE_ACCOUNT_HANDLE_1)
                .setAddress(TEST_ADDRESS)
                .build();
        Phone testPhone0 = makeTestPhone(0 /*phoneId*/, ServiceState.STATE_POWER_OFF,
                false /*isEmergencyOnly*/);
        Phone testPhone1 = makeTestPhone(1 /*phoneId*/, ServiceState.STATE_POWER_OFF,
                false /*isEmergencyOnly*/);
        doReturn(GSM_PHONE).when(testPhone0).getPhoneType();
        doReturn(GSM_PHONE).when(testPhone1).getPhoneType();
        List<Phone> phones = new ArrayList<>(2);
        doReturn(false).when(testPhone0).isRadioOn();
        doReturn(false).when(testPhone1).isRadioOn();
        phones.add(testPhone0);
        phones.add(testPhone1);
        setPhones(phones);
        setupHandleToPhoneMap(PHONE_ACCOUNT_HANDLE_1, testPhone0);
        setupDeviceConfig(testPhone0, testPhone1, 0);
        doReturn(true).when(mTelephonyManagerProxy).isCurrentEmergencyNumber(
                TEST_ADDRESS.getSchemeSpecificPart());
        HashMap<Integer, List<EmergencyNumber>> emergencyNumbers = new HashMap<>(1);
        List<EmergencyNumber> numbers = new ArrayList<>();
        numbers.add(setupEmergencyNumber(TEST_ADDRESS));
        emergencyNumbers.put(0 /*subId*/, numbers);
        doReturn(emergencyNumbers).when(mTelephonyManagerProxy).getCurrentEmergencyNumberList();
        doReturn(2).when(mTelephonyManagerProxy).getPhoneCount();

        mConnection = mTestConnectionService.onCreateOutgoingConnection(
                PHONE_ACCOUNT_HANDLE_1, connectionRequest);
        assertNotNull("test connection was not set up correctly.", mConnection);

        return testPhone0;
    }

    private EmergencyNumber setupEmergencyNumber(Uri address) {
        return new EmergencyNumber(address.getSchemeSpecificPart(), "", "",
        EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_UNSPECIFIED,
        Collections.emptyList(),
        EmergencyNumber.EMERGENCY_NUMBER_SOURCE_SIM,
        EmergencyNumber.EMERGENCY_CALL_ROUTING_EMERGENCY);
    }

    private void setupHandleToPhoneMap(PhoneAccountHandle handle, Phone phone) {
        // The specified handle has an id which is subID
        doReturn(Integer.parseInt(handle.getId())).when(mPhoneUtilsProxy)
                .getSubIdForPhoneAccountHandle(eq(handle));
        // The specified sub id in the passed handle will correspond to the phone's phone id.
        doReturn(phone.getPhoneId()).when(mSubscriptionManagerProxy)
                .getPhoneId(eq(Integer.parseInt(handle.getId())));
        int phoneId = phone.getPhoneId();
        doReturn(phone).when(mPhoneFactoryProxy).getPhone(eq(phoneId));
    }

    private AsyncResult getSuppServiceNotification(int notificationType, int code) {
        SuppServiceNotification notification = new SuppServiceNotification();
        notification.notificationType = notificationType;
        notification.code = code;
        return new AsyncResult(null, notification, null);
    }

    private Phone makeTestPhone(int phoneId, int serviceState, boolean isEmergencyOnly) {
        Phone phone = mock(Phone.class);
        ServiceState testServiceState = new ServiceState();
        testServiceState.setState(serviceState);
        testServiceState.setEmergencyOnly(isEmergencyOnly);
        when(phone.getContext()).thenReturn(mContext);
        when(phone.getServiceState()).thenReturn(testServiceState);
        when(phone.getPhoneId()).thenReturn(phoneId);
        when(phone.getDefaultPhone()).thenReturn(phone);
        when(phone.getEmergencyNumberTracker()).thenReturn(mEmergencyNumberTracker);
        when(phone.getServiceStateTracker()).thenReturn(mSST);
        doNothing().when(phone).registerForPreciseCallStateChanged(any(Handler.class), anyInt(),
                any(Object.class));
        when(mEmergencyNumberTracker.getEmergencyNumber(anyString())).thenReturn(null);
        return phone;
    }

    // Setup 2 SIM device
    private void setupDeviceConfig(Phone slot0Phone, Phone slot1Phone, int defaultVoicePhoneId) {
        when(mTelephonyManagerProxy.getPhoneCount()).thenReturn(2);
        when(mTelephonyManagerProxy.isConcurrentCallsPossible()).thenReturn(false);
        when(mSubscriptionManagerProxy.getDefaultVoicePhoneId()).thenReturn(defaultVoicePhoneId);
        when(mPhoneFactoryProxy.getPhone(eq(SLOT_0_PHONE_ID))).thenReturn(slot0Phone);
        when(mPhoneFactoryProxy.getPhone(eq(SLOT_1_PHONE_ID))).thenReturn(slot1Phone);
    }

    private void setDefaultDataPhoneId(int defaultDataPhoneId) {
        when(mSubscriptionManagerProxy.getDefaultDataPhoneId()).thenReturn(defaultDataPhoneId);
    }

    private void setPhoneRadioAccessFamily(Phone phone, int radioAccessFamily) {
        when(phone.getRadioAccessFamily()).thenReturn(radioAccessFamily);
    }

    private void setEmergencySmsMode(Phone phone, boolean isInEmergencySmsMode) {
        when(phone.isInEmergencySmsMode()).thenReturn(isInEmergencySmsMode);
    }

    private void setPhoneSlotState(int slotId, int slotState) {
        when(mSubscriptionManagerProxy.getSimStateForSlotIdx(slotId)).thenReturn(slotState);
    }

    private void setDefaultPhone(Phone phone) {
        when(mPhoneFactoryProxy.getDefaultPhone()).thenReturn(phone);
    }

    private void setPhones(List<Phone> phones) {
        when(mPhoneFactoryProxy.getPhones()).thenReturn(phones.toArray(new Phone[phones.size()]));
        when(mPhoneFactoryProxy.getDefaultPhone()).thenReturn(phones.get(0));
    }

    /** Associates {@code phone} with an active subscription with the given NPN state. */
    private void setSubscriptionPrivateNetwork(Phone phone, int subId, boolean isPrivateNetwork) {
        setActiveSubscription(phone, subId, isPrivateNetwork, false /*isOpportunistic*/);
    }

    /**
     * Associates {@code phone} with an active subscription with the given NPN and opportunistic
     * states.
     */
    private void setActiveSubscription(
            Phone phone, int subId, boolean isPrivateNetwork, boolean isOpportunistic) {
        when(phone.getSubId()).thenReturn(subId);
        SubscriptionInfo info = mock(SubscriptionInfo.class);
        when(info.isPrivateNetwork()).thenReturn(isPrivateNetwork);
        when(info.isOpportunistic()).thenReturn(isOpportunistic);
        when(mSubscriptionManagerProxy.getActiveSubscriptionInfo(subId)).thenReturn(info);
    }

    /**
     * Sets up slot 0 as the default voice private network sub and slot 1 as a public sub that is
     * cellular out of service and registered to cross-SIM calling. Both slots have the same
     * capability.
     *
     * @return the slot 0 private network phone followed by the slot 1 cross-SIM phone
     */
    private List<Phone> setupPrivateNetworkAndOutOfServiceCrossSimPhones() {
        return setupDataOnlyAndOutOfServiceCrossSimPhones(
                PRIVATE_NETWORK_SUB_ID, true /*isPrivateNetwork*/, false /*isOpportunistic*/);
    }

    /**
     * Sets up slot 0 as the default voice data-only sub (NPN or opportunistic) and slot 1 as a
     * public sub that is cellular out of service and registered to cross-SIM calling. Both slots
     * have the same capability.
     *
     * @return the slot 0 data-only phone followed by the slot 1 cross-SIM phone
     */
    private List<Phone> setupDataOnlyAndOutOfServiceCrossSimPhones(
            int dataOnlySubId, boolean isPrivateNetwork, boolean isOpportunistic) {
        Phone dataOnlyPhone = makeTestPhone(SLOT_0_PHONE_ID, ServiceState.STATE_IN_SERVICE,
                false /*isEmergencyOnly*/);
        setActiveSubscription(dataOnlyPhone, dataOnlySubId, isPrivateNetwork, isOpportunistic);
        Phone crossSimPhone = makeTestPhone(SLOT_1_PHONE_ID, ServiceState.STATE_OUT_OF_SERVICE,
                false /*isEmergencyOnly*/);
        setActiveSubscription(crossSimPhone, PUBLIC_SUB_ID, false /*isPrivateNetwork*/,
                false /*isOpportunistic*/);
        when(crossSimPhone.getImsRegistrationTech()).thenReturn(
                ImsRegistrationImplBase.REGISTRATION_TECH_CROSS_SIM);
        setPhones(List.of(dataOnlyPhone, crossSimPhone));
        setupDeviceConfig(dataOnlyPhone, crossSimPhone, SLOT_0_PHONE_ID);
        setPhoneSlotState(SLOT_0_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        setPhoneSlotState(SLOT_1_PHONE_ID, TelephonyManager.SIM_STATE_READY);
        setPhoneRadioAccessFamily(dataOnlyPhone, RadioAccessFamily.RAF_LTE);
        setPhoneRadioAccessFamily(crossSimPhone, RadioAccessFamily.RAF_LTE);
        return List.of(dataOnlyPhone, crossSimPhone);
    }

    private void setPhonesDialConnection(Phone phone, Connection c) {
        try {
            when(phone.dial(anyString(), any(), any())).thenReturn(c);
        } catch (CallStateException e) {
            // this shouldn't happen
            fail();
        }
    }

    private ConnectionRequest createConnectionRequest(
            PhoneAccountHandle accountHandle, String address, String callId) {
        return new ConnectionRequest.Builder()
                .setAccountHandle(accountHandle)
                .setAddress(Uri.parse("tel:" + address))
                .setExtras(new Bundle())
                .setTelecomCallId(callId)
                .build();
    }

    private Executor getExecutor() {
        return Runnable::run;
    }

    private ConnectionRequest createRttConnectionRequest(
            PhoneAccountHandle accountHandle, String address, String callId) throws Exception {
        ParcelFileDescriptor[] pipe1 = ParcelFileDescriptor.createPipe();
        ParcelFileDescriptor[] pipe2 = ParcelFileDescriptor.createPipe();
        return new ConnectionRequest.Builder()
                .setAccountHandle(accountHandle)
                .setAddress(Uri.parse("tel:" + address))
                .setExtras(new Bundle())
                .setTelecomCallId(callId)
                .setRttPipeFromInCall(pipe1[0])
                .setRttPipeToInCall(pipe2[0])
                .build();
    }

    /**
     * Verifies that when an incoming call requests RTT and the underlying IMS call is null
     * (e.g. race condition where the call was disconnected), no NullPointerException is thrown.
     */
    @Test
    @SmallTest
    public void testHandleIncomingRtt_nullImsCall_doesNotCrash() throws Exception {
        setupForCallTest();
        setupImsPhoneCall(mPhone0, Call.State.INCOMING, true);
        doReturn(null).when(mImsPhoneConnection).getImsCall();
        doReturn("16505551212").when(mImsPhoneConnection).getAddress();
        when(mCall.getLatestConnection()).thenReturn(mImsPhoneConnection);

        ConnectionRequest request = createRttConnectionRequest(
                PHONE_ACCOUNT_HANDLE_1, "16505551212", "TC@RTT_NULL");

        android.telecom.Connection connection =
                mTestConnectionService.onCreateIncomingConnection(PHONE_ACCOUNT_HANDLE_1, request);

        assertNotNull(connection);
        verify(mImsPhoneConnection).setCurrentRttTextStream(eq(request.getRttTextStream()));
    }

    /**
     * Verifies that when an incoming call requests RTT and the underlying IMS call is active,
     * setAnswerWithRtt is invoked on the ImsCall.
     */
    @Test
    @SmallTest
    public void testHandleIncomingRtt_validImsCall_setsAnswerWithRtt() throws Exception {
        setupForCallTest();
        setupImsPhoneCall(mPhone0, Call.State.INCOMING, true);
        ImsCall mockImsCall = mock(ImsCall.class);
        doReturn(mockImsCall).when(mImsPhoneConnection).getImsCall();
        doReturn("16505551212").when(mImsPhoneConnection).getAddress();
        when(mCall.getLatestConnection()).thenReturn(mImsPhoneConnection);

        ConnectionRequest request = createRttConnectionRequest(
                PHONE_ACCOUNT_HANDLE_1, "16505551212", "TC@RTT_VALID");

        android.telecom.Connection connection =
                mTestConnectionService.onCreateIncomingConnection(PHONE_ACCOUNT_HANDLE_1, request);

        assertNotNull(connection);
        verify(mImsPhoneConnection).setCurrentRttTextStream(eq(request.getRttTextStream()));
        verify(mockImsCall).setAnswerWithRtt();
    }

    /**
     * Verifies that when phone type changes during emergency call reconnect and the flag is
     * enabled, the replacement connection is added before placing the outgoing connection
     * and the original connection is disconnected.
     */
    @Test
    @SmallTest
    @EnableFlags(Flags.FLAG_ADD_EXISTING_CONNECTION_BEFORE_PLACE_OUTGOING_CONNECTION)
    public void testAdjustAndPlaceOutgoingConnection_phoneTypeChanged_flagEnabled() {
        when(mDeviceState.isAirplaneModeOn(any())).thenReturn(true);
        doReturn(true).when(mFeatureFlags).addExistingConnectionBeforePlaceOutgoingConnection();
        doReturn(false).when(mFeatureFlags).deleteCdma();
        Phone testPhone = setupConnectionServiceInApm();

        ArgumentCaptor<RadioOnStateListener.Callback> callback =
                ArgumentCaptor.forClass(RadioOnStateListener.Callback.class);
        verify(mRadioOnHelper).triggerRadioOnAndListen(callback.capture(), eq(true),
                eq(testPhone), eq(false), eq(0));

        when(mSST.isRadioOn()).thenReturn(true);
        // Change the phone type so that it differs from the original phone type (GSM_PHONE).
        doReturn(PhoneConstants.PHONE_TYPE_CDMA).when(testPhone).getPhoneType();
        doAnswer(invocation -> null).when(mContext).startActivityAsUser(any(), any());

        callback.getValue().onComplete(null, true);

        try {
            verify(testPhone).dial(anyString(), any(), any());
        } catch (CallStateException e) {
            fail();
        }
        // Original connection should be disconnected.
        assertTrue(mConnection.getState() == android.telecom.Connection.STATE_DISCONNECTED);
        assertEquals(android.telephony.DisconnectCause.OUTGOING_CANCELED,
                ((TelephonyConnection) mConnection).getDisconnectCause()
                        .getTelephonyDisconnectCause());
    }

    /**
     * Verifies that when phone type changes during emergency call reconnect and the flag is
     * disabled, the legacy reconnect behavior is maintained.
     */
    @Test
    @SmallTest
    @DisableFlags(Flags.FLAG_ADD_EXISTING_CONNECTION_BEFORE_PLACE_OUTGOING_CONNECTION)
    public void testAdjustAndPlaceOutgoingConnection_phoneTypeChanged_flagDisabled() {
        when(mDeviceState.isAirplaneModeOn(any())).thenReturn(true);
        doReturn(false).when(mFeatureFlags).addExistingConnectionBeforePlaceOutgoingConnection();
        doReturn(false).when(mFeatureFlags).deleteCdma();
        Phone testPhone = setupConnectionServiceInApm();

        ArgumentCaptor<RadioOnStateListener.Callback> callback =
                ArgumentCaptor.forClass(RadioOnStateListener.Callback.class);
        verify(mRadioOnHelper).triggerRadioOnAndListen(callback.capture(), eq(true),
                eq(testPhone), eq(false), eq(0));

        when(mSST.isRadioOn()).thenReturn(true);
        doReturn(PhoneConstants.PHONE_TYPE_CDMA).when(testPhone).getPhoneType();
        doAnswer(invocation -> null).when(mContext).startActivityAsUser(any(), any());

        callback.getValue().onComplete(null, true);

        try {
            verify(testPhone).dial(anyString(), any(), any());
        } catch (CallStateException e) {
            fail();
        }
        assertTrue(mConnection.getState() == android.telecom.Connection.STATE_DISCONNECTED);
    }

    /**
     * Verifies that when phone type changes during emergency call reconnect but creating the
     * replacement connection fails (e.g. invalid phone type), the original connection is
     * closed with the failure disconnect cause and no outgoing connection is placed.
     */
    @Test
    @SmallTest
    @EnableFlags(Flags.FLAG_ADD_EXISTING_CONNECTION_BEFORE_PLACE_OUTGOING_CONNECTION)
    public void testAdjustAndPlaceOutgoingConnection_failedConnection_flagEnabled() {
        when(mDeviceState.isAirplaneModeOn(any())).thenReturn(true);
        doReturn(true).when(mFeatureFlags).addExistingConnectionBeforePlaceOutgoingConnection();
        doReturn(false).when(mFeatureFlags).deleteCdma();
        Phone testPhone = setupConnectionServiceInApm();

        ArgumentCaptor<RadioOnStateListener.Callback> callback =
                ArgumentCaptor.forClass(RadioOnStateListener.Callback.class);
        verify(mRadioOnHelper).triggerRadioOnAndListen(callback.capture(), eq(true),
                eq(testPhone), eq(false), eq(0));

        when(mSST.isRadioOn()).thenReturn(true);
        // Change the phone type to PHONE_TYPE_NONE so that createConnectionFor returns null.
        doReturn(PhoneConstants.PHONE_TYPE_NONE).when(testPhone).getPhoneType();
        when(mDisconnectCauseFactory.toTelecomDisconnectCause(anyInt(), anyString(), anyInt()))
                .thenReturn(new android.telecom.DisconnectCause(
                        android.telecom.DisconnectCause.ERROR, "Invalid phone type"));

        callback.getValue().onComplete(null, true);

        try {
            verify(testPhone, never()).dial(anyString(), any(), any());
        } catch (CallStateException e) {
            fail();
        }
        assertTrue(mConnection.getState() == android.telecom.Connection.STATE_DISCONNECTED);
    }
}

