/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.phone;

import static android.os.Process.PHONE_UID;
import static android.telephony.TelephonyManager.CHANGE_ICC_LOCK_SUCCESS;
import static android.telephony.TelephonyManager.GET_AUTO_MANAGED_PIN_RESULT_FAILED_NOT_ENROLLED;
import static android.telephony.TelephonyManager.GET_AUTO_MANAGED_PIN_RESULT_SUCCESSFUL;
import static android.telephony.TelephonyManager.GET_AUTO_MANAGED_PIN_RESULT_USER_AUTH_REQUIRED;
import static android.telephony.TelephonyManager.SIM_PIN_ENROLLMENT_RESULT_FAILED_INVALID_SIM;
import static android.telephony.TelephonyManager.SIM_PIN_ENROLLMENT_RESULT_FAILED_SIM_LOCK_ALREADY_ACTIVE;
import static android.telephony.TelephonyManager.SIM_PIN_ENROLLMENT_RESULT_FAILED_WRONG_PIN;
import static android.telephony.TelephonyManager.SIM_PIN_ENROLLMENT_RESULT_SUCCESSFUL;
import static android.telephony.TelephonyManager.SIM_PIN_UNENROLLMENT_RESULT_FAILED_CANNOT_CHANGE_PIN;
import static android.telephony.TelephonyManager.SIM_PIN_UNENROLLMENT_RESULT_FAILED_CANNOT_DISABLE_PIN;
import static android.telephony.TelephonyManager.SIM_PIN_UNENROLLMENT_RESULT_FAILED_NOT_ENROLLED;
import static android.telephony.TelephonyManager.SIM_PIN_UNENROLLMENT_RESULT_FAILED_PIN_UNAVAILABLE;
import static android.telephony.TelephonyManager.SIM_PIN_UNENROLLMENT_RESULT_FAILED_SIM_NOT_PRESENT;
import static android.telephony.TelephonyManager.SIM_PIN_UNENROLLMENT_RESULT_SUCCESSFUL;

import static com.android.internal.telephony.uicc.UiccConstants.AID_ARAD;
import static com.android.internal.telephony.uicc.UiccConstants.AID_ARAM;
import static com.android.internal.telephony.uicc.UiccConstants.AID_ISD;
import static com.android.internal.telephony.uicc.UiccConstants.AID_PKCS15;
import static com.android.internal.telephony.util.TelephonyUtils.TELEPHONY_FEATURE_ENFORCEMENT_VENDOR_API_LEVEL;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNotNull;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.annotation.Nullable;
import android.app.AppOpsManager;
import android.app.admin.DevicePolicyManager;
import android.app.role.RoleManager;
import android.compat.testing.PlatformCompatChangeRule;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.Resources;
import android.media.AudioManager;
import android.os.AsyncResult;
import android.os.Binder;
import android.os.Bundle;
import android.os.Message;
import android.os.ParcelableException;
import android.os.Process;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.WorkSource;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.preference.PreferenceManager;
import android.provider.Settings;
import android.service.carrier.CarrierIdentifier;
import android.telephony.CarrierConfigManager;
import android.telephony.CarrierPrivilegeAccessRule;
import android.telephony.CarrierRestrictionRules;
import android.telephony.ISignalStrengthOutcomeReceiver;
import android.telephony.IccOpenLogicalChannelResponse;
import android.telephony.NetworkScanRequest;
import android.telephony.NetworkSecurityEvent;
import android.telephony.RadioAccessFamily;
import android.telephony.RadioAccessSpecifier;
import android.telephony.Rlog;
import android.telephony.SignalStrength;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.telephony.UiccPortInfo;
import android.telephony.UiccSlotInfo;
import android.telephony.UiccSlotMapping;
import android.telephony.UssdResponse;
import android.telephony.satellite.EnableRequestAttributes;
import android.telephony.satellite.SatelliteManager;
import android.testing.AndroidTestingRunner;
import android.testing.TestableLooper;
import android.util.Pair;

import androidx.test.annotation.UiThreadTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.TelephonyTestBase;
import com.android.internal.telephony.CarrierPrivilegesTracker;
import com.android.internal.telephony.HalVersion;
import com.android.internal.telephony.IIntegerConsumer;
import com.android.internal.telephony.IccCard;
import com.android.internal.telephony.IccLogicalChannelRequest;
import com.android.internal.telephony.Phone;
import com.android.internal.telephony.PhoneConstants;
import com.android.internal.telephony.PhoneFactory;
import com.android.internal.telephony.RILConstants;
import com.android.internal.telephony.ServiceStateTracker;
import com.android.internal.telephony.TelephonyStatsLog;
import com.android.internal.telephony.flags.FeatureFlags;
import com.android.internal.telephony.flags.Flags;
import com.android.internal.telephony.satellite.SatelliteController;
import com.android.internal.telephony.subscription.SubscriptionManagerService;
import com.android.internal.telephony.uicc.IccCardStatus;
import com.android.internal.telephony.uicc.IccIoResult;
import com.android.internal.telephony.uicc.PinStorage;
import com.android.internal.telephony.uicc.UiccController;
import com.android.internal.telephony.uicc.UiccPort;
import com.android.internal.telephony.uicc.UiccSlot;
import com.android.phone.satellite.accesscontrol.SatelliteAccessController;

import libcore.junit.util.compat.CoreCompatChangeRule.EnableCompatChanges;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Unit Test for PhoneInterfaceManager.
 */
@RunWith(AndroidTestingRunner.class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
public class PhoneInterfaceManagerTest extends TelephonyTestBase {
    private static final String CARD_STRING = "8944303493379959293F";
    @Rule
    public TestRule compatChangeRule = new PlatformCompatChangeRule();

    private static final String TAG = "PhoneInterfaceManagerTest";

    private PhoneInterfaceManager mPhoneInterfaceManager;
    private SharedPreferences mSharedPreferences;
    @Mock private IIntegerConsumer mIIntegerConsumer;
    @Mock private UiccPort mUiccPort;
    private static final String sDebugPackageName =
            PhoneInterfaceManagerTest.class.getPackageName();
    private static final int SUB_ID = 1;


    @Mock
    FeatureFlags mFeatureFlags;
    @Mock
    PackageManager mPackageManager;
    @Mock
    private SubscriptionManagerService mSubscriptionManagerService;

    @Mock
    private AppOpsManager mAppOps;
    @Mock
    private AudioManager mAudioManager;
    @Mock
    private SatelliteController mSatelliteController;
    @Mock
    private PhoneInterfaceManager.RoleManagerAdapter mRoleManagerAdapter;
    @Mock
    private DevicePolicyManager mDevicePolicyManager;

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    private UiccController mUiccController = null;
    private PinStorage mPinStorage = null;

    @Before
    @UiThreadTest
    public void setUp() throws Exception {
        super.setUp();
        doReturn(sDebugPackageName).when(mPhoneGlobals).getOpPackageName();

        replaceInstance(SatelliteAccessController.class, "sInstance", null,
                Mockito.mock(SatelliteAccessController.class));

        replaceInstance(SatelliteController.class, "sInstance", null, mSatelliteController);

        // Some message handlers query this method of the satellite controller, so return an empty
        // pair.
        doReturn(new Pair<>(false, null)).when(
                mSatelliteController).isUsingNonTerrestrialNetworkViaCarrier();

        mSharedPreferences = PreferenceManager.getDefaultSharedPreferences(
                InstrumentationRegistry.getInstrumentation().getTargetContext());
        doReturn(mSharedPreferences).when(mPhoneGlobals)
                .getSharedPreferences(anyString(), anyInt());
        mSharedPreferences.edit().remove(Phone.PREF_NULL_CIPHER_AND_INTEGRITY_ENABLED).commit();
        mSharedPreferences.edit().remove(Phone.PREF_NULL_CIPHER_NOTIFICATIONS_ENABLED).commit();

        mUiccController = Mockito.mock(UiccController.class);
        mPinStorage = Mockito.mock(PinStorage.class);
        doReturn(mPinStorage).when(mUiccController).getPinStorage();
        doReturn(new UiccSlot[]{}).when(mUiccController).getUiccSlots();

        replaceInstance(UiccController.class, "mInstance", null, mUiccController);
        // Trigger sInstance restore in tearDown, after PhoneInterfaceManager.init.
        replaceInstance(PhoneInterfaceManager.class, "sInstance", null, null);
        // Note that PhoneInterfaceManager is a singleton. Calling init gives us a handle to the
        // global singleton, but the context that is passed in is unused if the phone app is already
        // alive on a test devices. You must use the spy to mock behavior. Mocks stemming from the
        // passed context will remain unused.
        doReturn(mPackageManager).when(mPhoneGlobals).getPackageManager();
        mPhoneInterfaceManager = spy(PhoneInterfaceManager.init(mPhoneGlobals, mFeatureFlags));
        doReturn(mPhoneGlobals).when(mPhoneGlobals).getBaseContext();
        doReturn(mPhoneGlobals).when(mPhoneGlobals).createContextAsUser(
                any(UserHandle.class), anyInt());
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        doReturn(context.getContentResolver()).when(mPhoneGlobals).getContentResolver();
        doReturn(context.getUserId()).when(mPhoneGlobals).getUserId();
        doReturn(mSubscriptionManagerService).when(mPhoneInterfaceManager)
                .getSubscriptionManagerService();
        TelephonyManager.setupISubForTest(mSubscriptionManagerService);
        replaceInstance(SubscriptionManagerService.class, "sInstance", null,
                mSubscriptionManagerService);
        doReturn(new int[0]).when(mSubscriptionManagerService).getActiveSubIdList(anyBoolean());
        doReturn(true).when(mSubscriptionManagerService).isActiveSubId(anyInt());

        // Some message handlers query these methods on the default phone instance.
        // Make sure they return sensible values and the mPhone mock instance is set
        // as the default phone.
        doReturn(new HalVersion(2, 1)).when(mPhone).getHalVersion(anyInt());
        doReturn(mPhoneGlobals).when(mPhone).getContext();
        try {
            for (Phone phone : PhoneFactory.getPhones()) {
                if (phone != null) {
                    ServiceStateTracker sst = phone.getServiceStateTracker();
                    if (sst == null) {
                        sst = mock(ServiceStateTracker.class);
                        doReturn(sst).when(phone).getServiceStateTracker();
                    }
                    doReturn(new android.telephony.ServiceState()).when(sst).getServiceState();
                }
            }
        } catch (Exception e) {
            Rlog.w(TAG, "PhoneFactory not initialized", e);
        }
        doReturn(mDataNetworkController).when(mPhone).getDataNetworkController();
        doReturn(mPhone).when(mPhoneInterfaceManager).getDefaultPhone();

        // In order not to affect the existing implementation, define a telephony features
        // and disabled enforce_telephony_feature_mapping_for_public_apis feature flag
        mPhoneInterfaceManager.setFeatureFlags(mFeatureFlags);
        mPhoneInterfaceManager.setPackageManager(mPackageManager);
        doReturn(mPackageManager).when(mPhoneGlobals).getPackageManager();
        doReturn(true).when(mPackageManager).hasSystemFeature(anyString());
        doReturn(new String[]{sDebugPackageName}).when(mPackageManager).getPackagesForUid(anyInt());
        doReturn(sDebugPackageName).when(mPackageManager).getNameForUid(anyInt());
        doReturn(PHONE_UID).when(mPackageManager).getPackageUid(eq(sDebugPackageName), anyInt());

        mPhoneInterfaceManager.setAppOpsManager(mAppOps);
        when(mPhoneGlobals.getSystemServiceName(AppOpsManager.class)).thenReturn(
                Context.APP_OPS_SERVICE);
        when(mPhoneGlobals.getSystemService(Context.APP_OPS_SERVICE)).thenReturn(mAppOps);
        doNothing().when(mAppOps).checkPackage(anyInt(), anyString());

        when(mPhoneGlobals.getSystemServiceName(AudioManager.class)).thenReturn(
                Context.AUDIO_SERVICE);
        when(mPhoneGlobals.getSystemService(Context.AUDIO_SERVICE)).thenReturn(mAudioManager);
        when(mAudioManager.isWiredHeadsetOn()).thenReturn(false);

        mPhoneInterfaceManager.setRoleManagerAdapter(mRoleManagerAdapter);
        doReturn(List.of())
                .when(mRoleManagerAdapter)
                .getRoleHoldersAsUser(anyString(), any(UserHandle.class));

        doReturn(Context.DEVICE_POLICY_SERVICE).when(mPhoneGlobals).getSystemServiceName(
                eq(DevicePolicyManager.class));
        doReturn(mDevicePolicyManager).when(mPhoneGlobals).getSystemService(
                eq(Context.DEVICE_POLICY_SERVICE));
    }

    @Test
    public void cleanUpAllowedNetworkTypes_validPhoneAndSubId_doSetAllowedNetwork() {
        long defaultNetworkType = RadioAccessFamily.getRafFromNetworkType(
                RILConstants.PREFERRED_NETWORK_MODE);

        mPhoneInterfaceManager.cleanUpAllowedNetworkTypes(mPhone, 1);

        verify(mPhone).loadAllowedNetworksFromSubscriptionDatabase();
        verify(mPhone).setAllowedNetworkTypes(TelephonyManager.ALLOWED_NETWORK_TYPES_REASON_USER,
                defaultNetworkType, null);
    }

    @Test
    public void cleanUpAllowedNetworkTypes_validPhoneAndInvalidSubId_doNotSetAllowedNetwork() {
        long defaultNetworkType = RadioAccessFamily.getRafFromNetworkType(
                RILConstants.PREFERRED_NETWORK_MODE);

        mPhoneInterfaceManager.cleanUpAllowedNetworkTypes(mPhone, -1);

        verify(mPhone, never()).loadAllowedNetworksFromSubscriptionDatabase();
        verify(mPhone, never()).setAllowedNetworkTypes(
                TelephonyManager.ALLOWED_NETWORK_TYPES_REASON_USER, defaultNetworkType, null);
    }

    @Test
    public void matchLocaleFromSupportedLocaleList_inputLocaleChangeToSupportedLocale_notMatched() {
        Context context = mock(Context.class);
        when(mPhone.getContext()).thenReturn(context);
        Resources resources = mock(Resources.class);
        when(context.getResources()).thenReturn(resources);
        when(resources.getStringArray(anyInt()))
                .thenReturn(new String[]{"fi-FI", "ff-Adlm-BF", "en-US"});

        // Input empty string, then return default locale of ICU.
        String resultInputEmpty = mPhoneInterfaceManager.matchLocaleFromSupportedLocaleList(mPhone,
                Locale.forLanguageTag(""));

        assertEquals("und", resultInputEmpty);

        // Input en, then look up the matched supported locale. No matched, so return input locale.
        String resultOnlyLanguage = mPhoneInterfaceManager.matchLocaleFromSupportedLocaleList(
                mPhone,
                Locale.forLanguageTag("en"));

        assertEquals("en", resultOnlyLanguage);
    }

    @Test
    public void matchLocaleFromSupportedLocaleList_inputLocaleChangeToSupportedLocale() {
        Context context = mock(Context.class);
        when(mPhone.getContext()).thenReturn(context);
        Resources resources = mock(Resources.class);
        when(context.getResources()).thenReturn(resources);
        when(resources.getStringArray(anyInt())).thenReturn(new String[]{"zh-Hant-TW"});

        // Input zh-TW, then look up the matched supported locale, zh-Hant-TW, instead.
        String resultInputZhTw = mPhoneInterfaceManager.matchLocaleFromSupportedLocaleList(mPhone,
                Locale.forLanguageTag("zh-TW"));

        assertEquals("zh-Hant-TW", resultInputZhTw);

        when(resources.getStringArray(anyInt())).thenReturn(
                new String[]{"fi-FI", "ff-Adlm-BF", "ff-Latn-BF"});

        // Input ff-BF, then find the matched supported locale, ff-Latn-BF, instead.
        String resultFfBf = mPhoneInterfaceManager.matchLocaleFromSupportedLocaleList(mPhone,
                Locale.forLanguageTag("ff-BF"));

        assertEquals("ff-Latn-BF", resultFfBf);
    }

    @Test
    public void setNullCipherAndIntegrityEnabled_successfullyEnable() {
        whenModemSupportsNullCiphers();
        doReturn(201).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();
        assertFalse(mSharedPreferences.contains(Phone.PREF_NULL_CIPHER_AND_INTEGRITY_ENABLED));

        mPhoneInterfaceManager.setNullCipherAndIntegrityEnabled(true);

        assertTrue(
                mSharedPreferences.getBoolean(Phone.PREF_NULL_CIPHER_AND_INTEGRITY_ENABLED, false));
    }

    @Test
    public void setNullCipherAndIntegrityEnabled_successfullyDisable() {
        whenModemSupportsNullCiphers();
        doReturn(201).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();
        assertFalse(mSharedPreferences.contains(Phone.PREF_NULL_CIPHER_AND_INTEGRITY_ENABLED));

        mPhoneInterfaceManager.setNullCipherAndIntegrityEnabled(false);

        assertFalse(
                mSharedPreferences.getBoolean(Phone.PREF_NULL_CIPHER_AND_INTEGRITY_ENABLED, true));
    }

    @Test
    public void setNullCipherAndIntegrityEnabled_lackingNecessaryHal() {
        doReturn(101).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();

        assertThrows(UnsupportedOperationException.class, () -> {
            mPhoneInterfaceManager.setNullCipherAndIntegrityEnabled(true);
        });

    }

    @Test
    public void setNullCipherAndIntegrityEnabled_lackingPermissions() {
        doReturn(201).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        doThrow(SecurityException.class).when(mPhoneInterfaceManager).enforceModifyPermission();

        assertThrows(SecurityException.class, () -> {
            mPhoneInterfaceManager.setNullCipherAndIntegrityEnabled(true);
        });
    }

    @Test
    public void isNullCipherAndIntegrityPreferenceEnabled() {
        whenModemSupportsNullCiphers();
        doReturn(201).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();

        mPhoneInterfaceManager.setNullCipherAndIntegrityEnabled(false);
        assertFalse(
                mSharedPreferences.getBoolean(Phone.PREF_NULL_CIPHER_AND_INTEGRITY_ENABLED, true));
    }

    @Test
    public void isNullCipherAndIntegrityPreferenceEnabled_lackingNecessaryHal() {
        doReturn(101).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();

        assertThrows(UnsupportedOperationException.class, () -> {
            mPhoneInterfaceManager.isNullCipherAndIntegrityPreferenceEnabled();
        });

    }

    @Test
    public void isNullCipherAndIntegrityPreferenceEnabled_lackingModemSupport() {
        whenModemDoesNotSupportNullCiphers();
        doReturn(201).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();

        assertThrows(UnsupportedOperationException.class, () -> {
            mPhoneInterfaceManager.isNullCipherAndIntegrityPreferenceEnabled();
        });

    }

    @Test
    public void isNullCipherAndIntegrityPreferenceEnabled_lackingPermissions() {
        doReturn(201).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        doThrow(SecurityException.class).when(mPhoneInterfaceManager).enforceReadPermission();

        assertThrows(SecurityException.class, () -> {
            mPhoneInterfaceManager.isNullCipherAndIntegrityPreferenceEnabled();
        });
    }

    private void whenModemDoesNotSupportNullCiphers() {
        doReturn(false).when(mPhone).isNullCipherAndIntegritySupported();
        doReturn(mPhone).when(
                mPhoneInterfaceManager).getDefaultPhone();
    }

    private void whenModemSupportsNullCiphers() {
        doReturn(true).when(mPhone).isNullCipherAndIntegritySupported();
        doReturn(mPhone).when(
                mPhoneInterfaceManager).getDefaultPhone();
    }

    private static void loge(String message) {
        Rlog.e(TAG, message);
    }

    @Test
    public void setNullCipherNotificationsEnabled_allReqsMet_successfullyEnabled() {
        setModemSupportsNullCipherNotification(true);
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();
        doReturn(202).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        assertFalse(mSharedPreferences.contains(Phone.PREF_NULL_CIPHER_NOTIFICATIONS_ENABLED));

        mPhoneInterfaceManager.setNullCipherNotificationsEnabled(true);

        assertTrue(
                mSharedPreferences.getBoolean(Phone.PREF_NULL_CIPHER_NOTIFICATIONS_ENABLED, false));
    }

    @Test
    public void setNullCipherNotificationsEnabled_allReqsMet_successfullyDisabled() {
        setModemSupportsNullCipherNotification(true);
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();
        doReturn(202).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        assertFalse(mSharedPreferences.contains(Phone.PREF_NULL_CIPHER_NOTIFICATIONS_ENABLED));

        mPhoneInterfaceManager.setNullCipherNotificationsEnabled(false);

        assertFalse(
                mSharedPreferences.getBoolean(Phone.PREF_NULL_CIPHER_NOTIFICATIONS_ENABLED, true));
    }

    @Test
    public void setNullCipherNotificationsEnabled_lackingNecessaryHal_throwsException() {
        setModemSupportsNullCipherNotification(true);
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();
        doReturn(102).when(mPhoneInterfaceManager).getHalVersion(anyInt());

        assertThrows(UnsupportedOperationException.class,
                () -> mPhoneInterfaceManager.setNullCipherNotificationsEnabled(true));
    }

    @Test
    public void setNullCipherNotificationsEnabled_lackingModemSupport_throwsException() {
        setModemSupportsNullCipherNotification(false);
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();
        doReturn(202).when(mPhoneInterfaceManager).getHalVersion(anyInt());

        assertThrows(UnsupportedOperationException.class,
                () -> mPhoneInterfaceManager.setNullCipherNotificationsEnabled(true));
    }

    @Test
    public void setNullCipherNotificationsEnabled_lackingPermissions_throwsException() {
        setModemSupportsNullCipherNotification(true);
        doReturn(202).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        doThrow(SecurityException.class).when(mPhoneInterfaceManager).enforceModifyPermission();

        assertThrows(SecurityException.class, () ->
                mPhoneInterfaceManager.setNullCipherNotificationsEnabled(true));
    }

    @Test
    public void isNullCipherNotificationsEnabled_allReqsMet_returnsTrue() {
        setModemSupportsNullCipherNotification(true);
        doReturn(202).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        doNothing().when(mPhoneInterfaceManager).enforceReadPrivilegedPermission(anyString());
        doReturn(true).when(mPhone).getNullCipherNotificationsPreferenceEnabled();

        assertTrue(mPhoneInterfaceManager.isNullCipherNotificationsEnabled());
    }

    @Test
    public void isNullCipherNotificationsEnabled_lackingNecessaryHal_throwsException() {
        setModemSupportsNullCipherNotification(true);
        doReturn(102).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        doNothing().when(mPhoneInterfaceManager).enforceReadPrivilegedPermission(anyString());

        assertThrows(UnsupportedOperationException.class, () ->
                mPhoneInterfaceManager.isNullCipherNotificationsEnabled());
    }

    @Test
    public void isNullCipherNotificationsEnabled_lackingModemSupport_throwsException() {
        setModemSupportsNullCipherNotification(false);
        doReturn(202).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        doNothing().when(mPhoneInterfaceManager).enforceReadPrivilegedPermission(anyString());

        assertThrows(UnsupportedOperationException.class, () ->
                mPhoneInterfaceManager.isNullCipherNotificationsEnabled());
    }

    @Test
    public void isNullCipherNotificationsEnabled_lackingPermissions_throwsException() {
        setModemSupportsNullCipherNotification(true);
        doReturn(202).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        doThrow(SecurityException.class).when(
                mPhoneInterfaceManager).enforceReadPrivilegedPermission(anyString());

        assertThrows(SecurityException.class, () ->
                mPhoneInterfaceManager.isNullCipherNotificationsEnabled());
    }

    private void setModemSupportsNullCipherNotification(boolean enable) {
        doReturn(enable).when(mPhone).isNullCipherNotificationSupported();
        doReturn(mPhone).when(mPhoneInterfaceManager).getDefaultPhone();
    }

    @Test
    @EnableFlags(Flags.FLAG_NETWORK_SECURITY_EVENT_INDICATIONS)
    public void getSupportedNetworkAlertCategories_allReqsMet_returnsCategories() {
        doNothing().when(mPhoneInterfaceManager).enforceReadPrivilegedPermission(anyString());
        doReturn(mPhone).when(mPhoneInterfaceManager).getDefaultPhone();
        doReturn(204).when(mPhoneInterfaceManager).getHalVersion(anyInt());

        int[] expectedCategories = new int[]{
                NetworkSecurityEvent.ALERT_CATEGORY_DOWNGRADE,
                NetworkSecurityEvent.ALERT_CATEGORY_IMPRISONMENT
        };
        doReturn(expectedCategories).when(mPhone).getSupportedNetworkAlertCategories();

        int[] actualCategories = mPhoneInterfaceManager.getSupportedNetworkAlertCategories();

        assertArrayEquals(expectedCategories, actualCategories);
    }

    @Test
    public void getSupportedNetworkAlertCategories_lackingHalVersion_throwsException() {
        doNothing().when(mPhoneInterfaceManager).enforceReadPrivilegedPermission(anyString());
        doReturn(mPhone).when(mPhoneInterfaceManager).getDefaultPhone();
        doReturn(203).when(mPhoneInterfaceManager).getHalVersion(anyInt());

        assertThrows(UnsupportedOperationException.class,
                () -> mPhoneInterfaceManager.getSupportedNetworkAlertCategories());
    }

    @Test
    public void getSupportedNetworkAlertCategories_lackingPermissions_throwsException() {
        doThrow(new SecurityException("Test Exception")).when(mPhoneInterfaceManager)
                .enforceReadPrivilegedPermission(anyString());
        doReturn(mPhone).when(mPhoneInterfaceManager).getDefaultPhone();
        doReturn(204).when(mPhoneInterfaceManager).getHalVersion(anyInt());

        assertThrows(SecurityException.class,
                () -> mPhoneInterfaceManager.getSupportedNetworkAlertCategories());
    }

    @Test
    public void getSupportedNetworkAlertCategories_modemUnsupported_returnsEmptyArray() {
        doNothing().when(mPhoneInterfaceManager).enforceReadPrivilegedPermission(anyString());
        doReturn(mPhone).when(mPhoneInterfaceManager).getDefaultPhone();
        doReturn(204).when(mPhoneInterfaceManager).getHalVersion(anyInt());
        doThrow(new UnsupportedOperationException()).when(mPhone)
                .getSupportedNetworkAlertCategories();

        int[] categories = mPhoneInterfaceManager.getSupportedNetworkAlertCategories();

        assertEquals(0, categories.length);
    }


    /**
     * Verify getCarrierRestrictionStatus throws exception for invalid caller package name.
     */
    @Test
    public void getCarrierRestrictionStatus_ReadPrivilegedException2() {
        doThrow(SecurityException.class).when(
                mPhoneInterfaceManager).enforceReadPrivilegedPermission(anyString());
        assertThrows(SecurityException.class, () -> {
            mPhoneInterfaceManager.getCarrierRestrictionStatus(mIIntegerConsumer, "");
        });
    }

    /**
     * Verify getCarrierRestrictionStatus throws exception when the package name
     * does not belong to the calling UID.
     */
    @Test
    public void getCarrierRestrictionStatus_invalidPackageName_throwsSecurityException() {
        doThrow(SecurityException.class).when(mAppOps)
                .checkPackage(anyInt(), eq("invalid.package"));
        assertThrows(SecurityException.class, () -> {
            mPhoneInterfaceManager.getCarrierRestrictionStatus(
                    mIIntegerConsumer, "invalid.package");
        });
    }

    /**
     * Verify getServiceStateForSlot throws exception when the package name
     * does not belong to the calling UID.
     */
    @Test
    public void getServiceStateForSlot_invalidPackageName_throwsSecurityException() {
        doThrow(SecurityException.class).when(mAppOps)
                .checkPackage(anyInt(), eq("invalid.package"));

        assertThrows(SecurityException.class, () -> {
            mPhoneInterfaceManager.getServiceStateForSlot(
                    0 /* slotIndex */, false, false, "invalid.package", null);
        });
    }

    /**
     * Verify getServiceStateForSlot validates the package name.
     */
    @Test
    public void getServiceStateForSlot_validPackageName_validatesPackage() {
        // Call the method with a valid package name. (If permissions or phone
        // aren't fully mocked, it may just safely return null, which is fine).
        mPhoneInterfaceManager.getServiceStateForSlot(
                0 /* slotIndex */, false, false, "com.test.package", null);

        // Ensure the package was validated during the call
        verify(mAppOps).checkPackage(anyInt(), eq("com.test.package"));
    }


    /**
     * Verify getCarrierRestrictionStatus doesn't throw any exception with valid package name
     * and with READ_PHONE_STATE permission granted.
     */
    @Test
    public void getCarrierRestrictionStatus() {
        doReturn(Collections.singleton(1)).when(
                mPhoneInterfaceManager).validateCallerAndGetCarrierIds(anyString());
        mPhoneInterfaceManager.getCarrierRestrictionStatus(mIIntegerConsumer,
                "com.test.package");
        verify(mAppOps).checkPackage(anyInt(), eq("com.test.package"));
    }

    /**
     * Verify that an empty allowed carrier list does not throw IndexOutOfBoundsException and
     * correctly returns UNKNOWN when status is UNKNOWN.
     */
    @Test
    public void testGetCarrierRestrictionStatus_emptyAllowedList_noExceptionThrown()
            throws Exception {
        doReturn(Collections.singleton(1)).when(
                mPhoneInterfaceManager).validateCallerAndGetCarrierIds(anyString());

        mPhoneInterfaceManager.getCarrierRestrictionStatus(mIIntegerConsumer, "com.test.package");
        TestableLooper.get(this).processAllMessages();

        ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(mPhone).getAllowedCarriers(messageCaptor.capture(), any());
        Message onCompleted = messageCaptor.getValue();

        CarrierRestrictionRules rules = new CarrierRestrictionRules.Builder()
                .setDefaultCarrierRestriction(
                        CarrierRestrictionRules.CARRIER_RESTRICTION_DEFAULT_ALLOWED)
                .setCarrierRestrictionStatus(
                        TelephonyManager.CARRIER_RESTRICTION_STATUS_UNKNOWN)
                .setAllowedCarriers(Collections.emptyList())
                .setExcludedCarriers(Collections.emptyList())
                .build();

        AsyncResult.forMessage(onCompleted, rules, null);
        onCompleted.sendToTarget();
        TestableLooper.get(this).processAllMessages();

        verify(mIIntegerConsumer).accept(
                TelephonyManager.CARRIER_RESTRICTION_STATUS_UNKNOWN);
    }

    /**
     * Verify that explicit status (NOT_RESTRICTED, RESTRICTED, UNKNOWN) is preserved.
     */
    @Test
    public void testGetCarrierRestrictionStatus_preservesExplicitStatus()
            throws Exception {
        doReturn(Collections.singleton(1)).when(
                mPhoneInterfaceManager).validateCallerAndGetCarrierIds(anyString());

        // Test explicit NOT_RESTRICTED
        mPhoneInterfaceManager.getCarrierRestrictionStatus(mIIntegerConsumer, "com.test.package");
        TestableLooper.get(this).processAllMessages();

        ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(mPhone).getAllowedCarriers(messageCaptor.capture(), any());
        Message onCompleted = messageCaptor.getValue();

        CarrierRestrictionRules rulesNotRestricted = new CarrierRestrictionRules.Builder()
                .setCarrierRestrictionStatus(
                        TelephonyManager.CARRIER_RESTRICTION_STATUS_NOT_RESTRICTED)
                .build();

        AsyncResult.forMessage(onCompleted, rulesNotRestricted, null);
        onCompleted.sendToTarget();
        TestableLooper.get(this).processAllMessages();

        verify(mIIntegerConsumer).accept(
                TelephonyManager.CARRIER_RESTRICTION_STATUS_NOT_RESTRICTED);

        // Test explicit RESTRICTED without caller match
        clearInvocations(mPhone, mIIntegerConsumer);
        mPhoneInterfaceManager.getCarrierRestrictionStatus(mIIntegerConsumer, "com.test.package");
        TestableLooper.get(this).processAllMessages();

        verify(mPhone).getAllowedCarriers(messageCaptor.capture(), any());
        Message onCompleted2 = messageCaptor.getValue();

        CarrierRestrictionRules rulesRestricted = new CarrierRestrictionRules.Builder()
                .setCarrierRestrictionStatus(
                        TelephonyManager.CARRIER_RESTRICTION_STATUS_RESTRICTED)
                .setAllowedCarriers(Collections.emptyList())
                .build();

        AsyncResult.forMessage(onCompleted2, rulesRestricted, null);
        onCompleted2.sendToTarget();
        TestableLooper.get(this).processAllMessages();

        verify(mIIntegerConsumer).accept(
                TelephonyManager.CARRIER_RESTRICTION_STATUS_RESTRICTED);

        // Test explicit UNKNOWN
        clearInvocations(mPhone, mIIntegerConsumer);
        mPhoneInterfaceManager.getCarrierRestrictionStatus(mIIntegerConsumer, "com.test.package");
        TestableLooper.get(this).processAllMessages();

        verify(mPhone).getAllowedCarriers(messageCaptor.capture(), any());
        Message onCompleted3 = messageCaptor.getValue();

        CarrierRestrictionRules rulesUnknown = new CarrierRestrictionRules.Builder()
                .setCarrierRestrictionStatus(
                        TelephonyManager.CARRIER_RESTRICTION_STATUS_UNKNOWN)
                .setAllowedCarriers(Collections.emptyList())
                .build();

        AsyncResult.forMessage(onCompleted3, rulesUnknown, null);
        onCompleted3.sendToTarget();
        TestableLooper.get(this).processAllMessages();

        verify(mIIntegerConsumer).accept(
                TelephonyManager.CARRIER_RESTRICTION_STATUS_UNKNOWN);
    }

    /**
     * Verify that when device is RESTRICTED and allowed carrier list contains caller carrier,
     * including when matching entry is after index 0, status is RESTRICTED_TO_CALLER.
     */
    @Test
    public void testGetCarrierRestrictionStatus_multiCarrierAllowedList_restrictedToCaller()
            throws Exception {
        doReturn(Collections.singleton(1)).when(
                mPhoneInterfaceManager).validateCallerAndGetCarrierIds(anyString());

        mPhoneInterfaceManager.getCarrierRestrictionStatus(mIIntegerConsumer, "com.test.package");
        TestableLooper.get(this).processAllMessages();

        ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(mPhone).getAllowedCarriers(messageCaptor.capture(), any());
        Message onCompleted = messageCaptor.getValue();

        // Index 0 does not match (carrier 2), index 1 matches (carrier 1)
        List<CarrierIdentifier> allowedCarriers = Arrays.asList(
                new CarrierIdentifier("311", "480", null, null, null, null),
                new CarrierIdentifier("310", "260", null, null, null, null));
        CarrierRestrictionRules rules = new CarrierRestrictionRules.Builder()
                .setDefaultCarrierRestriction(
                        CarrierRestrictionRules.CARRIER_RESTRICTION_DEFAULT_NOT_ALLOWED)
                .setCarrierRestrictionStatus(
                        TelephonyManager.CARRIER_RESTRICTION_STATUS_RESTRICTED)
                .setAllowedCarriers(allowedCarriers)
                .build();

        AsyncResult.forMessage(onCompleted, rules, null);
        onCompleted.sendToTarget();
        TestableLooper.get(this).processAllMessages();

        verify(mIIntegerConsumer).accept(
                TelephonyManager.CARRIER_RESTRICTION_STATUS_RESTRICTED_TO_CALLER);
    }

    /**
     * Verify that when device is RESTRICTED and allowed carrier list does not contain
     * caller's carrier, getCarrierRestrictionStatus returns RESTRICTED.
     */
    @Test
    public void testGetCarrierRestrictionStatus_callerNotInAllowedList_returnsRestricted()
            throws Exception {
        doReturn(Collections.singleton(1)).when(
                mPhoneInterfaceManager).validateCallerAndGetCarrierIds(anyString());

        mPhoneInterfaceManager.getCarrierRestrictionStatus(mIIntegerConsumer, "com.test.package");
        TestableLooper.get(this).processAllMessages();

        ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(mPhone).getAllowedCarriers(messageCaptor.capture(), any());
        Message onCompleted = messageCaptor.getValue();

        List<CarrierIdentifier> allowedCarriers = Collections.singletonList(
                new CarrierIdentifier("311", "480", null, null, null, null));
        CarrierRestrictionRules rules = new CarrierRestrictionRules.Builder()
                .setDefaultCarrierRestriction(
                        CarrierRestrictionRules.CARRIER_RESTRICTION_DEFAULT_NOT_ALLOWED)
                .setCarrierRestrictionStatus(
                        TelephonyManager.CARRIER_RESTRICTION_STATUS_RESTRICTED)
                .setAllowedCarriers(allowedCarriers)
                .build();

        AsyncResult.forMessage(onCompleted, rules, null);
        onCompleted.sendToTarget();
        TestableLooper.get(this).processAllMessages();

        verify(mIIntegerConsumer).accept(
                TelephonyManager.CARRIER_RESTRICTION_STATUS_RESTRICTED);
    }



    @Test
    public void notifyEnableDataWithAppOps_enableByUser_doNoteOp() {
        mSetFlagsRule.enableFlags(
                android.permission.flags.Flags.FLAG_OP_ENABLE_MOBILE_DATA_BY_USER);
        String packageName = "INVALID_PACKAGE";
        mPhoneInterfaceManager.setDataEnabledForReason(1,
                TelephonyManager.DATA_ENABLED_REASON_USER, true, packageName);
        verify(mAppOps).noteOpNoThrow(eq(AppOpsManager.OPSTR_ENABLE_MOBILE_DATA_BY_USER), anyInt(),
                eq(packageName), isNull(), isNull());
    }

    @Test
    public void notifyEnableDataWithAppOps_enableByCarrier_doNotNoteOp() {
        mSetFlagsRule.enableFlags(
                android.permission.flags.Flags.FLAG_OP_ENABLE_MOBILE_DATA_BY_USER);
        String packageName = "INVALID_PACKAGE";
        verify(mAppOps, never()).noteOpNoThrow(eq(AppOpsManager.OPSTR_ENABLE_MOBILE_DATA_BY_USER),
                anyInt(), eq(packageName), isNull(), isNull());
    }

    @Test
    public void notifyEnableDataWithAppOps_disableByUser_doNotNoteOp() {
        mSetFlagsRule.enableFlags(
                android.permission.flags.Flags.FLAG_OP_ENABLE_MOBILE_DATA_BY_USER);
        String packageName = "INVALID_PACKAGE";
        String error = "";
        try {
            mPhoneInterfaceManager.setDataEnabledForReason(1,
                    TelephonyManager.DATA_ENABLED_REASON_USER, false, packageName);
        } catch (SecurityException expected) {
            // The test doesn't have access to note the op, but we're just interested that it makes
            // the attempt.
            error = expected.getMessage();
        }
        assertEquals("Expected error to be empty, was " + error, error, "");
    }

    @Test
    public void notifyEnableDataWithAppOps_noPackageNameAndEnableByUser_doNotnoteOp() {
        mSetFlagsRule.enableFlags(
                android.permission.flags.Flags.FLAG_OP_ENABLE_MOBILE_DATA_BY_USER);
        String error = "";
        try {
            mPhoneInterfaceManager.setDataEnabledForReason(1,
                    TelephonyManager.DATA_ENABLED_REASON_USER, false, null);
        } catch (SecurityException expected) {
            // The test doesn't have access to note the op, but we're just interested that it makes
            // the attempt.
            error = expected.getMessage();
        }
        assertEquals("Expected error to be empty, was " + error, error, "");
    }

    @Test
    @EnableCompatChanges({TelephonyManager.ENABLE_FEATURE_MAPPING})
    public void testWithTelephonyFeatureAndCompatChanges() {
        mPhoneInterfaceManager.setFeatureFlags(mFeatureFlags);
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();

        // FEATURE_TELEPHONY_CALLING
        mPhoneInterfaceManager.getVoiceActivationState(1, "com.test.package");

        // FEATURE_TELEPHONY_RADIO_ACCESS
        mPhoneInterfaceManager.toggleRadioOnOffForSubscriber(1);
    }

    @Test
    @EnableCompatChanges({TelephonyManager.ENABLE_FEATURE_MAPPING})
    public void testWithoutTelephonyFeatureAndCompatChanges() throws Exception {
        // Replace field to set vendor API level to the one where the exceptions are enabled.
        replaceInstance(PhoneInterfaceManager.class, "mVendorApiLevel", mPhoneInterfaceManager,
                TELEPHONY_FEATURE_ENFORCEMENT_VENDOR_API_LEVEL);

        // telephony features is not defined, expect UnsupportedOperationException.
        doReturn(false).when(mPackageManager).hasSystemFeature(
                PackageManager.FEATURE_TELEPHONY_CALLING);
        doReturn(false).when(mPackageManager).hasSystemFeature(
                PackageManager.FEATURE_TELEPHONY_RADIO_ACCESS);
        mPhoneInterfaceManager.setPackageManager(mPackageManager);
        mPhoneInterfaceManager.setFeatureFlags(mFeatureFlags);
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();

        assertThrows(UnsupportedOperationException.class,
                () -> mPhoneInterfaceManager.handlePinMmiForSubscriber(1, "123456789"));
        assertThrows(UnsupportedOperationException.class,
                () -> mPhoneInterfaceManager.toggleRadioOnOffForSubscriber(1));
    }

    @Test
    public void testGetCurrentPackageNameWithNoKnownPackage() throws Exception {
        Field field = PhoneInterfaceManager.class.getDeclaredField("mApp");
        field.setAccessible(true);
        Field modifiersField = Field.class.getDeclaredField("accessFlags");
        modifiersField.setAccessible(true);
        modifiersField.setInt(field, field.getModifiers() & ~Modifier.FINAL);
        field.set(mPhoneInterfaceManager, mPhoneGlobals);

        doReturn(mPackageManager).when(mPhoneGlobals).getPackageManager();
        doReturn(null).when(mPackageManager).getPackagesForUid(anyInt());

        String packageName = mPhoneInterfaceManager.getCurrentPackageName();
        assertEquals(null, packageName);
    }

    @Test
    public void testGetSatelliteDataOptimizedApps() {
        mPhoneInterfaceManager.setFeatureFlags(mFeatureFlags);
        loge("FeatureFlagApi is set to return true");
        boolean containsCtsApp = false;
        String ctsPackageName = "android.telephony.cts";
        String satelliteCtsPackageName = "android.telephony.satellite.cts";
        List<String> listSatelliteApplications =
                mPhoneInterfaceManager.getSatelliteDataOptimizedApps();

        for (String packageName : listSatelliteApplications) {
            if (ctsPackageName.equals(packageName) || satelliteCtsPackageName.equals(packageName)) {
                containsCtsApp = true;
            }
        }

        assertFalse(containsCtsApp);
    }

    @Test
    public void testGetSlotsMapping() {
        doNothing().when(mPhoneInterfaceManager).enforceReadPrivilegedPermission(anyString());
        doReturn(true).when(mPackageManager).hasSystemFeature(anyString());
        // UiccPort info
        UiccPortInfo portInfo = new UiccPortInfo(
                UiccPortInfo.ICCID_REDACTED,
                /* portIndex= */ 0,
                /* logicalSlotIndex= */ 0,
                /* isActive= */ true);

        // eUICC slot info
        UiccSlotInfo[] infos = new UiccSlotInfo[] {new UiccSlotInfo(
                /* isEuicc= */ true,
                /* cardId= */ "CARD_ID",
                UiccSlotInfo.CARD_STATE_INFO_PRESENT,
                /* isExtendedApduSupported= */ true,
                /* isRemovable= */ false,
                List.of(portInfo),
                TelephonyManager.SIM_TYPE_EMBEDDED,
                new int[] {TelephonyManager.SIM_TYPE_EMBEDDED})};

        doReturn(infos).when(mPhoneInterfaceManager).getUiccSlotsInfo(anyString());

        List<UiccSlotMapping> slotMappings = mPhoneInterfaceManager.getSlotsMapping(anyString());
        assertEquals(slotMappings.size(), infos.length);
        assertEquals(0, slotMappings.getFirst().getLogicalSlotIndex());
        assertEquals(0, slotMappings.getFirst().getPortIndex());
        assertEquals(0, slotMappings.getFirst().getPhysicalSlotIndex());
        assertEquals(TelephonyManager.SIM_TYPE_EMBEDDED, slotMappings.getFirst().getSimType());
    }

    @Test
    public void testGetUiccSlotsInfo() {
        doNothing().when(mPhoneInterfaceManager).enforceReadPrivilegedPermission(anyString());
        doReturn(true).when(mPackageManager).hasSystemFeature(anyString());

        UiccSlot slot = Mockito.mock(UiccSlot.class);

        doReturn(new UiccSlot[]{slot}).when(mUiccController).getUiccSlots();

        doReturn(true).when(slot).isActive();
        doReturn(IccCardStatus.CardState.CARDSTATE_PRESENT).when(slot).getCardState();
        doReturn("3F979580BFFE8210428031A073BE211797").when(slot).getEid();
        doReturn(null).when(slot).getUiccCard();
        doReturn(new int[] {0}).when(slot).getPortList();
        doReturn(TelephonyManager.SIM_TYPE_EMBEDDED).when(slot).getSimType();
        doReturn(new int[] {TelephonyManager.SIM_TYPE_EMBEDDED}).when(slot).getSupportedSimTypes();
        doReturn(0).when(slot).getPhoneIdFromPortIndex(anyInt());
        doReturn(true).when(slot).isPortActive(anyInt());
        doReturn(true).when(slot).isExtendedApduSupported();
        doReturn(true).when(slot).isEuicc();


        UiccSlotInfo[] infos = mPhoneInterfaceManager.getUiccSlotsInfo(anyString());

        assertEquals(1, infos.length);
        assertEquals("3F979580BFFE8210428031A073BE211797", infos[0].getCardId());
        assertEquals(TelephonyManager.SIM_TYPE_EMBEDDED, infos[0].getSimType());
        int[] expectedSimTypes = {TelephonyManager.SIM_TYPE_EMBEDDED};
        int[] actualSimTypes = infos[0].getSupportedSimTypes();
        assertNotNull(actualSimTypes);
        assertEquals(1, actualSimTypes.length);
        assertArrayEquals(expectedSimTypes, actualSimTypes);
    }

    @Test
    public void testGetCurrentTtyMode_headsetNotConnected_returnsTtyOff() {
        // Setup: Mock permissions and feature checks to pass
        doNothing().when(mPhoneInterfaceManager).enforceReadPrivilegedPermission(anyString());

        // Set the TTY mode setting to a specific value (not OFF)
        int preferredTtyMode = TelephonyManager.TTY_MODE_HCO;
        Settings.Secure.putIntForUser(mPhoneGlobals.getContentResolver(),
                Settings.Secure.PREFERRED_TTY_MODE, preferredTtyMode, mPhoneGlobals.getUserId());

        // Mock AudioManager to report no wired headset
        when(mAudioManager.isWiredHeadsetOn()).thenReturn(false);

        // Action: Call the method under test
        int actualTtyMode = mPhoneInterfaceManager.getCurrentTtyMode();

        // Assert: TTY_MODE_OFF is returned because headset is not connected
        assertEquals(TelephonyManager.TTY_MODE_OFF, actualTtyMode);

        // Cleanup
        Settings.Secure.putIntForUser(mPhoneGlobals.getContentResolver(),
                Settings.Secure.PREFERRED_TTY_MODE, TelephonyManager.TTY_MODE_OFF,
                mPhoneGlobals.getUserId());
    }

    @Test
    public void testGetCurrentTtyMode_headsetConnected_returnsCorrectValue() {
        // Setup: Mock permissions and feature checks to pass
        doNothing().when(mPhoneInterfaceManager).enforceReadPrivilegedPermission(anyString());

        // Set the TTY mode setting to a specific value
        int expectedTtyMode = TelephonyManager.TTY_MODE_HCO;
        Settings.Secure.putIntForUser(mPhoneGlobals.getContentResolver(),
                Settings.Secure.PREFERRED_TTY_MODE, expectedTtyMode, mPhoneGlobals.getUserId());

        // Mock AudioManager to report wired headset is connected
        when(mAudioManager.isWiredHeadsetOn()).thenReturn(true);

        // Action: Call the method under test
        int actualTtyMode = mPhoneInterfaceManager.getCurrentTtyMode();

        // Assert: The correct TTY mode is returned because headset is connected
        assertEquals(expectedTtyMode, actualTtyMode);

        // Cleanup
        Settings.Secure.putIntForUser(mPhoneGlobals.getContentResolver(),
                Settings.Secure.PREFERRED_TTY_MODE, TelephonyManager.TTY_MODE_OFF,
                mPhoneGlobals.getUserId());
    }

    @Test
    public void testGetCurrentTtyMode_settingNotFound_returnsDefault() {
        // Setup: Mock permissions and feature checks to pass
        doNothing().when(mPhoneInterfaceManager).enforceReadPrivilegedPermission(anyString());

        // Ensure the setting is not present
        Settings.Secure.putIntForUser(mPhoneGlobals.getContentResolver(),
                Settings.Secure.PREFERRED_TTY_MODE, TelephonyManager.TTY_MODE_OFF,
                mPhoneGlobals.getUserId());

        // Action: Call the method under test
        int actualTtyMode = mPhoneInterfaceManager.getCurrentTtyMode();

        // Assert: The default TTY mode is returned
        assertEquals(TelephonyManager.TTY_MODE_OFF, actualTtyMode);
    }

    @Test
    public void testGetCurrentTtyMode_noPermission_throwsSecurityException() {
        // Setup: Mock permission check to fail
        doThrow(new SecurityException("Test Exception")).when(mPhoneInterfaceManager)
                .enforceReadPrivilegedPermission(anyString());

        // Action & Assert: Expect a SecurityException
        assertThrows(SecurityException.class, () -> mPhoneInterfaceManager.getCurrentTtyMode());
    }

    @Test
    public void testGetCurrentTtyMode_featureNotSupported_throwsException() throws Exception {
        // Setup: Mock permissions to pass, but feature check to fail
        doNothing().when(mPhoneInterfaceManager).enforceReadPrivilegedPermission(anyString());
        replaceInstance(PhoneInterfaceManager.class, "mVendorApiLevel", mPhoneInterfaceManager,
                TELEPHONY_FEATURE_ENFORCEMENT_VENDOR_API_LEVEL);
        doReturn(false).when(mPackageManager)
                .hasSystemFeature(PackageManager.FEATURE_TELEPHONY_CALLING);

        // Action & Assert: Expect an UnsupportedOperationException
        assertThrows(UnsupportedOperationException.class,
                () -> mPhoneInterfaceManager.getCurrentTtyMode());
    }

    @Test
    public void uncapMaxAllowedSatelliteDataMode_noShellPermission_throwsSecurityException() {
        // This method is protected by TelephonyPermissions.enforceShellOnly.
        // The test runner does not have shell UID, so this should throw a SecurityException.
        // This test verifies that the permission check is in place.
        assertThrows(SecurityException.class,
                () -> mPhoneInterfaceManager.uncapMaxAllowedSatelliteDataMode());

        // Verify that the underlying controller method is not called due to permission failure.
        verify(mSatelliteController, never()).uncapMaxAllowedDataMode();
    }

    @Test
    public void testGetSimAutoPinManagementEnrollmentStatus_noSubscription() {
        doReturn(null).when(mSubscriptionManagerService).getSubscriptionInfo(1);

        assertThrows(IllegalArgumentException.class, () -> {
            mPhoneInterfaceManager.getSimAutoPinManagementEnrollmentStatus(1);
        });
    }

    private void addSubscriptionInfo(int subId, String cardString) {
        SubscriptionInfo.Builder siBuilder = new SubscriptionInfo.Builder();
        siBuilder.setCardString(cardString).setId(subId).setSimSlotIndex(0);

        SubscriptionInfo si = siBuilder.build();
        doReturn(si).when(mSubscriptionManagerService).getSubscriptionInfo(subId);
    }

    @Test
    public void testGetSimAutoPinManagementEnrollmentStatus_notEnrolled() {
        addSubscriptionInfo(1, CARD_STRING);

        doReturn(false).when(mPinStorage).isPinPlatformManaged(CARD_STRING);

        assertEquals(TelephonyManager.SIM_PIN_ENROLLMENT_STATUS_MANUALLY_MANAGED,
                mPhoneInterfaceManager.getSimAutoPinManagementEnrollmentStatus(1));
    }

    @Test
    public void testGetSimAutoPinManagementEnrollmentStatus_isPlatformManaged() {
        addSubscriptionInfo(1, CARD_STRING);

        doReturn(true).when(mPinStorage).isPinPlatformManaged(CARD_STRING);

        assertEquals(TelephonyManager.SIM_PIN_ENROLLMENT_STATUS_PLATFORM_MANAGED,
                mPhoneInterfaceManager.getSimAutoPinManagementEnrollmentStatus(1));
    }

    void setupPhoneGlobalsToThrowWhenCheckingControlSimAutoPinManagementPermission() {
        doThrow(SecurityException.class).when(
                mPhoneGlobals).enforceCallingOrSelfPermission(
                eq(Manifest.permission.CONTROL_SIM_AUTO_PIN_MANAGEMENT), anyString());
    }

    @Test
    public void enrollSimInAutoPinManagement_noPermission() {
        setupPhoneGlobalsToThrowWhenCheckingControlSimAutoPinManagementPermission();

        assertThrows(SecurityException.class, () -> {
            mPhoneInterfaceManager.enrollSimInAutoPinManagement(1, "1234",
                    mock(ResultReceiver.class));
        });
    }

    @Test
    public void unenrollSimFromAutoPinManagement_noPermission() {
        setupPhoneGlobalsToThrowWhenCheckingControlSimAutoPinManagementPermission();

        assertThrows(SecurityException.class, () -> {
            mPhoneInterfaceManager.unenrollSimFromAutoPinManagement(
                    1, null, mock(ResultReceiver.class));
        });
    }

    @Test
    public void getAutoManagedPinForSim_noPermission() {
        setupPhoneGlobalsToThrowWhenCheckingControlSimAutoPinManagementPermission();

        assertThrows(SecurityException.class, () -> {
            mPhoneInterfaceManager.getAutoManagedPinForSim(1, mock(ResultReceiver.class));
        });
    }

    void setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission() {
        doNothing().when(mPhoneGlobals).enforceCallingOrSelfPermission(
                eq(Manifest.permission.CONTROL_SIM_AUTO_PIN_MANAGEMENT),
                anyString());
    }

    @Test
    public void enrollSimInAutoPinManagement_failsIfInvalidSubscription() {
        doReturn(null).when(mSubscriptionManagerService).getSubscriptionInfo(2);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();

        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.enrollSimInAutoPinManagement(2, "1234", receiver);
        verify(receiver).send(eq(SIM_PIN_ENROLLMENT_RESULT_FAILED_INVALID_SIM), isNotNull());
    }

    @Test
    public void enrollSimInAutoPinManagement_failsIfIccLockEnabled() {
        addSubscriptionInfo(1, CARD_STRING);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();
        doReturn(true).when(mPhoneInterfaceManager).isIccLockEnabled(1);

        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.enrollSimInAutoPinManagement(1, "1234", receiver);
        verify(receiver).send(eq(SIM_PIN_ENROLLMENT_RESULT_FAILED_SIM_LOCK_ALREADY_ACTIVE),
                isNotNull());
    }

    @Test
    public void enrollSimInAutoPinManagement_failsIfCannotEnableIccLock() {
        addSubscriptionInfo(1, CARD_STRING);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();
        doReturn(false).when(mPhoneInterfaceManager).isIccLockEnabled(1);
        doReturn(2).when(mPhoneInterfaceManager).setIccLockEnabled(1, true, "1234");

        ArgumentCaptor<Bundle> captor = ArgumentCaptor.forClass(Bundle.class);

        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.enrollSimInAutoPinManagement(1, "1234", receiver);
        verify(receiver).send(eq(SIM_PIN_ENROLLMENT_RESULT_FAILED_WRONG_PIN), captor.capture());
        Bundle received = captor.getValue();
        assertEquals(2, received.getInt(TelephonyManager.KEY_MANAGED_SIM_PIN_ENROLLMENT_ATTEMPTS));
    }

    @Test
    public void enrollSimInAutoPinManagement_failsIfCannotChangeIccLock() {
        addSubscriptionInfo(1, CARD_STRING);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();
        doReturn(false).when(mPhoneInterfaceManager).isIccLockEnabled(1);
        doReturn(CHANGE_ICC_LOCK_SUCCESS).when(mPhoneInterfaceManager).setIccLockEnabled(1, true,
                "1234");
        doReturn(2).when(mPhoneInterfaceManager).changeIccLockPassword(eq(1), eq("1234"),
                anyString());

        ArgumentCaptor<Bundle> captor = ArgumentCaptor.forClass(Bundle.class);
        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.enrollSimInAutoPinManagement(1, "1234", receiver);
        verify(receiver).send(eq(SIM_PIN_ENROLLMENT_RESULT_FAILED_WRONG_PIN), captor.capture());
        Bundle received = captor.getValue();
        assertEquals(2, received.getInt(TelephonyManager.KEY_MANAGED_SIM_PIN_ENROLLMENT_ATTEMPTS));
    }

    @Test
    public void enrollSimInAutoPinManagement_succeeds() {
        addSubscriptionInfo(1, CARD_STRING);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();
        doReturn(false).when(mPhoneInterfaceManager).isIccLockEnabled(1);
        doReturn(CHANGE_ICC_LOCK_SUCCESS).when(mPhoneInterfaceManager).setIccLockEnabled(1, true,
                "1234");

        doReturn(CHANGE_ICC_LOCK_SUCCESS).when(mPhoneInterfaceManager).changeIccLockPassword(eq(1),
                eq("1234"),
                anyString());

        ArgumentCaptor<Bundle> captor = ArgumentCaptor.forClass(Bundle.class);
        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.enrollSimInAutoPinManagement(1, "1234", receiver);
        verify(mPinStorage).storePlatformManagedPin(eq(0), anyString(), eq("1234"));
        verify(receiver).send(eq(SIM_PIN_ENROLLMENT_RESULT_SUCCESSFUL), captor.capture());
        Bundle received = captor.getValue();
        assertEquals(4, received.getString(
                TelephonyManager.KEY_MANAGED_SIM_PIN_ENROLLMENT_GENERATED_PIN).length());
    }

    @Test
    public void unenrollSimInAutoPinManagement_failsIfInvalidSubscription() {
        doReturn(null).when(mSubscriptionManagerService).getSubscriptionInfo(2);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();

        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.unenrollSimFromAutoPinManagement(2, null, receiver);
        verify(receiver).send(eq(SIM_PIN_UNENROLLMENT_RESULT_FAILED_SIM_NOT_PRESENT), isNotNull());
    }

    @Test
    public void unenrollSimInAutoPinManagement_failsIfNotPlatformManaged() {
        addSubscriptionInfo(1, CARD_STRING);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();
        doReturn(false).when(mPinStorage).isPinPlatformManaged(eq(CARD_STRING));

        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.unenrollSimFromAutoPinManagement(1, null, receiver);
        verify(receiver).send(eq(SIM_PIN_UNENROLLMENT_RESULT_FAILED_NOT_ENROLLED), isNotNull());
    }

    @Test
    public void unenrollSimInAutoPinManagement_failsIfNoPin() {
        addSubscriptionInfo(1, CARD_STRING);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();
        doReturn(true).when(mPinStorage).isPinPlatformManaged(eq(CARD_STRING));
        doReturn("").when(mPinStorage).getPin(eq(0), eq(CARD_STRING));

        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.unenrollSimFromAutoPinManagement(1, null, receiver);
        verify(receiver).send(eq(SIM_PIN_UNENROLLMENT_RESULT_FAILED_PIN_UNAVAILABLE), isNotNull());
    }

    @Test
    public void unenrollSimInAutoPinManagement_failsIfNoOldAndNoNewPin() {
        addSubscriptionInfo(1, CARD_STRING);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();
        doReturn(true).when(mPinStorage).isPinPlatformManaged(eq(CARD_STRING));
        doReturn("1234").when(mPinStorage).getPin(eq(0), eq(CARD_STRING));
        doReturn("").when(mPinStorage).getOldPin(eq(CARD_STRING));

        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.unenrollSimFromAutoPinManagement(1, null, receiver);
        verify(receiver).send(eq(SIM_PIN_UNENROLLMENT_RESULT_FAILED_PIN_UNAVAILABLE), isNotNull());
    }

    @Test
    public void unenrollSimInAutoPinManagement_failsIfFailingToChangePin() {
        addSubscriptionInfo(1, CARD_STRING);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();
        doReturn(true).when(mPinStorage).isPinPlatformManaged(eq(CARD_STRING));
        doReturn("1234").when(mPinStorage).getPin(eq(0), eq(CARD_STRING));
        doReturn("0000").when(mPinStorage).getOldPin(eq(CARD_STRING));
        doReturn(2).when(mPhoneInterfaceManager).changeIccLockPassword(eq(1), eq("1234"),
                eq("0000"));

        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.unenrollSimFromAutoPinManagement(1, null, receiver);
        verify(receiver).send(eq(SIM_PIN_UNENROLLMENT_RESULT_FAILED_CANNOT_CHANGE_PIN),
                isNotNull());
    }

    @Test
    public void unenrollSimInAutoPinManagement_failsIfFailingToDisableLock() {
        addSubscriptionInfo(1, CARD_STRING);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();
        doReturn(true).when(mPinStorage).isPinPlatformManaged(eq(CARD_STRING));
        doReturn("1234").when(mPinStorage).getPin(eq(0), eq(CARD_STRING));
        doReturn("0000").when(mPinStorage).getOldPin(eq(CARD_STRING));
        doReturn(CHANGE_ICC_LOCK_SUCCESS).when(mPhoneInterfaceManager).changeIccLockPassword(eq(1),
                eq("1234"),
                eq("0000"));
        doReturn(2).when(mPhoneInterfaceManager).setIccLockEnabled(1, false,
                "0000");

        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.unenrollSimFromAutoPinManagement(1, null, receiver);
        verify(receiver).send(eq(SIM_PIN_UNENROLLMENT_RESULT_FAILED_CANNOT_DISABLE_PIN),
                isNotNull());
        verify(mPinStorage).clearPlatformManagedPin(eq(0));
    }

    @Test
    public void unenrollSimInAutoPinManagement_succeeds() {
        addSubscriptionInfo(1, CARD_STRING);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();
        doReturn(true).when(mPinStorage).isPinPlatformManaged(eq(CARD_STRING));
        doReturn("1234").when(mPinStorage).getPin(eq(0), eq(CARD_STRING));
        doReturn("0000").when(mPinStorage).getOldPin(eq(CARD_STRING));
        doReturn(CHANGE_ICC_LOCK_SUCCESS).when(mPhoneInterfaceManager).changeIccLockPassword(eq(1),
                eq("1234"),
                eq("0000"));
        doReturn(CHANGE_ICC_LOCK_SUCCESS).when(mPhoneInterfaceManager).setIccLockEnabled(1, false,
                "0000");

        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.unenrollSimFromAutoPinManagement(1, null, receiver);
        verify(receiver).send(eq(SIM_PIN_UNENROLLMENT_RESULT_SUCCESSFUL), isNotNull());
        verify(mPinStorage).clearPlatformManagedPin(eq(0));
    }

    @Test
    public void unenrollSimInAutoPinManagement_succeedsWithNewPin() {
        addSubscriptionInfo(1, CARD_STRING);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();
        doReturn(true).when(mPinStorage).isPinPlatformManaged(eq(CARD_STRING));
        doReturn("1234").when(mPinStorage).getPin(eq(0), eq(CARD_STRING));
        doReturn("0000").when(mPinStorage).getOldPin(eq(CARD_STRING));
        doReturn(CHANGE_ICC_LOCK_SUCCESS).when(mPhoneInterfaceManager).changeIccLockPassword(eq(1),
                eq("1234"),
                eq("6789"));
        doReturn(CHANGE_ICC_LOCK_SUCCESS).when(mPhoneInterfaceManager).setIccLockEnabled(1, false,
                "6789");

        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.unenrollSimFromAutoPinManagement(1, "6789", receiver);
        verify(receiver).send(eq(SIM_PIN_UNENROLLMENT_RESULT_SUCCESSFUL), isNotNull());
        verify(mPinStorage).clearPlatformManagedPin(eq(0));
    }

    @Test
    public void getAutoManagedPinForSim_failsIfnoSubscription() {
        doReturn(null).when(mSubscriptionManagerService).getSubscriptionInfo(2);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();

        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.getAutoManagedPinForSim(2, receiver);
        verify(receiver).send(eq(GET_AUTO_MANAGED_PIN_RESULT_FAILED_NOT_ENROLLED), isNotNull());
    }

    @Test
    public void getAutoManagedPinForSim_failsIfnotPlatformManaged() {
        addSubscriptionInfo(1, CARD_STRING);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();
        doReturn(false).when(mPinStorage).isPinPlatformManaged(eq(CARD_STRING));
        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.getAutoManagedPinForSim(2, receiver);
        verify(receiver).send(eq(GET_AUTO_MANAGED_PIN_RESULT_FAILED_NOT_ENROLLED), isNotNull());
    }

    @Test
    public void getAutoManagedPinForSim_failsIfNotAuthenticated() {
        addSubscriptionInfo(1, CARD_STRING);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();
        doReturn(true).when(mPinStorage).isPinPlatformManaged(eq(CARD_STRING));
        doReturn("").when(mPinStorage).getPin(eq(0), eq(CARD_STRING));

        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.getAutoManagedPinForSim(1, receiver);
        verify(receiver).send(eq(GET_AUTO_MANAGED_PIN_RESULT_USER_AUTH_REQUIRED), isNotNull());
    }

    @Test
    public void getAutoManagedPinForSim_succeeds() {
        addSubscriptionInfo(1, CARD_STRING);
        setupPhoneGlobalsToDoNothingWhenCheckingControlSimAutoPinManagementPermission();
        doReturn(true).when(mPinStorage).isPinPlatformManaged(eq(CARD_STRING));
        doReturn("5678").when(mPinStorage).getPin(eq(0), eq(CARD_STRING));

        ArgumentCaptor<Bundle> captor = ArgumentCaptor.forClass(Bundle.class);
        ResultReceiver receiver = mock(ResultReceiver.class);
        mPhoneInterfaceManager.getAutoManagedPinForSim(1, receiver);
        verify(receiver).send(eq(GET_AUTO_MANAGED_PIN_RESULT_SUCCESSFUL), captor.capture());
        Bundle received = captor.getValue();
        assertEquals("5678", received.getString(
                TelephonyManager.KEY_MANAGED_SIM_PIN_ENROLLMENT_GENERATED_PIN));
    }

    @Test
    public void testRequestEnableSatellite_UserReason() {
        final int subId = 1;

        // Test with automatic connect type
        EnableRequestAttributes attributesAuto = new EnableRequestAttributes.Builder(true)
                .setConnectType(CarrierConfigManager.CARRIER_ROAMING_NTN_CONNECT_AUTOMATIC)
                .setSatelliteEnablementRequestReason(
                        SatelliteManager.SATELLITE_ENABLEMENT_REQUEST_REASON_USER
                )
                .build();

        // Mock permission check
        doNothing().when(mPhoneGlobals).enforceCallingOrSelfPermission(
                eq(Manifest.permission.SATELLITE_COMMUNICATION), anyString());

        // Call requestEnableSatellite
        mPhoneInterfaceManager.requestEnableSatellite(subId, attributesAuto, mIIntegerConsumer);

        // Verify mSatelliteController.requestEnableSatelliteForCarrier is called
        verify(mSatelliteController).requestEnableSatelliteForCarrier(eq(subId),
                eq(true),
                eq(SatelliteManager.SATELLITE_COMMUNICATION_RESTRICTION_REASON_USER),
                eq(mIIntegerConsumer));
        // Verify mSatelliteController.requestSatelliteEnabled is NOT called
        verify(mSatelliteController, never())
                .requestSatelliteEnabled(anyBoolean(), anyBoolean(), anyBoolean(), any());

        clearInvocations(mSatelliteController);

        // Test with hybrid connect type
        EnableRequestAttributes attributesHybrid = new EnableRequestAttributes.Builder(true)
                .setConnectType(CarrierConfigManager.CARRIER_ROAMING_NTN_CONNECT_HYBRID)
                .setSatelliteEnablementRequestReason(
                        SatelliteManager.SATELLITE_ENABLEMENT_REQUEST_REASON_USER
                )
                .build();

        // Call requestEnableSatellite
        mPhoneInterfaceManager.requestEnableSatellite(subId, attributesHybrid, mIIntegerConsumer);

        // Verify mSatelliteController.requestEnableSatelliteForCarrier is called
        verify(mSatelliteController).requestEnableSatelliteForCarrier(eq(subId),
                eq(true),
                eq(SatelliteManager.SATELLITE_COMMUNICATION_RESTRICTION_REASON_USER),
                eq(mIIntegerConsumer));
        // Verify mSatelliteController.requestSatelliteEnabled is NOT called
        verify(mSatelliteController, never())
                .requestSatelliteEnabled(anyBoolean(), anyBoolean(), anyBoolean(), any());

        clearInvocations(mSatelliteController);

        // Test with manual connect type
        EnableRequestAttributes attributesManual = new EnableRequestAttributes.Builder(true)
                .setConnectType(CarrierConfigManager.CARRIER_ROAMING_NTN_CONNECT_MANUAL)
                .setSatelliteEnablementRequestReason(
                        SatelliteManager.SATELLITE_ENABLEMENT_REQUEST_REASON_USER
                )
                .build();

        // Call requestEnableSatellite
        mPhoneInterfaceManager.requestEnableSatellite(subId, attributesManual, mIIntegerConsumer);

        // Verify mSatelliteController.requestSatelliteEnabled is called (fallback)
        verify(mSatelliteController).requestSatelliteEnabled(eq(true), anyBoolean(), anyBoolean(),
                eq(mIIntegerConsumer));
        // Verify mSatelliteController.requestEnableSatelliteForCarrier is NOT called
        verify(mSatelliteController, never()).requestEnableSatelliteForCarrier(anyInt(),
                anyBoolean(), anyInt(), any());
    }

    @Test
    public void testRequestEnableSatellite_NotUserReason() throws RemoteException {
        final int subId = 1;
        int[] nonUserReasons = {
                SatelliteManager.SATELLITE_ENABLEMENT_REQUEST_REASON_UNKNOWN,
                SatelliteManager.SATELLITE_ENABLEMENT_REQUEST_REASON_PURCHASE,
                SatelliteManager.SATELLITE_ENABLEMENT_REQUEST_REASON_POWER,
                SatelliteManager.SATELLITE_ENABLEMENT_REQUEST_REASON_CARRIER_CONFIG_UPDATE,
                SatelliteManager.SATELLITE_ENABLEMENT_REQUEST_REASON_ENTITLEMENT
        };

        // Mock permission check
        doNothing().when(mPhoneGlobals).enforceCallingOrSelfPermission(
                eq(Manifest.permission.SATELLITE_COMMUNICATION), anyString());

        for (int reason : nonUserReasons) {
            // Test with automatic connect type
            EnableRequestAttributes attributesAuto = new EnableRequestAttributes.Builder(true)
                    .setConnectType(CarrierConfigManager.CARRIER_ROAMING_NTN_CONNECT_AUTOMATIC)
                    .setSatelliteEnablementRequestReason(reason)
                    .build();

            mPhoneInterfaceManager.requestEnableSatellite(subId, attributesAuto, mIIntegerConsumer);

            verify(mIIntegerConsumer).accept(
                    eq(SatelliteManager.SATELLITE_RESULT_REQUEST_NOT_SUPPORTED));

            clearInvocations(mIIntegerConsumer);

            // Test with hybrid connect type
            EnableRequestAttributes attributesHybrid = new EnableRequestAttributes.Builder(true)
                    .setConnectType(CarrierConfigManager.CARRIER_ROAMING_NTN_CONNECT_HYBRID)
                    .setSatelliteEnablementRequestReason(reason)
                    .build();

            mPhoneInterfaceManager.requestEnableSatellite(subId, attributesHybrid, mIIntegerConsumer);

            verify(mIIntegerConsumer).accept(
                    eq(SatelliteManager.SATELLITE_RESULT_REQUEST_NOT_SUPPORTED));

            clearInvocations(mIIntegerConsumer);
        }

        // Verify neither requestEnableSatelliteForCarrier nor requestSatelliteEnabled is called
        verify(mSatelliteController, never()).requestEnableSatelliteForCarrier(anyInt(),
                anyBoolean(), anyInt(), any());
        verify(mSatelliteController, never()).requestSatelliteEnabled(anyBoolean(),
                anyBoolean(), anyBoolean(), any());
    }

    private void setupMockApp() throws Exception {
        Field field = PhoneInterfaceManager.class.getDeclaredField("mApp");
        field.setAccessible(true);
        try {
            Field modifiersField = Field.class.getDeclaredField("accessFlags");
            modifiersField.setAccessible(true);
            modifiersField.setInt(field, field.getModifiers() & ~Modifier.FINAL);
        } catch (NoSuchFieldException e) {
            // accessFlags field might not exist on some JVM implementations
            // but exists on Android/Dalvik.
        }
        field.set(mPhoneInterfaceManager, mPhoneGlobals);

        Field sInstanceField =
                PhoneInterfaceManager.class.getDeclaredField("sInstance");
        sInstanceField.setAccessible(true);
        PhoneInterfaceManager sInstance = (PhoneInterfaceManager) sInstanceField.get(null);
        if (sInstance != null) {
            field.set(sInstance, mPhoneGlobals);
        }
    }

    @Test
    public void testSetDataEnabledForReason_DevicePolicy_FlagDisabled_Success() throws Exception {
        mSetFlagsRule.disableFlags(
                android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE);
        setupMockApp();
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();

        // Should not throw SecurityException because flag is disabled
        mPhoneInterfaceManager.setDataEnabledForReason(1,
                TelephonyManager.DATA_ENABLED_REASON_DEVICE_POLICY, true, "com.test.package");
    }

    @Test
    public void testSetDataEnabledForReason_DevicePolicy_FlagEnabled_ThrowsSecurityException()
            throws Exception {
        mSetFlagsRule.enableFlags(
                android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE);
        setupMockApp();
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();
        doThrow(new SecurityException("No permission")).when(mPhoneGlobals)
                .enforceCallingOrSelfPermission(
                        eq(android.Manifest.permission.MANAGE_DEVICE_POLICY_DATA_STATE),
                        anyString());

        // Should throw SecurityException because the caller lacks
        // MANAGE_DEVICE_POLICY_DATA_STATE permission
        assertThrows(SecurityException.class, () -> {
            mPhoneInterfaceManager.setDataEnabledForReason(1,
                    TelephonyManager.DATA_ENABLED_REASON_DEVICE_POLICY, true, "com.test.package");
        });
    }

    @Test
    public void testSetDataEnabledForReason_DevicePolicy_FlagEnabled_PermissionGranted_Success()
            throws Exception {
        mSetFlagsRule.enableFlags(
                android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE);
        setupMockApp();
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();
        doNothing().when(mPhoneGlobals)
                .enforceCallingOrSelfPermission(
                        eq(android.Manifest.permission.MANAGE_DEVICE_POLICY_DATA_STATE),
                        anyString());

        // Should run successfully without throwing any exception
        mPhoneInterfaceManager.setDataEnabledForReason(1,
                TelephonyManager.DATA_ENABLED_REASON_DEVICE_POLICY, true, "com.test.package");
    }

    @Test
    public void testHandleUssdRequest_SubscriptionNotAssociatedWithUser_ThrowsSecurityException() {
        int subId = 1;
        String ussdRequest = "*121#";
        ResultReceiver callback = mock(ResultReceiver.class);

        // Mock subscription NOT associated with user.
        doReturn(false)
                .when(mSubscriptionManagerService)
                .isSubscriptionAssociatedWithUser(eq(subId), any(UserHandle.class));

        assertThrows(SecurityException.class,
                () -> mPhoneInterfaceManager.handleUssdRequest(subId, ussdRequest, callback,
                        sDebugPackageName));
    }

    @Test
    @DisableFlags(Flags.FLAG_RESTRICT_SEND_USSD_REQUEST)
    public void testHandleUssdRequest_ValidSubscription_Success() {
        doReturn(false).when(mFeatureFlags).restrictSendUssdRequest();

        int subId = 1;
        String ussdRequest = "*21*1234567#";
        ResultReceiver callback = mock(ResultReceiver.class);

        // Mock subscription IS associated with user.
        doReturn(true)
                .when(mSubscriptionManagerService)
                .isSubscriptionAssociatedWithUser(eq(subId), any(UserHandle.class));
        SubscriptionManager sm = mContext.getSystemService(SubscriptionManager.class);
        doReturn(true).when(sm).isSubscriptionAssociatedWithUser(eq(subId), any(UserHandle.class));

        doReturn(true)
                .when(mPackageManager)
                .hasSystemFeature(PackageManager.FEATURE_TELEPHONY_RADIO_ACCESS);

        // Should not throw SecurityException. It will throw RuntimeException because of deadlock
        // since we are calling it from the main thread. Reaching that point means the security
        // check passed.
        try {
            mPhoneInterfaceManager.handleUssdRequest(subId, ussdRequest, callback,
                    sDebugPackageName);
        } catch (RuntimeException e) {
            if (!e.getMessage().contains("deadlock")) {
                throw e;
            }
        }

        verify(mPhoneInterfaceManager, never()).logUssdRequestOutcome(anyInt(), anyInt());
    }

    private void prepareHandleUssdRequestTests() throws PackageManager.NameNotFoundException {
        doReturn(true).when(mFeatureFlags).restrictSendUssdRequest();

        // Mock subscription is associated with user.
        doReturn(true)
                .when(mSubscriptionManagerService)
                .isSubscriptionAssociatedWithUser(eq(SUB_ID), any(UserHandle.class));
        SubscriptionManager sm = mContext.getSystemService(SubscriptionManager.class);
        doReturn(true).when(sm).isSubscriptionAssociatedWithUser(eq(SUB_ID), any(UserHandle.class));

        doReturn(true)
                .when(mPackageManager)
                .hasSystemFeature(PackageManager.FEATURE_TELEPHONY_RADIO_ACCESS);

        // Mock no carrier privilege.
        CarrierPrivilegesTracker cpt = mock(CarrierPrivilegesTracker.class);
        doReturn(cpt).when(mPhone).getCarrierPrivilegesTracker();
        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForUid(anyInt());

        // Mock package manager to return a non-system app info.
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = sDebugPackageName;
        appInfo.flags = 0;
        doReturn(appInfo)
                .when(mPackageManager)
                .getApplicationInfoAsUser(eq(sDebugPackageName), anyInt(), any(UserHandle.class));

        // Mock non-managed device.
        doReturn(false).when(mDevicePolicyManager).isDeviceManaged();
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_SEND_USSD_REQUEST)
    public void testHandleUssdRequest_CallForwarding_CarrierPrivilegedApp_Success()
            throws PackageManager.NameNotFoundException {
        prepareHandleUssdRequestTests();

        // Mock caller as a carrier privileged app.
        CarrierPrivilegesTracker cpt = mock(CarrierPrivilegesTracker.class);
        doReturn(cpt).when(mPhone).getCarrierPrivilegesTracker();
        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForUid(anyInt());

        String ussdRequest = "*21*1234567#";
        ResultReceiver callback = mock(ResultReceiver.class);

        // Should not throw SecurityException. It will throw RuntimeException because of deadlock
        // since we are calling it from the main thread. Reaching that point means the security
        // check passed.
        try {
            mPhoneInterfaceManager.handleUssdRequest(SUB_ID, ussdRequest, callback,
                    sDebugPackageName);
        } catch (RuntimeException e) {
            if (!e.getMessage().contains("deadlock")) {
                throw e;
            }
        }

        verify(mPhoneInterfaceManager).logUssdRequestOutcome(
                anyInt(),
                eq(TelephonyStatsLog.USSD_REQUEST_REPORTED__OUTCOME__OUTCOME_ALLOWED));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_SEND_USSD_REQUEST)
    public void testHandleUssdRequest_CallForwarding_SystemApp_Success()
            throws PackageManager.NameNotFoundException {
        prepareHandleUssdRequestTests();

        // Mock caller as a system app.
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = sDebugPackageName;
        appInfo.flags = ApplicationInfo.FLAG_SYSTEM;
        doReturn(appInfo)
                .when(mPackageManager)
                .getApplicationInfoAsUser(eq(sDebugPackageName), anyInt(), any(UserHandle.class));

        String ussdRequest = "*21*1234567#";
        ResultReceiver callback = mock(ResultReceiver.class);

        // Should not throw SecurityException. It will throw RuntimeException because of deadlock
        // since we are calling it from the main thread. Reaching that point means the security
        // check passed.
        try {
            mPhoneInterfaceManager.handleUssdRequest(SUB_ID, ussdRequest, callback,
                    sDebugPackageName);
        } catch (RuntimeException e) {
            if (!e.getMessage().contains("deadlock")) {
                throw e;
            }
        }

        verify(mPhoneInterfaceManager).logUssdRequestOutcome(
                anyInt(),
                eq(TelephonyStatsLog.USSD_REQUEST_REPORTED__OUTCOME__OUTCOME_ALLOWED));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_SEND_USSD_REQUEST)
    public void testHandleUssdRequest_CallForwarding_CallScreeningApp_Success()
            throws PackageManager.NameNotFoundException {
        prepareHandleUssdRequestTests();

        // Mock caller as a call screening app.
        doReturn(List.of(sDebugPackageName))
                .when(mRoleManagerAdapter)
                .getRoleHoldersAsUser(eq(RoleManager.ROLE_CALL_SCREENING), any(UserHandle.class));

        String ussdRequest = "*21*1234567#";
        ResultReceiver callback = mock(ResultReceiver.class);

        // Should not throw SecurityException. It will throw RuntimeException because of deadlock
        // since we are calling it from the main thread. Reaching that point means the security
        // check passed.
        try {
            mPhoneInterfaceManager.handleUssdRequest(SUB_ID, ussdRequest, callback,
                    sDebugPackageName);
        } catch (RuntimeException e) {
            if (!e.getMessage().contains("deadlock")) {
                throw e;
            }
        }

        verify(mPhoneInterfaceManager).logUssdRequestOutcome(
                anyInt(),
                eq(TelephonyStatsLog.USSD_REQUEST_REPORTED__OUTCOME__OUTCOME_ALLOWED));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_SEND_USSD_REQUEST)
    public void testHandleUssdRequest_CallForwarding_DevicePolicyManagementApp_Success()
            throws PackageManager.NameNotFoundException {
        prepareHandleUssdRequestTests();

        // Mock caller as a device policy management app.
        doReturn(List.of(sDebugPackageName))
                .when(mRoleManagerAdapter)
                .getRoleHoldersAsUser(
                        eq(RoleManager.ROLE_DEVICE_POLICY_MANAGEMENT), any(UserHandle.class));

        String ussdRequest = "*21*1234567#";
        ResultReceiver callback = mock(ResultReceiver.class);

        // Should not throw SecurityException. It will throw RuntimeException because of deadlock
        // since we are calling it from the main thread. Reaching that point means the security
        // check passed.
        try {
            mPhoneInterfaceManager.handleUssdRequest(SUB_ID, ussdRequest, callback,
                    sDebugPackageName);
        } catch (RuntimeException e) {
            if (!e.getMessage().contains("deadlock")) {
                throw e;
            }
        }

        verify(mPhoneInterfaceManager).logUssdRequestOutcome(
                anyInt(),
                eq(TelephonyStatsLog.USSD_REQUEST_REPORTED__OUTCOME__OUTCOME_ALLOWED));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_SEND_USSD_REQUEST)
    public void testHandleUssdRequest_CallForwarding_ManagedDeviceDO_Success()
            throws PackageManager.NameNotFoundException {
        prepareHandleUssdRequestTests();

        // Mock device is fully managed single-profile (DO).
        doReturn(true).when(mDevicePolicyManager).isDeviceManaged();
        doReturn(false).when(mDevicePolicyManager).isOrganizationOwnedDeviceWithManagedProfile();

        String ussdRequest = "*21*1234567#";
        ResultReceiver callback = mock(ResultReceiver.class);

        // Should not throw SecurityException. It will throw RuntimeException because of deadlock
        // since we are calling it from the main thread. Reaching that point means the security
        // check passed.
        try {
            mPhoneInterfaceManager.handleUssdRequest(SUB_ID, ussdRequest, callback,
                    sDebugPackageName);
        } catch (RuntimeException e) {
            if (!e.getMessage().contains("deadlock")) {
                throw e;
            }
        }

        verify(mPhoneInterfaceManager).logUssdRequestOutcome(
                anyInt(),
                eq(TelephonyStatsLog.USSD_REQUEST_REPORTED__OUTCOME__OUTCOME_ALLOWED));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_SEND_USSD_REQUEST)
    public void testHandleUssdRequest_CallForwarding_ManagedDeviceCOPE_NotAllowed()
            throws PackageManager.NameNotFoundException {
        prepareHandleUssdRequestTests();

        // Mock device is organization managed with work profile (COPE).
        doReturn(true).when(mDevicePolicyManager).isDeviceManaged();
        doReturn(true).when(mDevicePolicyManager).isOrganizationOwnedDeviceWithManagedProfile();

        String ussdRequest = "*21*1234567#";
        ResultReceiver callback = mock(ResultReceiver.class);

        mPhoneInterfaceManager.handleUssdRequest(SUB_ID, ussdRequest, callback, sDebugPackageName);

        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(callback).send(eq(TelephonyManager.USSD_ERROR_NOT_ALLOWED), bundleCaptor.capture());
        Bundle bundle = bundleCaptor.getValue();
        assertNotNull(bundle);
        UssdResponse response = bundle.getParcelable(
                TelephonyManager.USSD_RESPONSE, UssdResponse.class);
        assertNotNull(response);
        assertEquals(ussdRequest, response.getUssdRequest());

        verify(mPhoneInterfaceManager).logUssdRequestOutcome(
                anyInt(),
                eq(TelephonyStatsLog.USSD_REQUEST_REPORTED__OUTCOME__OUTCOME_ERROR_NOT_ALLOWED));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_SEND_USSD_REQUEST)
    public void testHandleUssdRequest_CallForwarding_NonPrivilegedApp_Activation_NotAllowed()
            throws PackageManager.NameNotFoundException {
        prepareHandleUssdRequestTests();

        // When the caller of handleUssdRequest is none of the following: carrier privilege app,
        // system app, call screening app, device policy management app, return
        // USSD_ERROR_NOT_ALLOWED via callback as they are not allowed to send call forwarding USSD
        // requests.
        String ussdRequest = "*21#";
        ResultReceiver callback = mock(ResultReceiver.class);

        mPhoneInterfaceManager.handleUssdRequest(SUB_ID, ussdRequest, callback, sDebugPackageName);

        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(callback).send(eq(TelephonyManager.USSD_ERROR_NOT_ALLOWED), bundleCaptor.capture());
        Bundle bundle = bundleCaptor.getValue();
        assertNotNull(bundle);
        UssdResponse response = bundle.getParcelable(
                TelephonyManager.USSD_RESPONSE, UssdResponse.class);
        assertNotNull(response);
        assertEquals(ussdRequest, response.getUssdRequest());

        verify(mPhoneInterfaceManager).logUssdRequestOutcome(
                anyInt(),
                eq(TelephonyStatsLog.USSD_REQUEST_REPORTED__OUTCOME__OUTCOME_ERROR_NOT_ALLOWED));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_SEND_USSD_REQUEST)
    public void testHandleUssdRequest_CallForwarding_NonPrivilegedApp_Registration_NotAllowed()
            throws PackageManager.NameNotFoundException {
        prepareHandleUssdRequestTests();

        // When the caller of handleUssdRequest is none of the following: carrier privilege app,
        // system app, call screening app, device policy management app, return
        // USSD_ERROR_NOT_ALLOWED via callback as they are not allowed to send call forwarding USSD
        // requests.
        String ussdRequest = "**67*1234567*11*69#";
        ResultReceiver callback = mock(ResultReceiver.class);

        mPhoneInterfaceManager.handleUssdRequest(SUB_ID, ussdRequest, callback, sDebugPackageName);

        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(callback).send(eq(TelephonyManager.USSD_ERROR_NOT_ALLOWED), bundleCaptor.capture());
        Bundle bundle = bundleCaptor.getValue();
        assertNotNull(bundle);
        UssdResponse response = bundle.getParcelable(
                TelephonyManager.USSD_RESPONSE, UssdResponse.class);
        assertNotNull(response);
        assertEquals(ussdRequest, response.getUssdRequest());

        verify(mPhoneInterfaceManager).logUssdRequestOutcome(
                anyInt(),
                eq(TelephonyStatsLog.USSD_REQUEST_REPORTED__OUTCOME__OUTCOME_ERROR_NOT_ALLOWED));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_SEND_USSD_REQUEST)
    public void testHandleUssdRequest_NonCallForwarding_NonPrivilegedApp_Success()
           throws PackageManager.NameNotFoundException {
        prepareHandleUssdRequestTests();

        // When the caller of handleUssdRequest is none of the privileged apps, but the request
        // is NOT a call forwarding USSD code, the request should go through.
        String ussdRequest = "*60#";
        ResultReceiver callback = mock(ResultReceiver.class);

        // Should not throw SecurityException. It will throw RuntimeException because of deadlock
        // since we are calling it from the main thread. Reaching that point means the security
        // check passed.
        try {
            mPhoneInterfaceManager.handleUssdRequest(SUB_ID, ussdRequest, callback,
                    sDebugPackageName);
        } catch (RuntimeException e) {
            if (!e.getMessage().contains("deadlock")) {
                throw e;
            }
        }

        verify(mPhoneInterfaceManager).logUssdRequestOutcome(
                anyInt(),
                eq(TelephonyStatsLog.USSD_REQUEST_REPORTED__OUTCOME__OUTCOME_ALLOWED));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_SEND_USSD_REQUEST)
    public void testHandleUssdRequest_CallForwarding_Deactivate_Success()
           throws PackageManager.NameNotFoundException {
        prepareHandleUssdRequestTests();

        // When the caller of handleUssdRequest is none of the privileged apps, but the request
        // is a call forwarding deactivation MMI code, the request should go through.
        String ussdRequest = "#61#";
        ResultReceiver callback = mock(ResultReceiver.class);

        // Should not throw SecurityException. It will throw RuntimeException because of deadlock
        // since we are calling it from the main thread. Reaching that point means the security
        // check passed.
        try {
            mPhoneInterfaceManager.handleUssdRequest(SUB_ID, ussdRequest, callback,
                    sDebugPackageName);
        } catch (RuntimeException e) {
            if (!e.getMessage().contains("deadlock")) {
                throw e;
            }
        }

        verify(mPhoneInterfaceManager).logUssdRequestOutcome(
                anyInt(),
                eq(TelephonyStatsLog.USSD_REQUEST_REPORTED__OUTCOME__OUTCOME_ALLOWED));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_SEND_USSD_REQUEST)
    public void testHandleUssdRequest_CallForwarding_Interrogate_Success()
           throws PackageManager.NameNotFoundException {
        prepareHandleUssdRequestTests();

        // When the caller of handleUssdRequest is none of the privileged apps, but the request
        // is a call forwarding interrogation MMI code, the request should go through.
        String ussdRequest = "*#62#";
        ResultReceiver callback = mock(ResultReceiver.class);

        // Should not throw SecurityException. It will throw RuntimeException because of deadlock
        // since we are calling it from the main thread. Reaching that point means the security
        // check passed.
        try {
            mPhoneInterfaceManager.handleUssdRequest(SUB_ID, ussdRequest, callback,
                    sDebugPackageName);
        } catch (RuntimeException e) {
            if (!e.getMessage().contains("deadlock")) {
                throw e;
            }
        }

        verify(mPhoneInterfaceManager).logUssdRequestOutcome(
                anyInt(),
                eq(TelephonyStatsLog.USSD_REQUEST_REPORTED__OUTCOME__OUTCOME_ALLOWED));
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_SEND_USSD_REQUEST)
    public void testHandleUssdRequest_CallForwarding_Erasure_Success()
           throws PackageManager.NameNotFoundException {
        prepareHandleUssdRequestTests();

        // When the caller of handleUssdRequest is none of the privileged apps, but the request
        // is a call forwarding erasure MMI code, the request should go through.
        String ussdRequest = "##21#";
        ResultReceiver callback = mock(ResultReceiver.class);

        // Should not throw SecurityException. It will throw RuntimeException because of deadlock
        // since we are calling it from the main thread. Reaching that point means the security
        // check passed.
        try {
            mPhoneInterfaceManager.handleUssdRequest(SUB_ID, ussdRequest, callback,
                    sDebugPackageName);
        } catch (RuntimeException e) {
            if (!e.getMessage().contains("deadlock")) {
                throw e;
            }
        }

        verify(mPhoneInterfaceManager).logUssdRequestOutcome(
                anyInt(),
                eq(TelephonyStatsLog.USSD_REQUEST_REPORTED__OUTCOME__OUTCOME_ALLOWED));
    }

    @Test
    public void testGetWorkSource_withPackageName_usesProvidedPackageName() {
        int uid = 12345;
        String packageName = "com.example.app";

        WorkSource ws = mPhoneInterfaceManager.getWorkSource(uid, packageName);

        assertNotNull(ws);
        assertEquals(uid, ws.getUid(0));
        assertEquals(packageName, ws.getPackageName(0));
    }

    @Test
    public void testGetWorkSource_emptyPackageName_resolvesFromPackageManager() {
        int uid = 12345;
        String resolvedPackageName = "com.resolved.app";
        when(mPackageManager.getNameForUid(uid)).thenReturn(resolvedPackageName);

        WorkSource ws = mPhoneInterfaceManager.getWorkSource(uid, "");

        assertNotNull(ws);
        assertEquals(uid, ws.getUid(0));
        assertEquals(resolvedPackageName, ws.getPackageName(0));
    }

    @Test
    public void testGetWorkSource_nullPackageName_resolvesFromPackageManager() {
        int uid = 12345;
        String resolvedPackageName = "com.resolved.app";
        when(mPackageManager.getNameForUid(uid)).thenReturn(resolvedPackageName);

        WorkSource ws = mPhoneInterfaceManager.getWorkSource(uid, null);

        assertNotNull(ws);
        assertEquals(uid, ws.getUid(0));
        assertEquals(resolvedPackageName, ws.getPackageName(0));
    }

    @Test
    public void testGetWorkSource_nullPackageName_resolutionFails_fallbackToUnknown() {
        int uid = 12345;
        when(mPackageManager.getNameForUid(uid)).thenReturn(null);

        WorkSource ws = mPhoneInterfaceManager.getWorkSource(uid, null);

        assertNotNull(ws);
        assertEquals(uid, ws.getUid(0));
        assertEquals("unknown", ws.getPackageName(0));
    }

    @Test
    public void testGetWorkSource_rootUid_nullPackageName_fallbackToRoot() {
        int uid = Process.ROOT_UID;
        when(mPackageManager.getNameForUid(uid)).thenReturn(null);

        WorkSource ws = mPhoneInterfaceManager.getWorkSource(uid, null);

        assertNotNull(ws);
        assertEquals(uid, ws.getUid(0));
        assertEquals("root", ws.getPackageName(0));
    }

    @Test
    public void testRequestSignalStrengthUpdate_flagDisabled() {
        mPhoneInterfaceManager.setFeatureFlags(mFeatureFlags);
        doReturn(false).when(mFeatureFlags).requestSignalStrength();
        ISignalStrengthOutcomeReceiver cb = mock(ISignalStrengthOutcomeReceiver.class);

        assertThrows(UnsupportedOperationException.class, () -> {
            mPhoneInterfaceManager.requestSignalStrengthUpdate(
                    SubscriptionManager.INVALID_SUBSCRIPTION_ID, cb, sDebugPackageName, null);
        });
    }

    @Test
    @EnableFlags(Flags.FLAG_REQUEST_SIGNAL_STRENGTH)
    public void testRequestSignalStrengthUpdate_invalidSubId() {
        mPhoneInterfaceManager.setFeatureFlags(mFeatureFlags);
        doReturn(true).when(mFeatureFlags).requestSignalStrength();
        ISignalStrengthOutcomeReceiver cb = mock(ISignalStrengthOutcomeReceiver.class);

        assertThrows(IllegalArgumentException.class, () -> {
            mPhoneInterfaceManager.requestSignalStrengthUpdate(
                    -2, cb, sDebugPackageName, null);
        });
    }

    @Test
    @EnableFlags(Flags.FLAG_REQUEST_SIGNAL_STRENGTH)
    public void testRequestSignalStrengthUpdate_phoneNull() throws RemoteException {
        mPhoneInterfaceManager.setFeatureFlags(mFeatureFlags);
        doReturn(true).when(mFeatureFlags).requestSignalStrength();
        int invalidPhoneId = PhoneFactory.getPhones().length;
        doReturn(invalidPhoneId).when(mSubscriptionManagerService).getPhoneId(anyInt());
        ISignalStrengthOutcomeReceiver cb = mock(ISignalStrengthOutcomeReceiver.class);

        // passing a subId that has no phone associated in the test environment
        mPhoneInterfaceManager.requestSignalStrengthUpdate(
                9999, cb, sDebugPackageName, null);

        verify(cb).onError(any());
    }

    @Test
    @EnableFlags(Flags.FLAG_REQUEST_SIGNAL_STRENGTH)
    public void testRequestSignalStrengthUpdate_success() {
        mPhoneInterfaceManager.setFeatureFlags(mFeatureFlags);
        doReturn(true).when(mFeatureFlags).requestSignalStrength();
        ISignalStrengthOutcomeReceiver cb = mock(ISignalStrengthOutcomeReceiver.class);

        mPhoneInterfaceManager.requestSignalStrengthUpdate(
                SubscriptionManager.INVALID_SUBSCRIPTION_ID, cb, sDebugPackageName, null);

        TestableLooper.get(this).processAllMessages();

        verify(mPhone).requestSignalStrengthUpdate(any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_REQUEST_SIGNAL_STRENGTH)
    public void testRequestSignalStrengthUpdate_done_success() throws RemoteException {
        mPhoneInterfaceManager.setFeatureFlags(mFeatureFlags);
        doReturn(true).when(mFeatureFlags).requestSignalStrength();
        ISignalStrengthOutcomeReceiver cb = mock(ISignalStrengthOutcomeReceiver.class);

        mPhoneInterfaceManager.requestSignalStrengthUpdate(
                SubscriptionManager.INVALID_SUBSCRIPTION_ID, cb, sDebugPackageName, null);

        TestableLooper.get(this).processAllMessages();

        ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(mPhone).requestSignalStrengthUpdate(messageCaptor.capture(), any());
        Message onCompleted = messageCaptor.getValue();

        SignalStrength signalStrength = mock(SignalStrength.class);
        AsyncResult.forMessage(onCompleted, signalStrength, null);
        onCompleted.sendToTarget();
        TestableLooper.get(this).processAllMessages();

        verify(cb).onResult(signalStrength);
    }

    @Test
    @EnableFlags(Flags.FLAG_REQUEST_SIGNAL_STRENGTH)
    public void testRequestSignalStrengthUpdate_done_exception() throws RemoteException {
        mPhoneInterfaceManager.setFeatureFlags(mFeatureFlags);
        doReturn(true).when(mFeatureFlags).requestSignalStrength();
        ISignalStrengthOutcomeReceiver cb = mock(ISignalStrengthOutcomeReceiver.class);

        mPhoneInterfaceManager.requestSignalStrengthUpdate(
                SubscriptionManager.INVALID_SUBSCRIPTION_ID, cb, sDebugPackageName, null);

        TestableLooper.get(this).processAllMessages();

        ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(mPhone).requestSignalStrengthUpdate(messageCaptor.capture(), any());
        Message onCompleted = messageCaptor.getValue();

        Exception ex = new Exception("Test exception");
        AsyncResult.forMessage(onCompleted, null, ex);
        onCompleted.sendToTarget();
        TestableLooper.get(this).processAllMessages();

        verify(cb).onError(any(ParcelableException.class));
    }

    @Test
    @EnableFlags(Flags.FLAG_REQUEST_SIGNAL_STRENGTH)
    public void testRequestSignalStrengthUpdate_done_null() throws RemoteException {
        mPhoneInterfaceManager.setFeatureFlags(mFeatureFlags);
        doReturn(true).when(mFeatureFlags).requestSignalStrength();
        ISignalStrengthOutcomeReceiver cb = mock(ISignalStrengthOutcomeReceiver.class);

        mPhoneInterfaceManager.requestSignalStrengthUpdate(
                SubscriptionManager.INVALID_SUBSCRIPTION_ID, cb, sDebugPackageName, null);

        TestableLooper.get(this).processAllMessages();

        ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(mPhone).requestSignalStrengthUpdate(messageCaptor.capture(), any());
        Message onCompleted = messageCaptor.getValue();

        AsyncResult.forMessage(onCompleted, null, null);
        onCompleted.sendToTarget();
        TestableLooper.get(this).processAllMessages();

        verify(cb).onError(any(ParcelableException.class));
    }

    @Test
    public void testSetCarrierTestOverride_invalidSubId_fallsBackToDefaultPhone() {
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();
        Phone defaultPhone = mock(Phone.class);
        doReturn(defaultPhone).when(mPhoneInterfaceManager).getDefaultPhone();
        when(defaultPhone.getCarrierPrivilegesTracker()).thenReturn(null);

        mPhoneInterfaceManager.setCarrierTestOverride(
                SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                "mccmnc", "imsi", "iccid", "gid1", "gid2", "plmn", "spn",
                "carrierPrivilegeRules", "apn");

        verify(defaultPhone).setCarrierTestOverride(
                eq("mccmnc"), eq("imsi"), eq("iccid"), eq("gid1"), eq("gid2"),
                eq("plmn"), eq("spn"), eq("carrierPrivilegeRules"), eq("apn"));
    }

    @Test
    public void testSetCarrierTestOverride_inactiveSubId_doesNotFallbackToDefaultPhone() {
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();
        Phone defaultPhone = mock(Phone.class);
        doReturn(defaultPhone).when(mPhoneInterfaceManager).getDefaultPhone();

        int inactiveSubId = 9999;
        mPhoneInterfaceManager.setCarrierTestOverride(
                inactiveSubId,
                "mccmnc", "imsi", "iccid", "gid1", "gid2", "plmn", "spn",
                "carrierPrivilegeRules", "apn");

        // Verify that the default phone was not used as a fallback
        verify(defaultPhone, never()).setCarrierTestOverride(
                anyString(), anyString(), anyString(), anyString(), anyString(),
                anyString(), anyString(), anyString(), anyString());
    }

    // --- Security Tests for ISD-R Bypass ---

    private static final String ISDR_AID = "A0000005591010FFFFFFFF8900000100";
    private static final String ISDR_AID_LOWERCASE = "a0000005591010ffffffff8900000100";
    private static final String NON_ISDR_AID = "A0000005591010FFFFFFFF8900000200";


    private void mockLpaPackage(String packageName) {
        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = new ServiceInfo();
        resolveInfo.serviceInfo.packageName = packageName;
        resolveInfo.serviceInfo.name = "MockLpaService";
        resolveInfo.serviceInfo.permission = Manifest.permission.BIND_EUICC_SERVICE;
        resolveInfo.filter = new IntentFilter();
        resolveInfo.filter.setPriority(1);

        when(mPackageManager.queryIntentServices(any(Intent.class), anyInt()))
                .thenReturn(Collections.singletonList(resolveInfo));

        when(mPackageManager.checkPermission(
                        eq(Manifest.permission.WRITE_EMBEDDED_SUBSCRIPTIONS), eq(packageName)))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        doReturn(new String[] {sDebugPackageName})
                .when(mPackageManager)
                .getPackagesForUid(Process.myUid());
    }

    private void mockOpenLogicalChannel(int channelId, byte[] selectResponse, Throwable exception) {
        doReturn(mUiccPort).when(mUiccController).getUiccPort(anyInt());
        Answer<Void> answer =
                invocation -> {
                    Message onCompleted = invocation.getArgument(2);
                    int[] result = null;
                    if (exception == null) {
                        if (selectResponse == null) {
                            result = new int[] {channelId};
                        } else {
                            result = new int[1 + selectResponse.length];
                            result[0] = channelId;
                            for (int i = 0; i < selectResponse.length; i++) {
                                result[i + 1] = selectResponse[i] & 0xFF;
                            }
                        }
                    }
                    AsyncResult.forMessage(onCompleted, result, exception);
                    onCompleted.sendToTarget();
                    return null;
                };
        doAnswer(answer)
                .when(mUiccPort)
                .iccOpenLogicalChannel(nullable(String.class), anyInt(), any(Message.class));
    }

    private void mockTransmitApduLogicalChannel(int sw1, int sw2, String response) {
        doReturn(mUiccPort).when(mUiccController).getUiccPort(anyInt());
        Answer<Void> answer =
                invocation -> {
                    Message onCompleted = invocation.getArgument(7);
                    IccIoResult result = new IccIoResult(sw1, sw2, response);
                    AsyncResult.forMessage(onCompleted, result, null);
                    onCompleted.sendToTarget();
                    return null;
                };
        doAnswer(answer)
                .when(mUiccPort)
                .iccTransmitApduLogicalChannel(
                        anyInt(),
                        anyInt(),
                        anyInt(),
                        anyInt(),
                        anyInt(),
                        anyInt(),
                        nullable(String.class),
                        any(Message.class));
    }

    private void mockTransmitApduBasicChannel(int sw1, int sw2, String response) {
        doReturn(mUiccPort).when(mUiccController).getUiccPort(anyInt());
        Answer<Void> answer =
                invocation -> {
                    Message onCompleted = invocation.getArgument(6);
                    IccIoResult result = new IccIoResult(sw1, sw2, response);
                    AsyncResult.forMessage(onCompleted, result, null);
                    onCompleted.sendToTarget();
                    return null;
                };
        doAnswer(answer)
                .when(mUiccPort)
                .iccTransmitApduBasicChannel(
                        anyInt(),
                        anyInt(),
                        anyInt(),
                        anyInt(),
                        anyInt(),
                        nullable(String.class),
                        any(Message.class));
    }

    private void runWithLooper(Runnable runnable) throws Throwable {
        final AtomicReference<Throwable> exceptionRef = new AtomicReference<>();
        final AtomicBoolean done = new AtomicBoolean(false);
        final Object lock = new Object();
        Thread thread =
                new Thread(
                        () -> {
                            try {
                                runnable.run();
                            } catch (Throwable t) {
                                exceptionRef.set(t);
                            } finally {
                                synchronized (lock) {
                                    done.set(true);
                                    lock.notifyAll();
                                }
                            }
                        });
        thread.start();

        synchronized (lock) {
            while (!done.get()) {
                TestableLooper.get(this).processAllMessages();
                try {
                    lock.wait(10);
                } catch (InterruptedException e) {
                    // ignore
                }
            }
        }

        thread.join();
        if (exceptionRef.get() != null) {
            throw exceptionRef.get();
        }
    }

    @Test
    public void testOpenLogical_isdr_lpa_success() throws Throwable {
        mockLpaPackage("com.android.lpa");
        mockOpenLogicalChannel(1, null, null);

        IccLogicalChannelRequest request = new IccLogicalChannelRequest();
        request.aid = ISDR_AID;
        request.callingPackage = "com.android.lpa";
        request.slotIndex = 0;

        runWithLooper(
                () -> {
                    IccOpenLogicalChannelResponse response =
                            mPhoneInterfaceManager.iccOpenLogicalChannel(request);
                    assertEquals(1, response.getChannel());
                    assertEquals(
                            IccOpenLogicalChannelResponse.STATUS_NO_ERROR, response.getStatus());
                });
    }

    @Test
    public void testOpenLogical_nonIsdr_success() throws Throwable {
        mockLpaPackage("com.android.lpa");
        mockOpenLogicalChannel(2, null, null);

        IccLogicalChannelRequest request = new IccLogicalChannelRequest();
        request.aid = NON_ISDR_AID;
        request.callingPackage = "com.android.not.lpa";
        request.slotIndex = 0;

        runWithLooper(
                () -> {
                    IccOpenLogicalChannelResponse response =
                            mPhoneInterfaceManager.iccOpenLogicalChannel(request);
                    assertEquals(2, response.getChannel());
                    assertEquals(
                            IccOpenLogicalChannelResponse.STATUS_NO_ERROR, response.getStatus());
                });
    }

    @Test
    public void testOpenLogical_isdrBypass_throwsSecurityException() throws Throwable {
        mockLpaPackage("com.android.lpa");

        // Case 1: Standard AID
        IccLogicalChannelRequest request1 = new IccLogicalChannelRequest();
        request1.aid = ISDR_AID;
        request1.callingPackage = "com.android.not.lpa";
        request1.slotIndex = 0;
        runWithLooper(
                () -> {
                    assertThrows(
                            SecurityException.class,
                            () -> mPhoneInterfaceManager.iccOpenLogicalChannel(request1));
                });

        // Case 2: Lowercase AID
        IccLogicalChannelRequest request2 = new IccLogicalChannelRequest();
        request2.aid = ISDR_AID_LOWERCASE;
        request2.callingPackage = "com.android.not.lpa";
        request2.slotIndex = 0;
        runWithLooper(
                () -> {
                    assertThrows(
                            SecurityException.class,
                            () -> mPhoneInterfaceManager.iccOpenLogicalChannel(request2));
                });
    }

    @Test
    public void testTransmitLogical_selectIsdr_lpa_success() throws Throwable {
        mockLpaPackage(sDebugPackageName);
        mockTransmitApduLogicalChannel(0x90, 0x00, null);

        runWithLooper(
                () -> {
                    String response =
                            mPhoneInterfaceManager.iccTransmitApduLogicalChannel(
                                    1, sDebugPackageName, 1, 0, 0xA4, 0x04, 0, 0, ISDR_AID);
                    assertEquals("9000", response);
                });
    }

    @Test
    public void testTransmitLogical_selectNonIsdr_success() throws Throwable {
        mockLpaPackage("com.android.lpa");
        mockTransmitApduLogicalChannel(0x90, 0x00, null);

        runWithLooper(
                () -> {
                    String response =
                            mPhoneInterfaceManager.iccTransmitApduLogicalChannel(
                                    1, "com.android.lpa", 1, 0, 0xA4, 0x04, 0, 0, NON_ISDR_AID);
                    assertEquals("9000", response);
                });
    }

    @Test
    public void testTransmitLogical_nonSelectIsdr_success() throws Throwable {
        mockLpaPackage("com.android.lpa");
        mockTransmitApduLogicalChannel(0x90, 0x00, null);

        runWithLooper(
                () -> {
                    String response =
                            mPhoneInterfaceManager.iccTransmitApduLogicalChannel(
                                    1, "com.android.lpa", 1, 0, 0xF2, 0x04, 0, 0, ISDR_AID);
                    assertEquals("9000", response);
                });
    }

    @Test
    public void testTransmitLogical_selectIsdrBypass_throwsSecurityException() throws Throwable {
        mockLpaPackage("com.android.lpa");

        // Case 1: Standard AID
        runWithLooper(
                () -> {
                    assertThrows(
                            SecurityException.class,
                            () ->
                                    mPhoneInterfaceManager.iccTransmitApduLogicalChannel(
                                            1,
                                            "com.android.not.lpa",
                                            1,
                                            0,
                                            0xA4,
                                            0x04,
                                            0,
                                            0,
                                            ISDR_AID));
                });

        // Case 2: Lowercase AID
        runWithLooper(
                () -> {
                    assertThrows(
                            SecurityException.class,
                            () ->
                                    mPhoneInterfaceManager.iccTransmitApduLogicalChannel(
                                            1,
                                            "com.android.not.lpa",
                                            1,
                                            0,
                                            0xA4,
                                            0x04,
                                            0,
                                            0,
                                            ISDR_AID_LOWERCASE));
                });
        // Case 3: Truncation bypass (0x1A4 instead of 0xA4, 0x104 instead of 0x04)
        runWithLooper(
                () -> {
                    assertThrows(
                            SecurityException.class,
                            () ->
                                    mPhoneInterfaceManager.iccTransmitApduLogicalChannel(
                                            1,
                                            "com.android.not.lpa",
                                            1,
                                            0,
                                            0x1A4,
                                            0x104,
                                            0,
                                            0,
                                            ISDR_AID));
                });
    }

    @Test
    public void testTransmitBasic_selectIsdr_lpa_success() throws Throwable {
        mockLpaPackage("com.android.lpa");
        mockTransmitApduBasicChannel(0x90, 0x00, null);

        runWithLooper(
                () -> {
                    String response =
                            mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                                    1, "com.android.lpa", 0, 0xA4, 0x04, 0, 0, ISDR_AID);
                    assertEquals("9000", response);
                });
    }

    @Test
    public void testTransmitBasic_selectNonIsdr_success() throws Throwable {
        mockLpaPackage("com.android.lpa");
        mockTransmitApduBasicChannel(0x90, 0x00, null);

        runWithLooper(
                () -> {
                    String response =
                            mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                                    1, "com.android.not.lpa", 0, 0xA4, 0x04, 0, 0, NON_ISDR_AID);
                    assertEquals("9000", response);
                });
    }

    @Test
    public void testTransmitBasic_nonSelectIsdr_success() throws Throwable {
        mockLpaPackage("com.android.lpa");
        mockTransmitApduBasicChannel(0x90, 0x00, null);

        runWithLooper(
                () -> {
                    String response =
                            mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                                    1, "com.android.not.lpa", 0, 0xF2, 0x04, 0, 0, ISDR_AID);
                    assertEquals("9000", response);
                });
    }

    @Test
    public void testTransmitBasic_selectIsdrBypass_throwsSecurityException() throws Throwable {
        mockLpaPackage("com.android.lpa");

        // Case 1: Standard AID
        runWithLooper(
                () -> {
                    assertThrows(
                            SecurityException.class,
                            () ->
                                    mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                                            1,
                                            "com.android.not.lpa",
                                            0,
                                            0xA4,
                                            0x04,
                                            0,
                                            0,
                                            ISDR_AID));
                });

        // Case 2: Lowercase AID
        runWithLooper(
                () -> {
                    assertThrows(
                            SecurityException.class,
                            () ->
                                    mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                                            1,
                                            "com.android.not.lpa",
                                            0,
                                            0xA4,
                                            0x04,
                                            0,
                                            0,
                                            ISDR_AID_LOWERCASE));
                });
        // Case 3: Truncation bypass (0x1A4 instead of 0xA4, 0x104 instead of 0x04)
        runWithLooper(
                () -> {
                    assertThrows(
                            SecurityException.class,
                            () ->
                                    mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                                            1,
                                            "com.android.not.lpa",
                                            0,
                                            0x1A4,
                                            0x104,
                                            0,
                                            0,
                                            ISDR_AID));
                });
    }

    @Test
    @EnableFlags(Flags.FLAG_RADIO_POWER_RACE_FIX)
    public void testSetRadioPowerForReason_bridgesToMainThreadHandler() {
        mPhoneInterfaceManager.setFeatureFlags(mFeatureFlags);
        doReturn(true).when(mFeatureFlags).radioPowerRaceFix();
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();

        mPhoneInterfaceManager.requestRadioPowerOffForReason(
                SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                TelephonyManager.RADIO_POWER_REASON_THERMAL);

        TestableLooper.get(this).processAllMessages();

        verify(PhoneFactory.getPhones()[0]).setRadioPowerForReason(
                false, TelephonyManager.RADIO_POWER_REASON_THERMAL);
    }

    @Test
    @EnableFlags(Flags.FLAG_RADIO_POWER_RACE_FIX)
    public void testSetRadioPowerForReason_asyncBridge() throws Exception {
        mPhoneInterfaceManager.setFeatureFlags(mFeatureFlags);
        doReturn(true).when(mFeatureFlags).radioPowerRaceFix();
        doNothing().when(mPhoneInterfaceManager).enforceModifyPermission();

        CompletableFuture<Boolean> future =
                CompletableFuture.supplyAsync(() ->
                        mPhoneInterfaceManager.requestRadioPowerOffForReason(
                                SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                                TelephonyManager.RADIO_POWER_REASON_THERMAL));

        long startTime = System.currentTimeMillis();
        while (!future.isDone() && (System.currentTimeMillis() - startTime < 5000)) {
            TestableLooper.get(this).processAllMessages();
        }

        org.junit.Assert.assertTrue(future.get());
        verify(PhoneFactory.getPhones()[0]).setRadioPowerForReason(
                false, TelephonyManager.RADIO_POWER_REASON_THERMAL);
    }

    @Test
    @EnableFlags(Flags.FLAG_CAT_SERVICE_COARSE_LOCK_DEADLOCK_FIX)
    public void testSupplyPin_modemHang_timesOut() {
        // 1. Mock IccCard
        IccCard mockIccCard = mock(IccCard.class);
        doReturn(mockIccCard).when(mPhone).getIccCard();

        // We want to simulate modem hang, so we do NOT call the callback.
        doNothing().when(mockIccCard).supplyPin(anyString(), any(Message.class));

        // 2. Lower the timeout for testing to avoid 30s wait.
        long oldTimeout = PhoneInterfaceManager.UnlockSim.sUnlockSimTimeoutMillis;
        PhoneInterfaceManager.UnlockSim.sUnlockSimTimeoutMillis = 100L; // 100ms

        try {
            // 3. Call the API
            long startTime = SystemClock.elapsedRealtime();
            int[] result = mPhoneInterfaceManager.supplyPinReportResultForSubscriber(1, "1234");
            long endTime = SystemClock.elapsedRealtime();

            // 4. Verify result is failure and it returned quickly
            assertEquals(PhoneConstants.PIN_GENERAL_FAILURE, result[0]);
            assertEquals(-1, result[1]); // retry count
            assertTrue("Should timeout quickly", (endTime - startTime) < 5000);
        } finally {
            // Restore timeout
            PhoneInterfaceManager.UnlockSim.sUnlockSimTimeoutMillis = oldTimeout;
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_CAT_SERVICE_COARSE_LOCK_DEADLOCK_FIX)
    public void testSupplyPuk_modemHang_timesOut() {
        // 1. Mock IccCard
        IccCard mockIccCard = mock(IccCard.class);
        doReturn(mockIccCard).when(mPhone).getIccCard();

        // We want to simulate modem hang, so we do NOT call the callback.
        doNothing().when(mockIccCard).supplyPuk(anyString(), anyString(), any(Message.class));

        // 2. Lower the timeout for testing to avoid 30s wait.
        long oldTimeout = PhoneInterfaceManager.UnlockSim.sUnlockSimTimeoutMillis;
        PhoneInterfaceManager.UnlockSim.sUnlockSimTimeoutMillis = 100L; // 100ms

        try {
            // 3. Call the API
            long startTime = SystemClock.elapsedRealtime();
            int[] result = mPhoneInterfaceManager.supplyPukReportResultForSubscriber(
                    1, "12345678", "1234");
            long endTime = SystemClock.elapsedRealtime();

            // 4. Verify result is failure and it returned quickly
            assertEquals(PhoneConstants.PIN_GENERAL_FAILURE, result[0]);
            assertEquals(-1, result[1]); // retry count
            assertTrue("Should timeout quickly", (endTime - startTime) < 5000);
        } finally {
            // Restore timeout
            PhoneInterfaceManager.UnlockSim.sUnlockSimTimeoutMillis = oldTimeout;
        }
    }

    @Test
    public void testRequestNetworkScan_invalidCallingPackage_throwsSecurityException() {
        int subId = 1;
        String callingPackage = "com.spoofed.package";

        doThrow(SecurityException.class).when(mAppOps)
                .checkPackage(anyInt(), eq(callingPackage));

        assertThrows(SecurityException.class, () -> {
            mPhoneInterfaceManager.requestNetworkScan(
                    subId,
                    /* renounceFineLocationAccess= */ false,
                    /* request= */ null,
                    /* messenger= */ null,
                    /* binder= */ null,
                    callingPackage,
                    /* callingFeatureId= */ null);
        });

        verify(mAppOps).checkPackage(anyInt(), eq(callingPackage));
    }

    @Test
    public void testRequestNetworkScan_validCallingPackage_success() {
        int subId = 1;
        String callingPackage = "com.valid.carrier.package";

        // Instantiate a real NetworkScanRequest to prevent the NullPointerException
        // when getSpecifiers() is called internally.
        NetworkScanRequest request = new NetworkScanRequest(
                NetworkScanRequest.SCAN_TYPE_ONE_SHOT,
                new RadioAccessSpecifier[0],
                5, 5, true, 3, null);

        try {
            mPhoneInterfaceManager.requestNetworkScan(
                    subId,
                    /* renounceFineLocationAccess= */ false,
                    request,
                    /* messenger= */ null,
                    /* binder= */ null,
                    callingPackage,
                    /* callingFeatureId= */ null);
        } catch (Exception e) {
            // Catch any downstream exceptions (like location permission denials).
            // We only care that the package validation check was successfully reached and executed.
        }

        verify(mAppOps).checkPackage(anyInt(), eq(callingPackage));
    }

    @Test
    public void testOpenLogicalChannel_restrictedAids_noPerm_throws() throws Throwable {
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE),
                        eq("com.example.package")))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        String[] restrictedAids = {AID_ISD, AID_ARAM, AID_ARAD, AID_PKCS15};
        for (String aid : restrictedAids) {
            IccLogicalChannelRequest request = new IccLogicalChannelRequest();
            request.aid = aid;
            request.callingPackage = "com.example.package";
            request.slotIndex = 0;
            runWithLooper(
                    () -> {
                        assertThrows(
                                SecurityException.class,
                                () -> mPhoneInterfaceManager.iccOpenLogicalChannel(request));
                    });
        }
    }

    @Test
    public void testOpenLogicalChannel_restrictedAids_withModifyPermission_success()
            throws Throwable {
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE),
                        eq("com.example.package")))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        String[] restrictedAids = {AID_ISD, AID_ARAM, AID_ARAD, AID_PKCS15};
        for (String aid : restrictedAids) {
            IccLogicalChannelRequest request = new IccLogicalChannelRequest();
            request.aid = aid;
            request.callingPackage = "com.example.package";
            request.slotIndex = 0;
            runWithLooper(
                    () -> {
                        mPhoneInterfaceManager.iccOpenLogicalChannel(request);
                    });
        }
    }

    @Test
    public void testTransmitApduLogicalChannel_restricted_noPerm_throws() throws Throwable {
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE),
                        eq("com.example.package")))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        CarrierPrivilegesTracker cpt = mock(CarrierPrivilegesTracker.class);
        doReturn(cpt).when(mPhone).getCarrierPrivilegesTracker();
        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForUid(anyInt());

        mockTransmitApduLogicalChannel(0x90, 0x00, null);
        runWithLooper(
                () -> {
                    mPhoneInterfaceManager.iccTransmitApduLogicalChannel(
                            0, "com.example.package", 1, 0, 0xA4, 0x04, 0, 0, NON_ISDR_AID);
                });

        String[] restrictedAids = {AID_ISD, AID_ARAM, AID_ARAD, AID_PKCS15};
        for (String aid : restrictedAids) {
            runWithLooper(
                    () -> {
                        assertThrows(
                                SecurityException.class,
                                () ->
                                        mPhoneInterfaceManager.iccTransmitApduLogicalChannel(
                                                0,
                                                "com.example.package",
                                                1,
                                                0,
                                                0xA4,
                                                0x04,
                                                0,
                                                0,
                                                aid));
                    });
        }
    }

    @Test
    public void testTransmitApduLogicalChannel_selectRestrictedAids_withModifyPermission_success()
            throws Throwable {
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE),
                        eq("com.example.package")))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        String[] restrictedAids = {AID_ISD, AID_ARAM, AID_ARAD, AID_PKCS15};
        for (String aid : restrictedAids) {
            runWithLooper(
                    () -> {
                        mPhoneInterfaceManager.iccTransmitApduLogicalChannel(
                                0, "com.example.package", 1, 0, 0xA4, 0x04, 0, 0, aid);
                    });
        }
    }

    @Test
    public void testTransmitApduBasicChannel_restricted_noPerm_throws() throws Throwable {
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE),
                        eq("com.example.package")))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        CarrierPrivilegesTracker cpt = mock(CarrierPrivilegesTracker.class);
        doReturn(cpt).when(mPhone).getCarrierPrivilegesTracker();
        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForUid(anyInt());

        runWithLooper(
                () -> {
                    mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                            0, "com.example.package", 0, 0xA4, 0x04, 0, 0, NON_ISDR_AID);
                });

        String[] restrictedAids = {AID_ISD, AID_ARAM, AID_ARAD, AID_PKCS15};
        for (String aid : restrictedAids) {
            runWithLooper(
                    () -> {
                        assertThrows(
                                SecurityException.class,
                                () ->
                                        mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                                                0,
                                                "com.example.package",
                                                0,
                                                0xA4,
                                                0x04,
                                                0,
                                                0,
                                                aid));
                    });
        }
    }

    @Test
    public void testTransmitApduBasicChannel_selectRestrictedAids_withModifyPermission_success()
            throws Throwable {
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE),
                        eq("com.example.package")))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        String[] restrictedAids = {AID_ISD, AID_ARAM, AID_ARAD, AID_PKCS15};
        for (String aid : restrictedAids) {
            runWithLooper(
                    () -> {
                        mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                                0, "com.example.package", 0, 0xA4, 0x04, 0, 0, aid);
                    });
        }
    }

    @Test
    public void testOpenLogicalChannel_prefixMatching_restrictedAids_blocked() throws Throwable {
        doThrow(new SecurityException("No MODIFY_PHONE_STATE permission"))
                .when(mPhoneGlobals)
                .enforceCallingOrSelfPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE), nullable(String.class));

        String[] prefixRestrictedAids = {
            AID_ISD + "0102030405",
            AID_ARAM + "0102030405",
            AID_ARAD + "0102030405",
            AID_PKCS15 + "0102030405"
        };
        for (String aid : prefixRestrictedAids) {
            IccLogicalChannelRequest request = new IccLogicalChannelRequest();
            request.aid = aid;
            request.callingPackage = "com.example.package";
            request.slotIndex = 0;
            runWithLooper(
                    () -> {
                        assertThrows(
                                SecurityException.class,
                                () -> mPhoneInterfaceManager.iccOpenLogicalChannel(request));
                    });
        }
    }

    @Test
    public void testTransmitApduBasicChannel_nonSelectCommand_restrictedAids_allowed()
            throws Throwable {
        runWithLooper(
                () -> {
                    mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                            0, "com.example.package", 0, 0x80, 0x04, 0, 0, AID_ARAM);
                });
    }

    @Test
    public void testOpenLogicalChannel_restrictedAids_lpa_noPermission_throwsSecurityException()
            throws Throwable {
        mockLpaPackage("com.android.lpa");
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE), eq("com.android.lpa")))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        String[] restrictedAids = {AID_ISD, AID_ARAM, AID_ARAD, AID_PKCS15};
        for (String aid : restrictedAids) {
            IccLogicalChannelRequest request = new IccLogicalChannelRequest();
            request.aid = aid;
            request.callingPackage = "com.android.lpa";
            request.subId = 0;
            request.slotIndex = SubscriptionManager.INVALID_SIM_SLOT_INDEX;
            runWithLooper(
                    () -> {
                        assertThrows(
                                SecurityException.class,
                                () -> mPhoneInterfaceManager.iccOpenLogicalChannel(request));
                    });
        }
    }

    @Test
    public void testTransmitApduLogicalChannel_selectRestrictedAids_lpa_noPermission_throws()
            throws Throwable {
        mockLpaPackage("com.android.lpa");
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE), eq("com.android.lpa")))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        String[] restrictedAids = {AID_ISD, AID_ARAM, AID_ARAD, AID_PKCS15};
        for (String aid : restrictedAids) {
            runWithLooper(
                    () -> {
                        assertThrows(
                                SecurityException.class,
                                () ->
                                        mPhoneInterfaceManager.iccTransmitApduLogicalChannel(
                                                0, "com.android.lpa", 1, 0, 0xA4, 0x04, 0, 0, aid));
                    });
        }
    }

    @Test
    public void testTransmitApduBasicChannel_selectRestrictedAids_lpa_noPermission_throws()
            throws Throwable {
        mockLpaPackage("com.android.lpa");
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE), eq("com.android.lpa")))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        String[] restrictedAids = {AID_ISD, AID_ARAM, AID_ARAD, AID_PKCS15};
        for (String aid : restrictedAids) {
            runWithLooper(
                    () -> {
                        assertThrows(
                                SecurityException.class,
                                () ->
                                        mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                                                0, "com.android.lpa", 0, 0xA4, 0x04, 0, 0, aid));
                    });
        }
    }

    @Test
    public void testOpenLogicalChannel_isdr_notLpa_withModifyPermission_throws() throws Throwable {
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE),
                        eq("com.example.not.lpa")))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        IccLogicalChannelRequest request = new IccLogicalChannelRequest();
        request.aid = ISDR_AID;
        request.callingPackage = "com.example.not.lpa";
        request.subId = 0;
        request.slotIndex = SubscriptionManager.INVALID_SIM_SLOT_INDEX;
        runWithLooper(
                () -> {
                    assertThrows(
                            SecurityException.class,
                            () -> mPhoneInterfaceManager.iccOpenLogicalChannel(request));
                });
    }

    @Test
    public void testTransmitApduLogicalChannel_selectIsdr_notLpa_withModifyPermission_throws()
            throws Throwable {
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE),
                        eq("com.example.not.lpa")))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        runWithLooper(
                () -> {
                    assertThrows(
                            SecurityException.class,
                            () ->
                                    mPhoneInterfaceManager.iccTransmitApduLogicalChannel(
                                            0,
                                            "com.example.not.lpa",
                                            1,
                                            0,
                                            0xA4,
                                            0x04,
                                            0,
                                            0,
                                            ISDR_AID));
                });
    }

    private void runOpenLogicalDefaultAidTest(@Nullable String aid) throws Throwable {
        mockOpenLogicalChannel(1, null, null);
        IccLogicalChannelRequest request = new IccLogicalChannelRequest();
        request.aid = aid;
        request.callingPackage = "com.example.package";
        request.subId = 0;
        request.slotIndex = SubscriptionManager.INVALID_SIM_SLOT_INDEX;
        runWithLooper(
                () -> {
                    IccOpenLogicalChannelResponse response =
                            mPhoneInterfaceManager.iccOpenLogicalChannel(request);
                    assertEquals(1, response.getChannel());
                    assertEquals(
                            IccOpenLogicalChannelResponse.STATUS_NO_ERROR, response.getStatus());
                });
    }

    @Test
    public void testOpenLogical_defaultAidNull_noPermission_success() throws Throwable {
        runOpenLogicalDefaultAidTest(null);
    }

    @Test
    public void testOpenLogical_defaultAidEmpty_noPermission_success() throws Throwable {
        runOpenLogicalDefaultAidTest("");
    }

    @Test
    public void testOpenLogical_defaultAid_unprovisionedEuicc_throwsSecurityException()
            throws Throwable {
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE),
                        eq("com.example.package")))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        UiccSlot slot = mock(UiccSlot.class);
        doReturn(true).when(slot).isEuicc();
        doReturn(slot).when(mUiccController).getUiccSlotForPhone(anyInt());
        doReturn(SubscriptionManager.INVALID_SUBSCRIPTION_ID).when(mPhone).getSubId();
        IccCard mockIccCard = mock(IccCard.class);
        doReturn(true).when(mockIccCard).isEmptyProfile();
        doReturn(mockIccCard).when(mPhone).getIccCard();

        IccLogicalChannelRequest request = new IccLogicalChannelRequest();
        request.aid = "";
        request.callingPackage = "com.example.package";
        request.subId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
        request.slotIndex = 0;

        runWithLooper(
                () -> {
                    assertThrows(
                            SecurityException.class,
                            () -> mPhoneInterfaceManager.iccOpenLogicalChannel(request));
                });
    }

    @Test
    public void
            testOpenLogical_defaultAid_unprovisionedEuicc_lpa_noPermission_throwsSecurityException()
                    throws Throwable {
        mockLpaPackage("com.android.lpa");
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE), eq("com.android.lpa")))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        UiccSlot slot = mock(UiccSlot.class);
        doReturn(true).when(slot).isEuicc();
        doReturn(slot).when(mUiccController).getUiccSlotForPhone(anyInt());
        doReturn(SubscriptionManager.INVALID_SUBSCRIPTION_ID).when(mPhone).getSubId();
        IccCard mockIccCard = mock(IccCard.class);
        doReturn(true).when(mockIccCard).isEmptyProfile();
        doReturn(mockIccCard).when(mPhone).getIccCard();

        IccLogicalChannelRequest request = new IccLogicalChannelRequest();
        request.aid = "";
        request.callingPackage = "com.android.lpa";
        request.subId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
        request.slotIndex = 0;

        runWithLooper(
                () -> {
                    assertThrows(
                            SecurityException.class,
                            () -> mPhoneInterfaceManager.iccOpenLogicalChannel(request));
                });
    }

    @Test
    public void testOpenLogical_defaultAid_unprovisionedEuicc_lpa_withModifyPermission_success()
            throws Throwable {
        mockLpaPackage("com.android.lpa");
        mockOpenLogicalChannel(1, null, null);

        UiccSlot slot = mock(UiccSlot.class);
        doReturn(true).when(slot).isEuicc();
        doReturn(slot).when(mUiccController).getUiccSlotForPhone(anyInt());
        doReturn(SubscriptionManager.INVALID_SUBSCRIPTION_ID).when(mPhone).getSubId();
        IccCard mockIccCard = mock(IccCard.class);
        doReturn(true).when(mockIccCard).isEmptyProfile();
        doReturn(mockIccCard).when(mPhone).getIccCard();

        IccLogicalChannelRequest request = new IccLogicalChannelRequest();
        request.aid = "";
        request.callingPackage = "com.android.lpa";
        request.subId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
        request.slotIndex = 0;

        runWithLooper(
                () -> {
                    IccOpenLogicalChannelResponse response =
                            mPhoneInterfaceManager.iccOpenLogicalChannel(request);
                    assertEquals(1, response.getChannel());
                    assertEquals(
                            IccOpenLogicalChannelResponse.STATUS_NO_ERROR, response.getStatus());
                });
    }

    @Test
    public void testEnforceModifyPermission_nullCallingPackage_checksCallerOrSelf() {
        doThrow(new SecurityException("No MODIFY_PHONE_STATE permission"))
                .when(mPhoneGlobals)
                .enforceCallingOrSelfPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE), nullable(String.class));

        assertThrows(
                SecurityException.class, () -> mPhoneInterfaceManager.enforceModifyPermission());
    }

    @Test
    public void testEnforceModifyPermission_unauthorizedPackage_throwsSecurityException()
            throws Throwable {
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE),
                        eq("com.unauthorized.app")))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        IccLogicalChannelRequest request = new IccLogicalChannelRequest();
        request.aid = AID_ISD;
        request.callingPackage = "com.unauthorized.app";
        request.slotIndex = 0;

        runWithLooper(
                () -> {
                    assertThrows(
                            SecurityException.class,
                            () -> mPhoneInterfaceManager.iccOpenLogicalChannel(request));
                });
    }

    @Test
    public void testEnforceModifyPermission_authorizedPackage_success() throws Throwable {
        when(mPackageManager.checkPermission(
                        eq(android.Manifest.permission.MODIFY_PHONE_STATE),
                        eq("com.authorized.app")))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        mockOpenLogicalChannel(1, null, null);
        IccLogicalChannelRequest request = new IccLogicalChannelRequest();
        request.aid = AID_ARAM;
        request.callingPackage = "com.authorized.app";
        request.slotIndex = 0;

        runWithLooper(
                () -> {
                    mPhoneInterfaceManager.iccOpenLogicalChannel(request);
                });
    }

    private void runTransmitBasicDefaultAidTest(int command, @Nullable String aid)
            throws Throwable {
        mockTransmitApduBasicChannel(0x90, 0x00, null);
        runWithLooper(
                () -> {
                    String response =
                            mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                                    0, "com.example.package", 0, command, 0x04, 0, 0, aid);
                    assertEquals("9000", response);
                });
    }

    private void runTransmitLogicalDefaultAidTest(int command, @Nullable String aid)
            throws Throwable {
        mockTransmitApduLogicalChannel(0x90, 0x00, null);
        runWithLooper(
                () -> {
                    String response =
                            mPhoneInterfaceManager.iccTransmitApduLogicalChannel(
                                    0, "com.example.package", 1, 0, command, 0x04, 0, 0, aid);
                    assertEquals("9000", response);
                });
    }

    @Test
    public void testTransmitBasic_selectDefaultAidNull_noPermission_success() throws Throwable {
        runTransmitBasicDefaultAidTest(0xA4, null);
    }

    @Test
    public void testTransmitBasic_selectDefaultAidEmpty_noPermission_success() throws Throwable {
        runTransmitBasicDefaultAidTest(0xA4, "");
    }

    @Test
    public void testTransmitLogical_selectDefaultAidNull_noPermission_success() throws Throwable {
        runTransmitLogicalDefaultAidTest(0xA4, null);
    }

    @Test
    public void testTransmitLogical_selectDefaultAidEmpty_noPermission_success() throws Throwable {
        runTransmitLogicalDefaultAidTest(0xA4, "");
    }

    @Test
    public void testOpenLogicalChannel_defaultAid_lpa_success() throws Throwable {
        mockLpaPackage("com.android.lpa");

        String[] defaultAids = {null, ""};
        for (String aid : defaultAids) {
            IccLogicalChannelRequest request = new IccLogicalChannelRequest();
            request.aid = aid;
            request.callingPackage = "com.android.lpa";
            request.subId = 0;
            request.slotIndex = SubscriptionManager.INVALID_SIM_SLOT_INDEX;
            runWithLooper(
                    () -> {
                        mPhoneInterfaceManager.iccOpenLogicalChannel(request);
                    });
        }
    }

    @Test
    public void testTransmitApduBasicChannel_selectDefaultAid_lpa_success() throws Throwable {
        mockLpaPackage("com.android.lpa");

        String[] defaultAids = {null, ""};
        for (String aid : defaultAids) {
            runWithLooper(
                    () -> {
                        mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                                0, "com.android.lpa", 0, 0xA4, 0x04, 0, 0, aid);
                    });
        }
    }

    @Test
    public void testTransmitApduLogicalChannel_selectDefaultAid_lpa_success() throws Throwable {
        mockLpaPackage("com.android.lpa");

        String[] defaultAids = {null, ""};
        for (String aid : defaultAids) {
            runWithLooper(
                    () -> {
                        mPhoneInterfaceManager.iccTransmitApduLogicalChannel(
                                0, "com.android.lpa", 1, 0, 0xA4, 0x04, 0, 0, aid);
                    });
        }
    }

    @Test
    public void testOpenLogicalChannel_defaultAid_withModifyPermission_success() throws Throwable {
        IccLogicalChannelRequest request = new IccLogicalChannelRequest();
        request.aid = "";
        request.callingPackage = "com.example.package";
        request.subId = 0;
        request.slotIndex = SubscriptionManager.INVALID_SIM_SLOT_INDEX;
        runWithLooper(
                () -> {
                    mPhoneInterfaceManager.iccOpenLogicalChannel(request);
                });
    }

    @Test
    public void testCallingPackageValidation_spoofedPackage_throwsSecurityException()
            throws Throwable {
        doThrow(new SecurityException("Package com.spoofed.package does not belong to 10123"))
                .when(mAppOps)
                .checkPackage(anyInt(), eq("com.spoofed.package"));

        runWithLooper(
                () -> {
                    assertThrows(
                            SecurityException.class,
                            () ->
                                    mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                                            0, "com.spoofed.package", 0, 0x80, 0x04, 0, 0, ""));
                });
    }

    @Test
    public void testOpenLogicalChannel_normalAid_withoutModifyPermission_success()
            throws Throwable {
        mockOpenLogicalChannel(2, null, null);
        IccLogicalChannelRequest request = new IccLogicalChannelRequest();
        request.aid = "A0000000041010";
        request.callingPackage = "com.example.package";
        request.subId = 0;
        request.slotIndex = SubscriptionManager.INVALID_SIM_SLOT_INDEX;
        runWithLooper(
                () -> {
                    IccOpenLogicalChannelResponse response =
                            mPhoneInterfaceManager.iccOpenLogicalChannel(request);
                    assertEquals(2, response.getChannel());
                    assertEquals(
                            IccOpenLogicalChannelResponse.STATUS_NO_ERROR, response.getStatus());
                });
    }

    @Test
    public void testTransmitApduBasicChannel_selectNormalAid_withoutModifyPermission_success()
            throws Throwable {
        mockTransmitApduBasicChannel(0x90, 0x00, null);
        runWithLooper(
                () -> {
                    String response =
                            mPhoneInterfaceManager.iccTransmitApduBasicChannel(
                                    0,
                                    "com.example.package",
                                    0,
                                    0xA4,
                                    0x04,
                                    0,
                                    0,
                                    "A0000000041010");
                    assertEquals("9000", response);
                });
    }

    @Test
    public void testTransmitApduLogicalChannel_selectNormalAid_withoutModifyPermission_success()
            throws Throwable {
        mockTransmitApduLogicalChannel(0x90, 0x00, null);
        runWithLooper(
                () -> {
                    String response =
                            mPhoneInterfaceManager.iccTransmitApduLogicalChannel(
                                    0,
                                    "com.example.package",
                                    1,
                                    0,
                                    0xA4,
                                    0x04,
                                    0,
                                    0,
                                    "A0000000041010");
                    assertEquals("9000", response);
                });
    }

    @Test
    public void testTransmitBasic_nonSelect_defaultAidNull_noPermission_success() throws Throwable {
        runTransmitBasicDefaultAidTest(0x80, null);
    }

    @Test
    public void testTransmitBasic_nonSelect_defaultAidEmpty_noPermission_success()
            throws Throwable {
        runTransmitBasicDefaultAidTest(0x80, "");
    }

    @Test
    public void testTransmitLogical_nonSelect_defaultAidNull_noPermission_success()
            throws Throwable {
        runTransmitLogicalDefaultAidTest(0x80, null);
    }

    @Test
    public void testTransmitLogical_nonSelect_defaultAidEmpty_noPermission_success()
            throws Throwable {
        runTransmitLogicalDefaultAidTest(0x80, "");
    }

    @Test
    public void testGetMergedSubscriberIds_lackingPermissions() throws Exception {
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = sDebugPackageName;
        appInfo.targetSdkVersion = android.os.Build.VERSION_CODES.Q;
        doReturn(appInfo).when(mPackageManager)
                .getApplicationInfoAsUser(eq(sDebugPackageName), anyInt(), any(UserHandle.class));

        // Mock AppOpsManager to NOT allow the OPSTR_USE_ICC_AUTH_WITH_DEVICE_IDENTIFIER
        doReturn(AppOpsManager.MODE_IGNORED).when(mAppOps).noteOpNoThrow(
                eq(AppOpsManager.OPSTR_USE_ICC_AUTH_WITH_DEVICE_IDENTIFIER), anyInt(),
                anyString(), any(), any());

        // We cannot mock LegacyPermissionManager directly because it's final.
        // Instead, we mock its underlying ILegacyPermissionManager binder.
        android.permission.ILegacyPermissionManager mockILpm =
                Mockito.mock(android.permission.ILegacyPermissionManager.class);
        doReturn(PackageManager.PERMISSION_DENIED).when(mockILpm)
                .checkDeviceIdentifierAccess(any(), any(), any(), anyInt(), anyInt());
        android.permission.LegacyPermissionManager legacyPermissionManager =
                new android.permission.LegacyPermissionManager(mockILpm);

        doReturn(legacyPermissionManager).when(mPhoneGlobals).getSystemService(
                Context.LEGACY_PERMISSION_SERVICE);

        assertThrows(SecurityException.class, () -> mPhoneInterfaceManager.getMergedSubscriberIds(
                SubscriptionManager.INVALID_SUBSCRIPTION_ID, sDebugPackageName, "feature"));
    }

    @Test
    public void testGetMergedSubscriberIds_carrierPrivilegeOnlyOnOneSub() throws Exception {
        int subId1 = 1;
        int subId2 = 2;
        String iccid1 = "iccid1";
        String iccid2 = "iccid2";
        String imsi1 = "imsi1";
        String imsi2 = "imsi2";
        String mergeNumber = "+16505550100";
        String prefCarriersSubscriberPrefix = "carrier_subscriber_";
        String prefCarriersNumberPrefix = "carrier_number_";

        // 1. Mock Package Manager & AppOps for the caller (not privileged)
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = sDebugPackageName;
        appInfo.targetSdkVersion = android.os.Build.VERSION_CODES.Q;
        doReturn(appInfo).when(mPackageManager)
                .getApplicationInfoAsUser(eq(sDebugPackageName), anyInt(), any(UserHandle.class));

        doReturn(AppOpsManager.MODE_IGNORED).when(mAppOps).noteOpNoThrow(
                eq(AppOpsManager.OPSTR_USE_ICC_AUTH_WITH_DEVICE_IDENTIFIER), anyInt(),
                anyString(), any(), any());

        android.permission.ILegacyPermissionManager mockILpm =
                Mockito.mock(android.permission.ILegacyPermissionManager.class);
        doReturn(PackageManager.PERMISSION_DENIED).when(mockILpm)
                .checkDeviceIdentifierAccess(any(), any(), any(), anyInt(), anyInt());
        android.permission.LegacyPermissionManager legacyPermissionManager =
                new android.permission.LegacyPermissionManager(mockILpm);
        doReturn(legacyPermissionManager).when(mPhoneGlobals).getSystemService(
                Context.LEGACY_PERMISSION_SERVICE);

        // 2. Mock TelephonyManager system service
        TelephonyManager mockTelephonyManager = Mockito.mock(TelephonyManager.class);
        doReturn(mockTelephonyManager).when(mPhoneGlobals).getSystemService(
                Context.TELEPHONY_SERVICE);
        doReturn(mockTelephonyManager).when(mockTelephonyManager).createForSubscriptionId(anyInt());

        // Mock getSubscriberId on mockTelephonyManager
        doReturn(imsi1).when(mockTelephonyManager).getSubscriberId(subId1);
        doReturn(imsi2).when(mockTelephonyManager).getSubscriberId(subId2);

        // 3. Mock SubscriptionManagerService to resolve SubscriptionInfo
        SubscriptionInfo si1 = new SubscriptionInfo.Builder()
                .setId(subId1).setCardString(iccid1).setIccId(iccid1).setSimSlotIndex(0).build();
        SubscriptionInfo si2 = new SubscriptionInfo.Builder()
                .setId(subId2).setCardString(iccid2).setIccId(iccid2).setSimSlotIndex(1).build();

        doReturn(Arrays.asList(si1, si2)).when(mSubscriptionManagerService).getAllSubInfoList(
                any(), any());

        // Mock getPhoneId on mSubscriptionManagerService
        doReturn(0).when(mSubscriptionManagerService).getPhoneId(subId1);
        doReturn(1).when(mSubscriptionManagerService).getPhoneId(subId2);

        // Mock isActiveSubId on mSubscriptionManagerService
        doReturn(true).when(mSubscriptionManagerService).isActiveSubId(eq(subId1), any(), any());
        doReturn(true).when(mSubscriptionManagerService).isActiveSubId(eq(subId2), any(), any());

        // Clear caches so SubscriptionManager.getPhoneId() queries our mocked service
        SubscriptionManager.clearCaches();

        // 4. Mock Phones and CarrierPrivilegesTrackers
        Phone mockPhone1 = mock(Phone.class);
        Phone mockPhone2 = mock(Phone.class);

        // Mock getServiceStateTracker for both phones to prevent NPEs in background threads
        // since PhoneFactory.getPhones() is called by ServiceStateTracker's message handlers.
        ServiceStateTracker mockSst1 = mock(ServiceStateTracker.class);
        ServiceStateTracker mockSst2 = mock(ServiceStateTracker.class);
        doReturn(new android.telephony.ServiceState()).when(mockSst1).getServiceState();
        doReturn(new android.telephony.ServiceState()).when(mockSst2).getServiceState();
        doReturn(mockSst1).when(mockPhone1).getServiceStateTracker();
        doReturn(mockSst2).when(mockPhone2).getServiceStateTracker();

        Phone[] originalPhones = PhoneFactory.getPhones();
        try {
            replaceInstance(PhoneFactory.class, "sPhones", null,
                    new Phone[] {mockPhone1, mockPhone2});

            CarrierPrivilegesTracker cpt1 = mock(CarrierPrivilegesTracker.class);
            CarrierPrivilegesTracker cpt2 = mock(CarrierPrivilegesTracker.class);
            doReturn(cpt1).when(mockPhone1).getCarrierPrivilegesTracker();
            doReturn(cpt2).when(mockPhone2).getCarrierPrivilegesTracker();

            // Caller HAS carrier privilege on Sub 1
            doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS)
                    .when(cpt1).getCarrierPrivilegeStatusForUid(anyInt());
            // Caller does NOT have carrier privilege on Sub 2
            doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS)
                    .when(cpt2).getCarrierPrivilegeStatusForUid(anyInt());

            // 5. Setup Shared Preferences for merging
            mSharedPreferences.edit()
                    .putString(prefCarriersSubscriberPrefix + iccid1, imsi1)
                    .putString(prefCarriersNumberPrefix + iccid1, mergeNumber)
                    .putString(prefCarriersSubscriberPrefix + iccid2, imsi2)
                    .putString(prefCarriersNumberPrefix + iccid2, mergeNumber)
                    .commit();

            // 6. Call getMergedSubscriberIds(subId1) which caller has carrier privileges for
            String[] mergedIds = mPhoneInterfaceManager.getMergedSubscriberIds(
                    subId1, sDebugPackageName, "feature");

            // 7. Verify result contains ONLY imsi1, because they lack privileges for subId2
            assertNotNull(mergedIds);
            assertEquals(1, mergedIds.length);
            assertEquals(imsi1, mergedIds[0]);
        } finally {
            replaceInstance(PhoneFactory.class, "sPhones", null, originalPhones);
        }
    }
    @Test
    public void testGetSimLocaleForSubscriber_nullPhoneContext() throws Exception {
        int subId = 1;
        Phone mockPhone = mock(Phone.class);
        doReturn(null).when(mockPhone).getContext();
        doReturn(Locale.US).when(mockPhone).getLocaleFromSimAndCarrierPrefs();

        doReturn(0).when(mSubscriptionManagerService).getPhoneId(subId);

        Phone[] originalPhones = PhoneFactory.getPhones();
        try {
            replaceInstance(PhoneFactory.class, "sPhones", null, new Phone[]{mockPhone});

            SubscriptionInfo mockInfo = mock(SubscriptionInfo.class);
            doReturn(123).when(mockInfo).getMcc();
            doReturn(mockInfo).when(mSubscriptionManagerService).getActiveSubscriptionInfo(
                    eq(subId), eq(sDebugPackageName), nullable(String.class));

            String result = mPhoneInterfaceManager.getSimLocaleForSubscriber(subId);

            assertEquals("en-US", result);
            verify(mSubscriptionManagerService).getActiveSubscriptionInfo(
                    eq(subId), eq(sDebugPackageName), nullable(String.class));
        } finally {
            replaceInstance(PhoneFactory.class, "sPhones", null, originalPhones);
        }
    }

    @Test
    public void testCarrierPrivileges_inactiveSubId_returnsNoAccessAndSkipsPhone0() {
        // Explicitly mock the target subId as structurally inactive
        int inactiveSubId = 999;
        doReturn(false).when(mSubscriptionManagerService).isActiveSubId(inactiveSubId);

        // Ensure phone 0 would have otherwise granted access if queried
        CarrierPrivilegesTracker cpt = mock(CarrierPrivilegesTracker.class);
        doReturn(cpt).when(mPhone).getCarrierPrivilegesTracker();
        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForUid(anyInt());

        // Query the inactive SubId
        int result =
                mPhoneInterfaceManager.checkCarrierPrivilegesForPackage(
                        inactiveSubId, "com.example.test");

        // Assert we got NO_ACCESS and CPT was never queried (halting fallback)
        assertEquals(TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS, result);
        verify(cpt, never()).getCarrierPrivilegeStatusForUid(anyInt());
    }

    @Test
    public void testGetCarrierPrivilegeStatusWithSegment_invalidSubId_returnsNoAccess() {
        int invalidSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
        doReturn(false).when(mSubscriptionManagerService).isActiveSubId(invalidSubId);
        int status = mPhoneInterfaceManager.getCarrierPrivilegeStatusWithSegment(
                invalidSubId, CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS);
        assertEquals(TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS, status);
    }

    @Test
    public void testGetCarrierPrivilegeStatusWithSegment_nullTracker_returnsRulesNotLoaded() {
        doReturn(null).when(mPhone).getCarrierPrivilegesTracker();
        int status = mPhoneInterfaceManager.getCarrierPrivilegeStatusWithSegment(
                SUB_ID, CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS);
        assertEquals(TelephonyManager.CARRIER_PRIVILEGE_STATUS_RULES_NOT_LOADED, status);
    }

    @Test
    public void testGetCarrierPrivilegeStatusWithSegment_hasAccess() {
        CarrierPrivilegesTracker cpt = mock(CarrierPrivilegesTracker.class);
        doReturn(cpt).when(mPhone).getCarrierPrivilegesTracker();
        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForUid(
                        eq(Binder.getCallingUid()),
                        eq(CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS));

        int status = mPhoneInterfaceManager.getCarrierPrivilegeStatusWithSegment(
                SUB_ID, CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS);

        assertEquals(TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS, status);
        verify(cpt).getCarrierPrivilegeStatusForUid(
                eq(Binder.getCallingUid()),
                eq(CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS));
    }

    @Test
    public void testGetCarrierPrivilegeStatusWithSegment_noAccess() {
        CarrierPrivilegesTracker cpt = mock(CarrierPrivilegesTracker.class);
        doReturn(cpt).when(mPhone).getCarrierPrivilegesTracker();
        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForUid(
                        eq(Binder.getCallingUid()),
                        eq(CarrierPrivilegeAccessRule.SEGMENT_READ_IMS_STATE));

        int status = mPhoneInterfaceManager.getCarrierPrivilegeStatusWithSegment(
                SUB_ID, CarrierPrivilegeAccessRule.SEGMENT_READ_IMS_STATE);

        assertEquals(TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS, status);
        verify(cpt).getCarrierPrivilegeStatusForUid(
                eq(Binder.getCallingUid()),
                eq(CarrierPrivilegeAccessRule.SEGMENT_READ_IMS_STATE));
    }

    @Test
    public void testGetCarrierPrivilegeStatusWithSegment_multipleSegments() {
        CarrierPrivilegesTracker cpt = mock(CarrierPrivilegesTracker.class);
        doReturn(cpt).when(mPhone).getCarrierPrivilegesTracker();
        int callingUid = Binder.getCallingUid();

        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForUid(
                        callingUid, CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS);
        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForUid(
                        callingUid, CarrierPrivilegeAccessRule.SEGMENT_READ_IMS_STATE);
        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForUid(
                        callingUid,
                        CarrierPrivilegeAccessRule.SEGMENT_MANAGE_SUBSCRIPTION_PLANS);

        assertEquals(
                TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS,
                mPhoneInterfaceManager.getCarrierPrivilegeStatusWithSegment(
                        SUB_ID, CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS));
        assertEquals(
                TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS,
                mPhoneInterfaceManager.getCarrierPrivilegeStatusWithSegment(
                        SUB_ID, CarrierPrivilegeAccessRule.SEGMENT_READ_IMS_STATE));
        assertEquals(
                TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS,
                mPhoneInterfaceManager.getCarrierPrivilegeStatusWithSegment(
                        SUB_ID, CarrierPrivilegeAccessRule.SEGMENT_MANAGE_SUBSCRIPTION_PLANS));
    }

    @Test
    public void testCheckCarrierPrivilegesForPackageWithSegment_invalidSubId_returnsNoAccess() {
        int invalidSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
        doReturn(false).when(mSubscriptionManagerService).isActiveSubId(invalidSubId);
        int status = mPhoneInterfaceManager.checkCarrierPrivilegesForPackageWithSegment(
                invalidSubId, "com.example.app",
                CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS);
        assertEquals(TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS, status);
    }

    @Test
    public void testCheckCarrierPrivilegesForPackageWithSegment_emptyPackage_returnsNoAccess() {
        int status = mPhoneInterfaceManager.checkCarrierPrivilegesForPackageWithSegment(
                SUB_ID, "", CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS);
        assertEquals(TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS, status);
    }

    @Test
    public void testCheckCarrierPrivilegesForPackageWithSegment_nullTracker_rulesNotLoaded() {
        doReturn(null).when(mPhone).getCarrierPrivilegesTracker();
        int status = mPhoneInterfaceManager.checkCarrierPrivilegesForPackageWithSegment(
                SUB_ID, "com.example.app",
                CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS);
        assertEquals(TelephonyManager.CARRIER_PRIVILEGE_STATUS_RULES_NOT_LOADED, status);
    }

    @Test
    public void testCheckCarrierPrivilegesForPackageWithSegment_hasAccess() {
        CarrierPrivilegesTracker cpt = mock(CarrierPrivilegesTracker.class);
        doReturn(cpt).when(mPhone).getCarrierPrivilegesTracker();
        String testPkg = "com.example.app";
        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForPackage(
                        eq(testPkg),
                        eq(CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS));

        int status = mPhoneInterfaceManager.checkCarrierPrivilegesForPackageWithSegment(
                SUB_ID, testPkg, CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS);

        assertEquals(TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS, status);
        verify(cpt).getCarrierPrivilegeStatusForPackage(
                eq(testPkg),
                eq(CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS));
    }

    @Test
    public void testCheckCarrierPrivilegesForPackageWithSegment_noAccess() {
        CarrierPrivilegesTracker cpt = mock(CarrierPrivilegesTracker.class);
        doReturn(cpt).when(mPhone).getCarrierPrivilegesTracker();
        String testPkg = "com.example.app";
        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForPackage(
                        eq(testPkg),
                        eq(CarrierPrivilegeAccessRule.SEGMENT_READ_IMS_STATE));

        int status = mPhoneInterfaceManager.checkCarrierPrivilegesForPackageWithSegment(
                SUB_ID, testPkg, CarrierPrivilegeAccessRule.SEGMENT_READ_IMS_STATE);

        assertEquals(TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS, status);
        verify(cpt).getCarrierPrivilegeStatusForPackage(
                eq(testPkg),
                eq(CarrierPrivilegeAccessRule.SEGMENT_READ_IMS_STATE));
    }

    @Test
    public void testCheckCarrierPrivilegesForPackageWithSegment_multipleSegments() {
        CarrierPrivilegesTracker cpt = mock(CarrierPrivilegesTracker.class);
        doReturn(cpt).when(mPhone).getCarrierPrivilegesTracker();
        String testPkg = "com.example.app";

        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForPackage(
                        testPkg, CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS);
        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForPackage(
                        testPkg, CarrierPrivilegeAccessRule.SEGMENT_READ_IMS_STATE);
        doReturn(TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS)
                .when(cpt)
                .getCarrierPrivilegeStatusForPackage(
                        testPkg, CarrierPrivilegeAccessRule.SEGMENT_MANAGE_SUBSCRIPTION_PLANS);

        assertEquals(
                TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS,
                mPhoneInterfaceManager.checkCarrierPrivilegesForPackageWithSegment(
                        SUB_ID, testPkg,
                        CarrierPrivilegeAccessRule.SEGMENT_READ_DEVICE_IDENTIFIERS));
        assertEquals(
                TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS,
                mPhoneInterfaceManager.checkCarrierPrivilegesForPackageWithSegment(
                        SUB_ID, testPkg,
                        CarrierPrivilegeAccessRule.SEGMENT_READ_IMS_STATE));
        assertEquals(
                TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS,
                mPhoneInterfaceManager.checkCarrierPrivilegesForPackageWithSegment(
                        SUB_ID, testPkg,
                        CarrierPrivilegeAccessRule.SEGMENT_MANAGE_SUBSCRIPTION_PLANS));
    }
}


