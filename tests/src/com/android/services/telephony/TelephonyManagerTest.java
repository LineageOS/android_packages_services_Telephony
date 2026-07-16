/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.services.telephony;

import static android.telephony.TelephonyManager.SIM_PIN_ENROLLMENT_STATUS_MANUALLY_MANAGED;
import static android.telephony.TelephonyManager.SIM_PIN_ENROLLMENT_STATUS_PLATFORM_MANAGED;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.PropertyInvalidatedCache;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.OutcomeReceiver;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.telecom.PhoneAccountHandle;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.telephony.emergency.EmergencyNumber;
import android.test.mock.MockContext;

import androidx.test.runner.AndroidJUnit4;

import com.android.internal.telephony.IPhoneSubInfo;
import com.android.internal.telephony.ITelephony;
import com.android.internal.telephony.PhoneConstants;
import com.android.internal.telephony.flags.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.stubbing.Answer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Unit tests for {@link TelephonyManager}. */
@RunWith(AndroidJUnit4.class)
public class TelephonyManagerTest {
    private static final String PKG_NAME = "Unittest.TelephonyManagerTest";
    private static final String TAG = "TelephonyManagerTest";
    private static final PhoneAccountHandle TEST_HANDLE1 = new PhoneAccountHandle(
            new ComponentName("com.test", "Test"), "1");
    private static final int TEST_SUBID_1 = 1;
    private static final PhoneAccountHandle TEST_HANDLE2 = new PhoneAccountHandle(
            new ComponentName("com.test", "Test"), "2");
    private static final int TEST_SUBID_2 = 2;

    private static final int RECEIVER_ARG_INDEX = 2;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private ITelephony mMockITelephony;
    private IPhoneSubInfo mMockIPhoneSubInfo;
    private SubscriptionManager mMockSubscriptionManager;
    private Context mMockContext;
    private final PackageManager mPackageManager = mock(PackageManager.class);

    private TelephonyManager mTelephonyManager;

    private final MockContext mContext =
            new MockContext() {
                @Override
                public String getOpPackageName() {
                    return PKG_NAME;
                }
                @Override
                public String getAttributionTag() {
                    return TAG;
                }
                @Override
                public Context getApplicationContext() {
                    return null;
                }
                @Override
                public Object getSystemService(String name) {
                    switch (name) {
                        case (Context.TELEPHONY_SUBSCRIPTION_SERVICE) : {
                            return mMockSubscriptionManager;
                        }
                    }
                    return null;
                }
                @Override
                public PackageManager getPackageManager() {
                    return mPackageManager;
                }
            };

    @Before
    public void setUp() throws Exception {
        mMockITelephony = mock(ITelephony.class);
        mMockIPhoneSubInfo = mock(IPhoneSubInfo.class);
        mMockSubscriptionManager = mock(SubscriptionManager.class);
        mMockContext = mock(Context.class);
        when(mMockContext.getSystemService(eq(Context.TELEPHONY_SUBSCRIPTION_SERVICE)))
                .thenReturn(mMockSubscriptionManager);
        mTelephonyManager = new TelephonyManager(mContext);
        TelephonyManager.setupITelephonyForTest(mMockITelephony);
        TelephonyManager.setupIPhoneSubInfoForTest(mMockIPhoneSubInfo);
        TelephonyManager.enableServiceHandleCaching();
    }

    @After
    public void tearDown() throws Exception {
        TelephonyManager.clearITelephonyForTest();
        TelephonyManager.disableServiceHandleCaching();
    }

    @Test
    public void testGetImsPcscfAddresses() throws Exception {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        List<String> pcscfs = Arrays.asList(new String[] { "1.1.1.1 ", " 2.2.2.2"});
        when(mMockIPhoneSubInfo.getImsPcscfAddresses(anyInt(), anyString()))
                .thenReturn(pcscfs);

        List<String> actualResult = mTelephonyManager.getImsPcscfAddresses();

        assertTrue(pcscfs.equals(actualResult));
    }

    @Test
    public void testGetImsPcscfAddresses_ReturnEmptyListWhenNotAvailable() throws Exception {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        List<String> pcscfs = new ArrayList<>();
        when(mMockIPhoneSubInfo.getImsPcscfAddresses(anyInt(), anyString()))
                .thenReturn(pcscfs);

        List<String> actualResult = mTelephonyManager.getImsPcscfAddresses();

        assertTrue(pcscfs.equals(actualResult));
    }

    @Test
    public void testGetImsPcscfAddresses_ReturnEmptyListForInvalidSubId() throws Exception {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        List<String> pcscfs = new ArrayList<>();
        when(mMockIPhoneSubInfo.getImsPcscfAddresses(anyInt(), anyString()))
                .thenThrow(new IllegalArgumentException("Invalid subscription"));

        List<String> actualResult = mTelephonyManager.getImsPcscfAddresses();

        assertTrue(pcscfs.equals(actualResult));
    }

    @Test
    public void testGetImsPcscfAddresses_ThrowRuntimeException() throws Exception {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        when(mMockIPhoneSubInfo.getImsPcscfAddresses(anyInt(), anyString()))
                .thenThrow(new IllegalStateException("ISIM is not loaded"));

        assertThrows(RuntimeException.class, () -> mTelephonyManager.getImsPcscfAddresses());
    }

    @Test
    @EnableFlags(Flags.FLAG_SUPPORT_IMS_REGISTRATION_EVENT_DOWNLOAD)
    public void testRequestUiccIari_IsimAppType() throws Exception {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        when(mMockITelephony.isApplicationOnUicc(anyInt(), eq(PhoneConstants.APPTYPE_ISIM)))
                .thenReturn(true);

        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<Set<String>, Exception> receiver = new TestOutcomeReceiver<>();
        mTelephonyManager.requestUiccIari(executor, receiver);

        verify(mMockIPhoneSubInfo).getUiccIari(
                anyInt(), eq(PhoneConstants.APPTYPE_ISIM), anyString(), any(ResultReceiver.class));
    }

    @Test
    @EnableFlags(Flags.FLAG_SUPPORT_IMS_REGISTRATION_EVENT_DOWNLOAD)
    public void testRequestUiccIari_UsimAppType() throws Exception {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        when(mMockITelephony.isApplicationOnUicc(anyInt(), eq(PhoneConstants.APPTYPE_ISIM)))
                .thenReturn(false);
        when(mMockITelephony.isApplicationOnUicc(anyInt(), eq(PhoneConstants.APPTYPE_USIM)))
                .thenReturn(true);

        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<Set<String>, Exception> receiver = new TestOutcomeReceiver<>();
        mTelephonyManager.requestUiccIari(executor, receiver);

        verify(mMockIPhoneSubInfo).getUiccIari(
                anyInt(), eq(PhoneConstants.APPTYPE_USIM), anyString(), any(ResultReceiver.class));
    }

    @Test
    @EnableFlags(Flags.FLAG_SUPPORT_IMS_REGISTRATION_EVENT_DOWNLOAD)
    public void testRequestUiccIari_CallbackErrorIfApplicationIsNotExist() throws Exception {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        when(mMockITelephony.isApplicationOnUicc(anyInt(), anyInt())).thenReturn(false);

        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<Set<String>, Exception> receiver = new TestOutcomeReceiver<>();
        mTelephonyManager.requestUiccIari(executor, receiver);

        Exception error = receiver.getError();
        assertTrue(error instanceof RuntimeException);
    }

    @Test
    @EnableFlags(Flags.FLAG_SUPPORT_IMS_REGISTRATION_EVENT_DOWNLOAD)
    public void testRequestUiccIari_CallbackErrorIfExceptionIsThrown() throws Exception {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        doThrow(new SecurityException("getUiccIari"))
                .when(mMockITelephony)
                .isApplicationOnUicc(anyInt(), anyInt());

        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<Set<String>, Exception> receiver = new TestOutcomeReceiver<>();
        mTelephonyManager.requestUiccIari(executor, receiver);

        Exception error = receiver.getError();
        assertTrue(error instanceof SecurityException);
    }

    @Test
    public void testFilterEmergencyNumbersByCategories() throws Exception {
        Map<Integer, List<EmergencyNumber>> emergencyNumberLists = new HashMap<>();
        List<EmergencyNumber> emergencyNumberList = new ArrayList<>();
        EmergencyNumber number_police = new EmergencyNumber(
                "911",
                "us",
                "30",
                EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_POLICE,
                new ArrayList<String>(),
                EmergencyNumber.EMERGENCY_NUMBER_SOURCE_NETWORK_SIGNALING,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL);
        EmergencyNumber number_fire = new EmergencyNumber(
                "912",
                "us",
                "30",
                EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_FIRE_BRIGADE,
                new ArrayList<String>(),
                EmergencyNumber.EMERGENCY_NUMBER_SOURCE_NETWORK_SIGNALING,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL);
        emergencyNumberList.add(number_police);
        emergencyNumberList.add(number_fire);
        final int test_sub_id = 1;
        emergencyNumberLists.put(test_sub_id, emergencyNumberList);

        Map<Integer, List<EmergencyNumber>> returnedEmergencyNumberLists =
                mTelephonyManager.filterEmergencyNumbersByCategories(emergencyNumberLists,
                        EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_POLICE);

        // Verify the returned number list contains only the police number(s)
        List<EmergencyNumber> returnedEmergencyNumberList = returnedEmergencyNumberLists.get(
                test_sub_id);
        for (EmergencyNumber num : returnedEmergencyNumberList) {
            assertTrue(num.isInEmergencyServiceCategories(
                    EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_POLICE));
        }
    }

    @Test
    public void testGetEmergencyNumberListForCategories() throws Exception {
        Map<Integer, List<EmergencyNumber>> emergencyNumberLists = new HashMap<>();
        List<EmergencyNumber> emergencyNumberList = new ArrayList<>();
        EmergencyNumber number_police = new EmergencyNumber(
                "911",
                "us",
                "30",
                EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_POLICE,
                new ArrayList<String>(),
                EmergencyNumber.EMERGENCY_NUMBER_SOURCE_NETWORK_SIGNALING,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL);
        EmergencyNumber number_fire = new EmergencyNumber(
                "912",
                "us",
                "30",
                EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_FIRE_BRIGADE,
                new ArrayList<String>(),
                EmergencyNumber.EMERGENCY_NUMBER_SOURCE_NETWORK_SIGNALING,
                EmergencyNumber.EMERGENCY_CALL_ROUTING_NORMAL);
        emergencyNumberList.add(number_police);
        emergencyNumberList.add(number_fire);
        final int test_sub_id = 1;
        emergencyNumberLists.put(test_sub_id, emergencyNumberList);
        when(mMockITelephony.getEmergencyNumberList(eq(PKG_NAME), eq(TAG))).thenReturn(
                emergencyNumberLists);

        // Call TelephonyManager.getEmergencyNumberList(Category)
        Map<Integer, List<EmergencyNumber>> returnedEmergencyNumberLists =
                mTelephonyManager.getEmergencyNumberList(
                        EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_POLICE);

        // Verify the ITelephony service is called
        verify(mMockITelephony, times(1)).getEmergencyNumberList(eq(PKG_NAME), eq(TAG));

        // Verify the returned number list contains only the police number(s)
        List<EmergencyNumber> returnedEmergencyNumberList = returnedEmergencyNumberLists.get(
                test_sub_id);
        for (EmergencyNumber num : returnedEmergencyNumberList) {
            assertTrue(num.isInEmergencyServiceCategories(
                    EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_POLICE));
        }
    }

    /**
     * Verifies that {@link TelephonyManager#getSubscriptionId(PhoneAccountHandle)} is properly
     * using a property invalidated cache.
     * @throws Exception
     */
    @Test
    public void testGetSubscriptionIdCache() throws Exception {
        PropertyInvalidatedCache.invalidateCache(TelephonyManager.CACHE_KEY_PHONE_ACCOUNT_TO_SUBID);
        when(mMockITelephony.getSubIdForPhoneAccountHandle(eq(TEST_HANDLE1),
                anyString(), anyString())).thenReturn(TEST_SUBID_1);
        when(mMockITelephony.getSubIdForPhoneAccountHandle(eq(TEST_HANDLE2),
                anyString(), anyString())).thenReturn(TEST_SUBID_2);

        // Ensure queries for phone account handles come back consistently.
        assertEquals(TEST_SUBID_1, mTelephonyManager.getSubscriptionId(TEST_HANDLE1));
        assertEquals(TEST_SUBID_1, mTelephonyManager.getSubscriptionId(TEST_HANDLE1));
        assertEquals(TEST_SUBID_2, mTelephonyManager.getSubscriptionId(TEST_HANDLE2));
        assertEquals(TEST_SUBID_2, mTelephonyManager.getSubscriptionId(TEST_HANDLE2));

        // We should have only had a single call to the underlying AIDL, however.  The cache should
        // have protected us from calling this multiple times.
        verify(mMockITelephony, times(1)).getSubIdForPhoneAccountHandle(eq(TEST_HANDLE1),
                anyString(), anyString());
        verify(mMockITelephony, times(1)).getSubIdForPhoneAccountHandle(eq(TEST_HANDLE2),
                anyString(), anyString());
    }

    @Test
    public void testGetSimServiceTable_USIM() throws RemoteException {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        when(mMockIPhoneSubInfo.getSimServiceTable(anyInt(), anyInt())).thenReturn("12345");
        assertEquals("12345", mTelephonyManager.getSimServiceTable(PhoneConstants.APPTYPE_USIM));
        verify(mMockIPhoneSubInfo, times(1)).getSimServiceTable(anyInt(), anyInt());
    }

    @Test
    public void testGetSimServiceTable_ISIM() throws RemoteException {
        when(mMockIPhoneSubInfo.getIsimIst(anyInt())).thenReturn("12345");
        assertEquals("12345", mTelephonyManager.getSimServiceTable(PhoneConstants.APPTYPE_ISIM));
        verify(mMockIPhoneSubInfo, times(1)).getIsimIst(anyInt());
    }

    @Test
    public void testGetSimServiceTable_RUSIM() throws RemoteException {
        assumeFalse(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, false));
        assertEquals(null, mTelephonyManager.getSimServiceTable(PhoneConstants.APPTYPE_RUIM));
    }

    @Test
    public void testGetSimServiceTableFromIsimAsByteArrayType() throws Exception {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        String simServiceTable = "34FA754E8390BD02";
        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<byte[], Exception> receiver = new TestOutcomeReceiver<>();
        when(mMockIPhoneSubInfo.getIsimIst(anyInt())).thenReturn(simServiceTable);

        mTelephonyManager.getSimServiceTable(
                PhoneConstants.APPTYPE_ISIM, executor, receiver);

        byte[] actualResult = receiver.getResult();
        assertArrayEquals(hexStringToBytes(simServiceTable), actualResult);
    }

    @Test
    public void testGetSimServiceTableFromUsimAsByteArrayType() throws Exception {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        String simServiceTable = "34FA754E8390BD02";
        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<byte[], Exception> receiver = new TestOutcomeReceiver<>();
        when(mMockIPhoneSubInfo.getSimServiceTable(anyInt(), anyInt()))
                .thenReturn(simServiceTable);

        mTelephonyManager.getSimServiceTable(
                PhoneConstants.APPTYPE_USIM, executor, receiver);

        byte[] actualResult = receiver.getResult();
        assertArrayEquals(hexStringToBytes(simServiceTable), actualResult);
    }

    @Test
    public void testGetSimServiceTable_ReturnEmptyArrayWhenNotAvailable() throws Exception {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<byte[], Exception> receiver = new TestOutcomeReceiver<>();
        when(mMockIPhoneSubInfo.getSimServiceTable(anyInt(), anyInt())).thenReturn(null);

        mTelephonyManager.getSimServiceTable(
                PhoneConstants.APPTYPE_RUIM, executor, receiver);

        byte[] actualResult = receiver.getResult();
        assertArrayEquals(new byte[0], actualResult);
    }

    @Test
    public void testGetSimServiceTable_CallbackErrorIfExceptionIsThrown() throws Exception {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<byte[], Exception> receiver = new TestOutcomeReceiver<>();
        when(mMockIPhoneSubInfo.getIsimIst(anyInt()))
                .thenThrow(new IllegalStateException("ISIM is not loaded"));

        mTelephonyManager.getSimServiceTable(
                PhoneConstants.APPTYPE_ISIM, executor, receiver);

        Exception error = receiver.getError();
        assertTrue(error instanceof IllegalStateException);
    }

    private boolean hasFeature(String feature, boolean status) {
        doReturn(status)
                .when(mPackageManager).hasSystemFeature(
                        PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION);
        return mContext.getPackageManager().hasSystemFeature(feature);
    }

    @Test
    public void getPrimaryImei() throws RemoteException {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        when(mMockITelephony.getPrimaryImei(anyString(), anyString())).thenReturn(
                "12345");
        assertEquals("12345", mTelephonyManager.getPrimaryImei());
        verify(mMockITelephony, times(1)).getPrimaryImei(anyString(), anyString());
    }

    /**
     * Verify calling getCarrierRestrictionStatus() with out exception
     */
    @Test
    public void getCarrierRestrictionStatus() {
        int TIMEOUT = 2 * 60; // 2 minutes
        LinkedBlockingQueue<Integer> carrierRestrictionStatusResult = new LinkedBlockingQueue<>(1);
        Executor executor = Executors.newSingleThreadExecutor();
        mTelephonyManager.getCarrierRestrictionStatus(executor,
                carrierRestrictionStatusResult::offer);
        executor.execute(() -> {
            try {
                carrierRestrictionStatusResult.poll(TIMEOUT, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                fail();
            }
        });

    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT)
    public void getSimAutoPinManagementEnrollmentStatus_serviceReturnsCorrectly()
            throws RemoteException {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        TelephonyManager manager = mTelephonyManager.createForSubscriptionId(1);

        when(mMockITelephony.getSimAutoPinManagementEnrollmentStatus(eq(1))).thenReturn(
                SIM_PIN_ENROLLMENT_STATUS_PLATFORM_MANAGED);
        assertEquals(SIM_PIN_ENROLLMENT_STATUS_PLATFORM_MANAGED,
                manager.getSimAutoPinManagementEnrollmentStatus());
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT)
    public void getSimAutoPinManagementEnrollmentStatus_manualOnTelephonyUnavailable()
            throws RemoteException {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        TelephonyManager manager = mTelephonyManager.createForSubscriptionId(1);
        // Set a non-default status to ensure that if the mMockITelephony is called then
        // the test will fail.
        when(mMockITelephony.getSimAutoPinManagementEnrollmentStatus(eq(1))).thenReturn(
                SIM_PIN_ENROLLMENT_STATUS_PLATFORM_MANAGED);

        TelephonyManager.setupITelephonyForTest(null);
        assertEquals(SIM_PIN_ENROLLMENT_STATUS_MANUALLY_MANAGED,
                manager.getSimAutoPinManagementEnrollmentStatus());
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT)
    public void testEnrollSimInAutoPinManagement_success()
            throws RemoteException, InterruptedException {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        TelephonyManager manager = mTelephonyManager.createForSubscriptionId(1);

        doAnswer((Answer<Void>) invocation -> {
            Bundle bundle = new Bundle();
            bundle.putString(TelephonyManager.KEY_MANAGED_SIM_PIN_ENROLLMENT_GENERATED_PIN, "1234");

            ResultReceiver receiver = invocation.getArgument(2);
            receiver.send(TelephonyManager.SIM_PIN_ENROLLMENT_RESULT_SUCCESSFUL, bundle);
            return null;
        }).when(mMockITelephony).enrollSimInAutoPinManagement(eq(1), eq("1111"), any());

        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<String, TelephonyManager.SimAutoPinManagementException>
                receiver = new TestOutcomeReceiver<>();
        manager.enrollSimInAutoPinManagement("1111", executor, receiver);

        String result = receiver.getResult();
        assertEquals("1234", result);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT)
    public void testEnrollSimInAutoPinManagement_failure()
            throws RemoteException, InterruptedException {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        TelephonyManager manager = mTelephonyManager.createForSubscriptionId(1);

        doAnswer((Answer<Void>) invocation -> {
            ResultReceiver receiver = invocation.getArgument(2);
            receiver.send(TelephonyManager.SIM_PIN_ENROLLMENT_RESULT_FAILED_SIM_LOCK_ALREADY_ACTIVE,
                    new Bundle());
            return null;
        }).when(mMockITelephony).enrollSimInAutoPinManagement(eq(1), eq("1111"), any());

        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<String, TelephonyManager.SimAutoPinManagementException>
                receiver = new TestOutcomeReceiver<>();
        manager.enrollSimInAutoPinManagement("1111", executor, receiver);

        TelephonyManager.SimAutoPinManagementException result = receiver.getError();
        assertEquals(TelephonyManager.SIM_PIN_ENROLLMENT_RESULT_FAILED_SIM_LOCK_ALREADY_ACTIVE,
                result.getErrorCode());
    }

    @Test
    @EnableFlags({
        android.security.Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT,
        android.security.Flags.FLAG_SIM_PIN_AUTO_MANAGEMENT_ADDITIONS
    })
    public void testEnrollSimInAutoPinManagement_failureWrongPin()
            throws RemoteException, InterruptedException {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        TelephonyManager manager = mTelephonyManager.createForSubscriptionId(1);

        doAnswer((Answer<Void>) invocation -> {
            ResultReceiver receiver = invocation.getArgument(2);
            Bundle bundle = new Bundle();
            // Simulate 3 attempts remaining
            bundle.putInt(TelephonyManager.KEY_MANAGED_SIM_PIN_ENROLLMENT_ATTEMPTS, 3);

            receiver.send(TelephonyManager.SIM_PIN_ENROLLMENT_RESULT_FAILED_WRONG_PIN, bundle);
            return null;
        }).when(mMockITelephony).enrollSimInAutoPinManagement(eq(1), eq("1111"), any());

        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<String, TelephonyManager.SimAutoPinManagementException>
                receiver = new TestOutcomeReceiver<>();
        manager.enrollSimInAutoPinManagement("1111", executor, receiver);

        TelephonyManager.SimAutoPinManagementException result = receiver.getError();
        assertEquals(TelephonyManager.SIM_PIN_ENROLLMENT_RESULT_FAILED_WRONG_PIN,
                result.getErrorCode());

        // Assert the parsed attempts match the bundle data
        assertEquals(3, result.getAttemptsRemaining());
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_SIM_PIN_AUTO_MANAGEMENT_ADDITIONS)
    public void testUnenrollSimInAutoPinManagement_success()
            throws RemoteException, InterruptedException {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        TelephonyManager manager = mTelephonyManager.createForSubscriptionId(1);

        doAnswer((Answer<Void>) invocation -> {
            ResultReceiver receiver = invocation.getArgument(RECEIVER_ARG_INDEX);
            receiver.send(TelephonyManager.SIM_PIN_UNENROLLMENT_RESULT_SUCCESSFUL, new Bundle());
            return null;
        }).when(mMockITelephony).unenrollSimFromAutoPinManagement(eq(1), eq(""), any());

        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<Void, TelephonyManager.SimAutoPinManagementException>
                receiver = new TestOutcomeReceiver<>();
        manager.unenrollSimFromAutoPinManagement(executor, receiver);

        assertEquals(true, receiver.hasNullResult());
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_SIM_PIN_AUTO_MANAGEMENT_ADDITIONS)
    public void testUnenrollSimInAutoPinManagement_failure()
            throws RemoteException, InterruptedException {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        TelephonyManager manager = mTelephonyManager.createForSubscriptionId(1);

        doAnswer((Answer<Void>) invocation -> {
            ResultReceiver receiver = invocation.getArgument(RECEIVER_ARG_INDEX);
            receiver.send(TelephonyManager.SIM_PIN_UNENROLLMENT_RESULT_FAILED_PIN_UNAVAILABLE,
                    new Bundle());
            return null;
        }).when(mMockITelephony).unenrollSimFromAutoPinManagement(eq(1), eq(""), any());

        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<Void, TelephonyManager.SimAutoPinManagementException>
                receiver = new TestOutcomeReceiver<>();
        manager.unenrollSimFromAutoPinManagement(executor, receiver);

        TelephonyManager.SimAutoPinManagementException result = receiver.getError();
        assertEquals(TelephonyManager.SIM_PIN_UNENROLLMENT_RESULT_FAILED_PIN_UNAVAILABLE,
                result.getErrorCode());
    }

    @Test
    @EnableFlags({
        android.security.Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT,
        android.security.Flags.FLAG_SIM_PIN_AUTO_MANAGEMENT_ADDITIONS
    })
    public void testUnenrollSimInAutoPinManagement_failureWrongPin()
            throws RemoteException, InterruptedException {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        TelephonyManager manager = mTelephonyManager.createForSubscriptionId(1);

        doAnswer((Answer<Void>) invocation -> {
            ResultReceiver receiver = invocation.getArgument(RECEIVER_ARG_INDEX);
            Bundle bundle = new Bundle();
            bundle.putInt(TelephonyManager.KEY_MANAGED_SIM_PIN_ENROLLMENT_ATTEMPTS, 2);

            receiver.send(TelephonyManager.SIM_PIN_UNENROLLMENT_RESULT_FAILED_CANNOT_DISABLE_PIN,
                    bundle);
            return null;
        }).when(mMockITelephony).unenrollSimFromAutoPinManagement(eq(1), eq(""), any());

        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<Void, TelephonyManager.SimAutoPinManagementException>
                receiver = new TestOutcomeReceiver<>();
        manager.unenrollSimFromAutoPinManagement(executor, receiver);

        TelephonyManager.SimAutoPinManagementException result = receiver.getError();
        assertEquals(TelephonyManager.SIM_PIN_UNENROLLMENT_RESULT_FAILED_CANNOT_DISABLE_PIN,
                result.getErrorCode());

        assertEquals(2, result.getAttemptsRemaining());
    }

    @Test
    @EnableFlags({
        android.security.Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT,
        android.security.Flags.FLAG_SIM_PIN_AUTO_MANAGEMENT_ADDITIONS
    })
    public void testUnenrollSimInAutoPinManagementWithNewPin_success()
            throws RemoteException, InterruptedException {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        TelephonyManager manager = mTelephonyManager.createForSubscriptionId(1);

        doAnswer((Answer<Void>) invocation -> {
            ResultReceiver receiver = invocation.getArgument(RECEIVER_ARG_INDEX);
            receiver.send(TelephonyManager.SIM_PIN_UNENROLLMENT_RESULT_SUCCESSFUL, new Bundle());
            return null;
        }).when(mMockITelephony).unenrollSimFromAutoPinManagement(eq(1), eq("5678"), any());

        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<Void, TelephonyManager.SimAutoPinManagementException>
                receiver = new TestOutcomeReceiver<>();
        manager.unenrollSimFromAutoPinManagement("5678", executor, receiver);

        assertEquals(true, receiver.hasNullResult());
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT)
    public void testGetAutoManagedPinForSim_success()
            throws RemoteException, InterruptedException {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        TelephonyManager manager = mTelephonyManager.createForSubscriptionId(1);

        doAnswer((Answer<Void>) invocation -> {
            Bundle bundle = new Bundle();
            bundle.putString(TelephonyManager.KEY_MANAGED_SIM_PIN_ENROLLMENT_GENERATED_PIN, "1234");

            ResultReceiver receiver = invocation.getArgument(1);
            receiver.send(TelephonyManager.GET_AUTO_MANAGED_PIN_RESULT_SUCCESSFUL, bundle);
            return null;
        }).when(mMockITelephony).getAutoManagedPinForSim(eq(1), any());

        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<String, TelephonyManager.SimAutoPinManagementException>
                receiver = new TestOutcomeReceiver<>();
        manager.getAutoManagedPinForSim(executor, receiver);

        String result = receiver.getResult();
        assertEquals("1234", result);
    }

    @Test
    @EnableFlags(android.security.Flags.FLAG_AUTO_SIM_PIN_MANAGEMENT)
    public void testGetAutoManagedPinForSim_failure()
            throws RemoteException, InterruptedException {
        assumeTrue(hasFeature(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION, true));
        TelephonyManager manager = mTelephonyManager.createForSubscriptionId(1);

        doAnswer((Answer<Void>) invocation -> {
            Bundle bundle = new Bundle();
            bundle.putString(TelephonyManager.KEY_MANAGED_SIM_PIN_ENROLLMENT_GENERATED_PIN, "");

            ResultReceiver receiver = invocation.getArgument(1);
            receiver.send(TelephonyManager.GET_AUTO_MANAGED_PIN_RESULT_FAILED_NOT_ENROLLED, bundle);
            return null;
        }).when(mMockITelephony).getAutoManagedPinForSim(eq(1), any());

        Executor executor = Executors.newSingleThreadExecutor();
        TestOutcomeReceiver<String, TelephonyManager.SimAutoPinManagementException>
                receiver = new TestOutcomeReceiver<>();
        manager.getAutoManagedPinForSim(executor, receiver);

        TelephonyManager.SimAutoPinManagementException result = receiver.getError();
        assertEquals(TelephonyManager.GET_AUTO_MANAGED_PIN_RESULT_FAILED_NOT_ENROLLED,
                result.getErrorCode());
    }

    private static class TestOutcomeReceiver<R, E extends Throwable>
            implements OutcomeReceiver<R, E> {
        final int mTimeoutSeconds = 3;
        CountDownLatch mLatch = new CountDownLatch(1);
        AtomicReference<R> mResult = new AtomicReference<>();
        AtomicReference<E> mError = new AtomicReference<>();

        R getResult() throws InterruptedException {
            assertTrue(mLatch.await(mTimeoutSeconds, TimeUnit.SECONDS));
            assertNotNull(mResult.get());
            return mResult.get();
        }

        boolean hasNullResult() throws InterruptedException {
            assertTrue(mLatch.await(mTimeoutSeconds, TimeUnit.SECONDS));
            return mResult.get() == null;
        }

        E getError() throws InterruptedException {
            assertTrue(mLatch.await(mTimeoutSeconds, TimeUnit.SECONDS));
            assertNotNull(mError.get());
            return mError.get();
        }

        @Override
        public void onResult(R result) {
            mResult.set(result);
            mLatch.countDown();
        }

        @Override
        public void onError(E error) {
            mError.set(error);
            mLatch.countDown();
        }
    }

    @Test
    public void testSetSimOperatorNameForPhone_truncation() {
        // This test verifies that setSimOperatorNameForPhone safely handles
        // oversized carrier names by truncating them instead of throwing
        // IllegalArgumentException.

        // 1. Test with a normal name (should succeed and not truncate)
        String normalName = "T-Mobile";
        mTelephonyManager.setSimOperatorNameForPhone(0, normalName);
        assertEquals(normalName, mTelephonyManager.getSimOperatorNameForPhone(0));

        // 2. Test with a very long name (exceeding 91 bytes)
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            sb.append("A");
        }
        String longName = sb.toString();

        // Without the fix, this call would throw IllegalArgumentException and crash the
        // process. With the fix, it should succeed.
        try {
            mTelephonyManager.setSimOperatorNameForPhone(0, longName);
        } catch (IllegalArgumentException e) {
            fail("setSimOperatorNameForPhone threw IllegalArgumentException for long name: "
                    + e.getMessage());
        }

        // Verify that the name was truncated to fit the SystemProperties limit.
        // The limit is dynamically calculated based on the number of SIM slots
        // (entries in the property).
        // We use split(",", -1) to preserve empty entries (e.g. "," for 2 empty slots).
        String currentProp = android.os.SystemProperties.get("gsm.sim.operator.alpha");
        int numberOfEntries = 1;
        if (currentProp != null && !currentProp.isEmpty()) {
            numberOfEntries = currentProp.split(",", -1).length;
        }
        numberOfEntries = Math.max(numberOfEntries, 1);

        int maxOperatorLength = (android.os.SystemProperties.PROP_VALUE_MAX
                - numberOfEntries) / numberOfEntries;
        String expectedTruncatedName = longName.substring(0, maxOperatorLength);
        assertEquals(expectedTruncatedName,
                mTelephonyManager.getSimOperatorNameForPhone(0));
    }

    private static byte[] hexStringToBytes(String s) {
        byte[] ret;
        if (s == null) return null;
        int sz = s.length();
        ret = new byte[sz / 2];

        for (int i = 0; i < sz; i += 2) {
            ret[i / 2] = (byte) ((hexCharToInt(s.charAt(i)) << 4)
                                | hexCharToInt(s.charAt(i + 1)));
        }

        return ret;
    }

    private static int hexCharToInt(char c) {
        if (c >= '0' && c <= '9') return (c - '0');
        if (c >= 'A' && c <= 'F') return (c - 'A' + 10);
        if (c >= 'a' && c <= 'f') return (c - 'a' + 10);

        throw new RuntimeException("invalid hex char '" + c + "'");
    }
}
