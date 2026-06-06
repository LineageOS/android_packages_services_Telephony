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

import static com.android.internal.telephony.util.TelephonyUtils.TELEPHONY_FEATURE_ENFORCEMENT_VENDOR_API_LEVEL;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.compat.testing.PlatformCompatChangeRule;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.os.Build;
import android.os.Handler;
import android.os.PermissionEnforcer;
import android.os.PersistableBundle;
import android.os.UserHandle;
import android.os.test.FakePermissionEnforcer;
import android.service.carrier.CarrierIdentifier;
import android.telephony.CarrierConfigManager;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.telephony.TelephonyRegistryManager;
import android.testing.AndroidTestingRunner;

import androidx.test.InstrumentationRegistry;

import com.android.TelephonyTestBase;
import com.android.internal.telephony.IccCardConstants;
import com.android.internal.telephony.flags.FeatureFlags;
import com.android.internal.telephony.subscription.SubscriptionManagerService;

import libcore.junit.util.compat.CoreCompatChangeRule.EnableCompatChanges;

import org.junit.After;
import org.junit.Before;
import org.junit.Ignore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Unit Test for CarrierConfigLoader.
 */
@RunWith(AndroidTestingRunner.class)
public class CarrierConfigLoaderTest extends TelephonyTestBase {
    @Rule
    public TestRule compatChangeRule = new PlatformCompatChangeRule();

    private static final String TAG = CarrierConfigLoaderTest.class.getSimpleName();
    private static final int DEFAULT_PHONE_ID = 0;
    private static final int DEFAULT_SUB_ID = SubscriptionManager.getDefaultSubscriptionId();
    private static final String PLATFORM_CARRIER_CONFIG_PACKAGE = "com.android.carrierconfig";
    private static final String PLATFORM_CARRIER_CONFIG_FEATURE = "com.android.carrierconfig";
    private static final long PLATFORM_CARRIER_CONFIG_PACKAGE_VERSION_CODE = 1;
    private static final String CARRIER_CONFIG_EXAMPLE_KEY =
            CarrierConfigManager.KEY_CARRIER_USSD_METHOD_INT;
    private static final int CARRIER_CONFIG_EXAMPLE_VALUE =
            CarrierConfigManager.USSD_OVER_CS_PREFERRED;

    @Mock Resources mResources;
    @Mock PackageManager mPackageManager;
    @Mock PackageInfo mPackageInfo;
    @Mock SubscriptionManagerService mSubscriptionManagerService;
    @Mock SharedPreferences mSharedPreferences;
    @Mock TelephonyRegistryManager mTelephonyRegistryManager;
    @Mock FeatureFlags mFeatureFlags;

    private TelephonyManager mTelephonyManager;
    private CarrierConfigLoader mCarrierConfigLoader;
    private Handler mHandler;
    private int mCapturedCarrierId;
    private int mCapturedCarrierServiceUid;
    private int[] mCapturedPackageUids;
    private int mFakeCallingUid;
    private boolean mFakeIsSdkSandboxUid;

    // The AIDL stub will use PermissionEnforcer to check permission from the caller.
    private FakePermissionEnforcer mFakePermissionEnforcer = new FakePermissionEnforcer();

    @Before
    public void setUp() throws Exception {
        super.setUp();
        setupTestLooper();
        doReturn(true).when(mPackageManager).hasSystemFeature(
                eq(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION));
        doReturn(Context.PERMISSION_ENFORCER_SERVICE).when(mContext).getSystemServiceName(
                eq(PermissionEnforcer.class));
        doReturn(mFakePermissionEnforcer).when(mContext).getSystemService(
                eq(Context.PERMISSION_ENFORCER_SERVICE));
        replaceInstance(SubscriptionManagerService.class, "sInstance", null,
                mSubscriptionManagerService);

        // TODO: replace doReturn/when with when/thenReturn which is more readable
        doReturn(mSharedPreferences).when(mContext).getSharedPreferences(anyString(), anyInt());
        doReturn(Build.FINGERPRINT).when(mSharedPreferences).getString(eq("build_fingerprint"),
                any());
        doReturn(mPackageManager).when(mContext).getPackageManager();
        doReturn(new String[]{TAG}).when(mPackageManager).getPackagesForUid(anyInt());

        doReturn(mResources).when(mContext).getResources();
        doReturn(InstrumentationRegistry.getTargetContext().getFilesDir()).when(
                mContext).getFilesDir();
        doReturn(PLATFORM_CARRIER_CONFIG_PACKAGE).when(mResources).getString(
                eq(R.string.platform_carrier_config_package));
        mTelephonyManager = mContext.getSystemService(TelephonyManager.class);
        doReturn(1).when(mTelephonyManager).getSupportedModemCount();
        doReturn(1).when(mTelephonyManager).getActiveModemCount();
        doReturn("spn").when(mTelephonyManager).getSimOperatorNameForPhone(anyInt());
        doReturn("310260").when(mTelephonyManager).getSimOperatorNumericForPhone(anyInt());
        doReturn(mPackageInfo).when(mPackageManager).getPackageInfo(
                eq(PLATFORM_CARRIER_CONFIG_PACKAGE), eq(0) /*flags*/);
        doReturn(mPackageInfo).when(mPackageManager).getPackageInfoAsUser(
                eq(PLATFORM_CARRIER_CONFIG_PACKAGE), eq(0) /*flags*/, anyInt());
        doReturn(PLATFORM_CARRIER_CONFIG_PACKAGE_VERSION_CODE).when(
                mPackageInfo).getLongVersionCode();
        when(mContext.getSystemServiceName(TelephonyRegistryManager.class)).thenReturn(
                Context.TELEPHONY_REGISTRY_SERVICE);
        when(mContext.getSystemService(TelephonyRegistryManager.class)).thenReturn(
                mTelephonyRegistryManager);
        doReturn(true).when(mContext).bindServiceAsUser(
                any(Intent.class), any(ServiceConnection.class), anyInt(), any(UserHandle.class));

        mCarrierConfigLoader = new CarrierConfigLoader(mContext, mTestLooper, mFeatureFlags) {
            @Override
            public boolean isUserBuild() {
                return true;
            }

            @Override
            protected void writeCarrierServiceConfigOverridesReported(int carrierId,
                    int carrierServiceUid, int[] packageUids) {
                mCapturedCarrierId = carrierId;
                mCapturedCarrierServiceUid = carrierServiceUid;
                mCapturedPackageUids = packageUids;
            }

            @Override
            protected int getBinderCallingUid() {
                return mFakeCallingUid;
            }

            @Override
            protected boolean isSdkSandboxUidInternal(int uid) {
                return mFakeIsSdkSandboxUid;
            }
        };
        mHandler = mCarrierConfigLoader.getHandler();

        // Clear all configs to have the same starting point.
        mCarrierConfigLoader.clearConfigForPhone(DEFAULT_PHONE_ID, false);
    }

    @After
    public void tearDown() throws Exception {
        mContext.revokeAllPermissions();
        mFakePermissionEnforcer.revoke(android.Manifest.permission.DUMP);
        mFakePermissionEnforcer.revoke(android.Manifest.permission.MODIFY_PHONE_STATE);
        mFakePermissionEnforcer.revoke(android.Manifest.permission.READ_PRIVILEGED_PHONE_STATE);
        super.tearDown();
    }

    /**
     * Verifies that SecurityException should throw when call #updateConfigForPhoneId() without
     * MODIFY_PHONE_STATE permission.
     */
    @Test
    public void testUpdateConfigForPhoneId_noPermission() throws Exception {
        assertThrows(SecurityException.class,
                () -> mCarrierConfigLoader.updateConfigForPhoneId(DEFAULT_PHONE_ID,
                        IccCardConstants.INTENT_VALUE_ICC_ABSENT));
    }

    /**
     * Verifies that IllegalArgumentException should throw when call #updateConfigForPhoneId() with
     * invalid phoneId.
     */
    @Test
    public void testUpdateConfigForPhoneId_invalidPhoneId() throws Exception {
        mFakePermissionEnforcer.grant(android.Manifest.permission.MODIFY_PHONE_STATE);

        assertThrows(IllegalArgumentException.class,
                () -> mCarrierConfigLoader.updateConfigForPhoneId(
                        SubscriptionManager.INVALID_PHONE_INDEX,
                        IccCardConstants.INTENT_VALUE_ICC_ABSENT));
    }

    /**
     * Verifies that when call #updateConfigForPhoneId() with SIM absence, both carrier config from
     * default app and carrier should be cleared but no-sim config should be loaded.
     */
    @Test
    public void testUpdateConfigForPhoneId_simAbsent() throws Exception {
        // Bypass case if default subId is not supported by device to reduce flakiness
        if (!SubscriptionManager.isValidPhoneId(SubscriptionManager.getPhoneId(DEFAULT_SUB_ID))) {
            return;
        }
        mFakePermissionEnforcer.grant(android.Manifest.permission.MODIFY_PHONE_STATE);
        doNothing().when(mContext).sendBroadcastAsUser(any(Intent.class), any(UserHandle.class));

        // Prepare a cached config to fetch from xml
        PersistableBundle config = getTestConfig();
        mCarrierConfigLoader.saveNoSimConfigToXml(PLATFORM_CARRIER_CONFIG_PACKAGE, config);
        mCarrierConfigLoader.updateConfigForPhoneId(DEFAULT_PHONE_ID,
                IccCardConstants.INTENT_VALUE_ICC_ABSENT);
        processOneMessage();
        processOneMessage();
        processOneMessage();
        processOneMessage();

        assertThat(mCarrierConfigLoader.getConfigFromDefaultApp(DEFAULT_PHONE_ID)).isNull();
        assertThat(mCarrierConfigLoader.getConfigFromCarrierApp(DEFAULT_PHONE_ID)).isNull();
        assertThat(mCarrierConfigLoader.getNoSimConfig().getInt(CARRIER_CONFIG_EXAMPLE_KEY))
                .isEqualTo(CARRIER_CONFIG_EXAMPLE_VALUE);
        verify(mContext).sendBroadcastAsUser(any(Intent.class), any(UserHandle.class));
        verify(mTelephonyRegistryManager).notifyCarrierConfigChanged(
                eq(DEFAULT_PHONE_ID),
                eq(SubscriptionManager.INVALID_SUBSCRIPTION_ID),
                eq(TelephonyManager.UNKNOWN_CARRIER_ID),
                eq(TelephonyManager.UNKNOWN_CARRIER_ID));
    }

    /**
     * Verifies that with cached config in XML, calling #updateConfigForPhoneId() with SIM loaded
     * will return the right config in the XML.
     */
    @Test
    @Ignore("b/257169357")
    public void testUpdateConfigForPhoneId_simLoaded_withCachedConfigInXml() throws Exception {
        // Bypass case if default subId is not supported by device to reduce flakiness
        if (!SubscriptionManager.isValidPhoneId(SubscriptionManager.getPhoneId(DEFAULT_SUB_ID))) {
            return;
        }
        mFakePermissionEnforcer.grant(android.Manifest.permission.MODIFY_PHONE_STATE);

        // Prepare to make sure we can save the config into the XML file which used as cache
        doReturn(PLATFORM_CARRIER_CONFIG_PACKAGE).when(mTelephonyManager)
                .getCarrierServicePackageNameForLogicalSlot(anyInt());

        // Save the sample config into the XML file
        PersistableBundle config = getTestConfig();
        CarrierIdentifier carrierId = mCarrierConfigLoader.getCarrierIdentifierForPhoneId(
                DEFAULT_PHONE_ID);
        mCarrierConfigLoader.saveConfigToXml(PLATFORM_CARRIER_CONFIG_PACKAGE, "",
                DEFAULT_PHONE_ID, carrierId, config);
        mCarrierConfigLoader.updateConfigForPhoneId(DEFAULT_PHONE_ID,
                IccCardConstants.INTENT_VALUE_ICC_LOADED);
        processAllMessages();

        assertThat(mCarrierConfigLoader.getConfigFromDefaultApp(DEFAULT_PHONE_ID).getInt(
                CARRIER_CONFIG_EXAMPLE_KEY)).isEqualTo(CARRIER_CONFIG_EXAMPLE_VALUE);

    }

    /**
     * Verifies that SecurityException should throw if call #overrideConfig() without
     * MODIFY_PHONE_STATE permission.
     */
    @Test
    public void testOverrideConfig_noPermission() throws Exception {
        assertThrows(SecurityException.class,
                () -> mCarrierConfigLoader.overrideConfig(DEFAULT_SUB_ID, PersistableBundle.EMPTY,
                        false));
    }

    /**
     * Verifies IllegalArgumentException should throw if call #overrideConfig() with invalid subId.
     */
    @Test
    public void testOverrideConfig_invalidSubId() throws Exception {
        mFakePermissionEnforcer.grant(android.Manifest.permission.MODIFY_PHONE_STATE);

        assertThrows(IllegalArgumentException.class, () -> mCarrierConfigLoader.overrideConfig(
                SubscriptionManager.INVALID_SUBSCRIPTION_ID, new PersistableBundle(), false));
    }

    /**
     * Verifies that override config is not null when calling #overrideConfig with null bundle.
     */
    @Test
    public void testOverrideConfig_withNullBundle() throws Exception {
        // Bypass case if default subId is not supported by device to reduce flakiness
        if (!SubscriptionManager.isValidPhoneId(SubscriptionManager.getPhoneId(DEFAULT_SUB_ID))) {
            return;
        }
        mFakePermissionEnforcer.grant(android.Manifest.permission.MODIFY_PHONE_STATE);

        mCarrierConfigLoader.overrideConfig(DEFAULT_SUB_ID, null /*overrides*/,
                false/*persistent*/);
        processOneMessage();
        processOneMessage();

        assertThat(mCarrierConfigLoader.getOverrideConfig(DEFAULT_PHONE_ID).isEmpty()).isTrue();
        verify(mSubscriptionManagerService).updateSubscriptionByCarrierConfig(
                eq(DEFAULT_PHONE_ID), eq(PLATFORM_CARRIER_CONFIG_PACKAGE),
                any(PersistableBundle.class), any(Runnable.class));
    }

    /**
     * Verifies that override config is not null when calling #overrideConfig with non-null bundle.
     */
    @Test
    public void testOverrideConfig_withNonNullBundle() throws Exception {
        // Bypass case if default subId is not supported by device to reduce flakiness
        if (!SubscriptionManager.isValidPhoneId(SubscriptionManager.getPhoneId(DEFAULT_SUB_ID))) {
            return;
        }
        mFakePermissionEnforcer.grant(android.Manifest.permission.MODIFY_PHONE_STATE);

        PersistableBundle config = getTestConfig();
        mCarrierConfigLoader.overrideConfig(DEFAULT_SUB_ID, config /*overrides*/,
                false/*persistent*/);
        processOneMessage();
        processOneMessage();
        assertThat(mCarrierConfigLoader.getOverrideConfig(DEFAULT_PHONE_ID).getInt(
                CARRIER_CONFIG_EXAMPLE_KEY)).isEqualTo(CARRIER_CONFIG_EXAMPLE_VALUE);
        verify(mSubscriptionManagerService).updateSubscriptionByCarrierConfig(
                eq(DEFAULT_PHONE_ID), eq(PLATFORM_CARRIER_CONFIG_PACKAGE),
                any(PersistableBundle.class), any(Runnable.class));
    }

    /**
     * The test case verified the blocking of the selectable carrier config values not to be
     * override. The same values are allowed in case if that is MockModem to run the CTS test
     * cases.
     */
    @Test
    public void testOverrideConfig_blockedKeys() {
        if (!SubscriptionManager.isValidPhoneId(SubscriptionManager.getPhoneId(DEFAULT_SUB_ID))) {
            return;
        }
        mFakePermissionEnforcer.grant(android.Manifest.permission.MODIFY_PHONE_STATE);
        PersistableBundle overrides = new PersistableBundle();

        // Case 1, If mock modem service is used, it should be allowed.
        when(mTelephonyManager.getModemService()).thenReturn(
                "android.telephony.mockmodem.MockModemService");
        overrides.putBoolean(
                CarrierConfigManager.KEY_SATELLITE_ENTITLEMENT_SUPPORTED_BOOL, false);
        mCarrierConfigLoader.overrideConfig(DEFAULT_SUB_ID, overrides /*overrides*/,
                false/*persistent*/);
        processOneMessage();
        processOneMessage();
        assertNotNull(mCarrierConfigLoader.getOverrideConfig(DEFAULT_PHONE_ID));
        assertThat(mCarrierConfigLoader.getOverrideConfig(DEFAULT_PHONE_ID).getBoolean(
                CarrierConfigManager.KEY_SATELLITE_ENTITLEMENT_SUPPORTED_BOOL)).isFalse();

        // Clear override config for next test.
        mCarrierConfigLoader.overrideConfig(DEFAULT_SUB_ID, null, false);

        // Case 2, If not mock modem then do not override and throw security exception as the key
        // KEY_SATELLITE_ENTITLEMENT_SUPPORTED_BOOL is blocked.
        when(mTelephonyManager.getModemService()).thenReturn(null);
        overrides.clear();
        overrides.putBoolean(
                CarrierConfigManager.KEY_SATELLITE_ENTITLEMENT_SUPPORTED_BOOL, false);
        try {
            // Call overrideConfig on the local instance
            mCarrierConfigLoader.overrideConfig(DEFAULT_SUB_ID, overrides /*overrides*/,
                    false/*persistent*/);
            fail("Not received the SecurityException");
        } catch (SecurityException se) {
            // expected
        }

        // Case 3, In case of mock modem and userBuild is true the key
        // KEY_SATELLITE_ATTACH_SUPPORTED_BOOL is allowed as it is not blocked
        when(mTelephonyManager.getModemService()).thenReturn(
                "android.telephony.mockmodem.MockModemService");
        overrides.clear();
        overrides.putBoolean(
                CarrierConfigManager.KEY_SATELLITE_ATTACH_SUPPORTED_BOOL, true);
        mCarrierConfigLoader.clearConfigForPhone(DEFAULT_PHONE_ID, false);
        mCarrierConfigLoader.overrideConfig(DEFAULT_SUB_ID, overrides /*overrides*/,
                false/*persistent*/);
        processOneMessage();
        processOneMessage();
        assertThat(mCarrierConfigLoader.getOverrideConfig(DEFAULT_PHONE_ID).getBoolean(
                CarrierConfigManager.KEY_SATELLITE_ATTACH_SUPPORTED_BOOL)).isTrue();

        // Case 4, In case not a mock modem still KEY_SATELLITE_ATTACH_SUPPORTED_BOOL is allowed
        // as it is not blocked
        when(mTelephonyManager.getModemService()).thenReturn(null);
        overrides.clear();
        overrides.putBoolean(
                CarrierConfigManager.KEY_SATELLITE_ATTACH_SUPPORTED_BOOL, false);
        mCarrierConfigLoader.overrideConfig(DEFAULT_SUB_ID, overrides /*overrides*/,
                false/*persistent*/);
        processAllMessages();
        assertThat(mCarrierConfigLoader.getOverrideConfig(DEFAULT_PHONE_ID).getBoolean(
                CarrierConfigManager.KEY_SATELLITE_ATTACH_SUPPORTED_BOOL)).isFalse();

    }

    // TODO(b/184040111): Enable test case when support disabling carrier privilege
    // Phone/System UID always has carrier privilege (TelephonyPermission#getCarrierPrivilegeStatus)
    // when running the test here.
    /**
     * Verifies that SecurityException should throw when calling notifyConfigChangedForSubId without
     * MODIFY_PHONE_STATE permission.
     */
    @Ignore
    public void testNotifyConfigChangedForSubId_noPermission() throws Exception {
        setCarrierPrivilegesForSubId(false, DEFAULT_SUB_ID);

        assertThrows(SecurityException.class,
                () -> mCarrierConfigLoader.notifyConfigChangedForSubId(DEFAULT_SUB_ID));
    }

    /**
     * Verifies that SecurityException should throw when calling getDefaultCarrierServicePackageName
     * without READ_PRIVILEGED_PHONE_STATE permission.
     */
    @Test
    public void testGetDefaultCarrierServicePackageName_noPermission() {
        assertThrows(SecurityException.class,
                () -> mCarrierConfigLoader.getDefaultCarrierServicePackageName());
    }

    /**
     * Verifies that the right default carrier service package name is return when calling
     * getDefaultCarrierServicePackageName with permission.
     */
    @Test
    public void testGetDefaultCarrierServicePackageName_withPermission() {
        mFakePermissionEnforcer.grant(android.Manifest.permission.READ_PRIVILEGED_PHONE_STATE);

        assertThat(mCarrierConfigLoader.getDefaultCarrierServicePackageName())
                .isEqualTo(PLATFORM_CARRIER_CONFIG_PACKAGE);
    }

    // TODO(b/184040111): Enable test case when support disabling carrier privilege
    // Phone/System UID always has carrier privilege (TelephonyPermission#getCarrierPrivilegeStatus)
    // when running the test here.
    /**
     * Verifies that without permission, #getConfigForSubId will return an empty PersistableBundle.
     */
    @Ignore
    public void testGetConfigForSubId_noPermission() {
        // Bypass case if default subId is not supported by device to reduce flakiness
        if (!SubscriptionManager.isValidPhoneId(SubscriptionManager.getPhoneId(DEFAULT_SUB_ID))) {
            return;
        }
        setCarrierPrivilegesForSubId(false, DEFAULT_SUB_ID);

        assertThat(mCarrierConfigLoader.getConfigForSubId(DEFAULT_SUB_ID,
                PLATFORM_CARRIER_CONFIG_PACKAGE)).isEqualTo(PersistableBundle.EMPTY);
    }

    /**
     * Verifies that when have no DUMP permission, the #dump() method shows permission denial.
     */
    @Test
    public void testDump_noPermission() {
        StringWriter stringWriter = new StringWriter();
        mCarrierConfigLoader.dump(new FileDescriptor(), new PrintWriter(stringWriter),
                new String[0]);
        stringWriter.flush();

        assertThat(stringWriter.toString()).contains("Permission Denial:");
    }

    /**
     * Verifies that when have DUMP permission, the #dump() method can dump the CarrierConfigLoader.
     */
    @Test
    public void testDump_withPermission() {
        mContext.grantPermission(android.Manifest.permission.DUMP);

        StringWriter stringWriter = new StringWriter();
        mCarrierConfigLoader.dump(new FileDescriptor(), new PrintWriter(stringWriter),
                new String[0]);
        stringWriter.flush();

        String dumpContent = stringWriter.toString();
        assertThat(dumpContent).contains("CarrierConfigLoader:");
        assertThat(dumpContent).doesNotContain("Permission Denial:");
    }

    @Test
    @EnableCompatChanges({TelephonyManager.ENABLE_FEATURE_MAPPING})
    public void testGetConfigForSubIdWithFeature_withTelephonyFeatureMapping() throws Exception {
        doNothing().when(mContext).enforcePermission(
                eq(android.Manifest.permission.READ_PRIVILEGED_PHONE_STATE),
                anyInt(), anyInt(), anyString());

        // Replace field to set vendor API level to the one where the exceptions are enabled.
        replaceInstance(CarrierConfigLoader.class, "mVendorApiLevel", mCarrierConfigLoader,
                TELEPHONY_FEATURE_ENFORCEMENT_VENDOR_API_LEVEL);

        doReturn(false).when(mPackageManager).hasSystemFeature(
                eq(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION));

        // Not defined required feature, expect UnsupportedOperationException
        assertThrows(UnsupportedOperationException.class,
                () -> mCarrierConfigLoader.getConfigForSubIdWithFeature(DEFAULT_SUB_ID,
                        PLATFORM_CARRIER_CONFIG_PACKAGE, PLATFORM_CARRIER_CONFIG_FEATURE));

        doReturn(true).when(mPackageManager).hasSystemFeature(
                eq(PackageManager.FEATURE_TELEPHONY_SUBSCRIPTION));

        // Defined required feature, not expect UnsupportedOperationException
        try {
            mCarrierConfigLoader.getConfigForSubIdWithFeature(DEFAULT_SUB_ID,
                    PLATFORM_CARRIER_CONFIG_PACKAGE, PLATFORM_CARRIER_CONFIG_FEATURE);
        } catch (UnsupportedOperationException e) {
            fail("not expected UnsupportedOperationException");
        }
    }

    private static PersistableBundle getTestConfig() {
        PersistableBundle config = new PersistableBundle();
        config.putInt(CARRIER_CONFIG_EXAMPLE_KEY, CARRIER_CONFIG_EXAMPLE_VALUE);
        return config;
    }

    private void setCarrierPrivilegesForSubId(boolean hasCarrierPrivileges, int subId) {
        TelephonyManager mockTelephonyManager = Mockito.mock(TelephonyManager.class);
        doReturn(mockTelephonyManager).when(mTelephonyManager).createForSubscriptionId(subId);
        doReturn(hasCarrierPrivileges ? TelephonyManager.CARRIER_PRIVILEGE_STATUS_HAS_ACCESS
                : TelephonyManager.CARRIER_PRIVILEGE_STATUS_NO_ACCESS).when(
                mockTelephonyManager).getCarrierPrivilegeStatus(anyInt());
    }

    @Test
    public void testMultiSimConfigChanged() throws Exception {
        replaceInstance(TelephonyManager.class, "sInstance", null, mTelephonyManager);
        mFakePermissionEnforcer.grant(android.Manifest.permission.MODIFY_PHONE_STATE);

        // Changed from 1 to 2.
        doReturn(2).when(mTelephonyManager).getActiveModemCount();
        doReturn(true).when(mContext).bindService(
                any(Intent.class), any(ServiceConnection.class), anyInt());
        doNothing().when(mContext).sendBroadcastAsUser(any(Intent.class), any(UserHandle.class));
        mHandler.sendMessage(mHandler.obtainMessage(17 /* EVENT_MULTI_SIM_CONFIG_CHANGED */));
        processAllMessages();

        mCarrierConfigLoader.updateConfigForPhoneId(1, IccCardConstants.INTENT_VALUE_ICC_ABSENT);
        processAllMessages();
    }

    @Test
    public void testSystemUnlocked_noCallback() throws Exception {
        replaceInstance(TelephonyManager.class, "sInstance", null, mTelephonyManager);
        replaceInstance(CarrierConfigLoader.class, "mHasSentConfigChange",
                mCarrierConfigLoader, new boolean[]{true});
        doNothing().when(mContext).sendBroadcastAsUser(any(Intent.class), any(UserHandle.class));

        mFakePermissionEnforcer.grant(android.Manifest.permission.MODIFY_PHONE_STATE);
        // Prepare to make sure we can save the config into the XML file which used as cache
        doReturn(PLATFORM_CARRIER_CONFIG_PACKAGE).when(mTelephonyManager)
                .getCarrierServicePackageNameForLogicalSlot(anyInt());

        doReturn(true).when(mContext).bindService(
                any(Intent.class), any(ServiceConnection.class), anyInt());
        Mockito.clearInvocations(mTelephonyRegistryManager);
        Mockito.clearInvocations(mContext);
        mHandler.sendMessage(mHandler.obtainMessage(13 /* EVENT_SYSTEM_UNLOCKED */));
        processOneMessage();
        mHandler.sendMessage(mHandler.obtainMessage(5 /* EVENT_FETCH_DEFAULT_DONE */));
        processOneMessage();
        processOneMessage();
        mHandler.sendMessage(mHandler.obtainMessage(6 /* EVENT_FETCH_CARRIER_DONE */));
        processOneMessage();
        processOneMessage();

        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mSubscriptionManagerService).updateSubscriptionByCarrierConfig(eq(0), anyString(),
                any(PersistableBundle.class), runnableCaptor.capture());

        runnableCaptor.getValue().run();
        processAllMessages();

        // Broadcast should be sent for backwards compatibility.
        verify(mContext).sendBroadcastAsUser(any(Intent.class), any(UserHandle.class));
        // But callback should not be sent.
        verify(mTelephonyRegistryManager, never()).notifyCarrierConfigChanged(
                anyInt(), anyInt(), anyInt(), anyInt());
    }

    @Test
    public void testLogCarrierServiceCarrierConfigOverrides() throws Exception {
        String carrierPackageName = "com.test.carrier";
        int carrierUid = 12345;
        String cert = "1234567890ABCDEF";
        String overridePackageName = "com.test.override";
        int testSpecificCarrierId = 123;
        int overrideUid = 54321;
        doReturn(testSpecificCarrierId).when(mPhone).getSpecificCarrierId();
        doReturn(carrierPackageName).when(mTelephonyManager)
                .getCarrierServicePackageNameForLogicalSlot(anyInt());
        doReturn(carrierUid).when(mPackageManager).getPackageUid(
                eq(carrierPackageName), anyInt());
        doReturn(overrideUid).when(mPackageManager).getPackageUid(
                eq(overridePackageName), anyInt());
        doReturn(overrideUid).when(mPackageManager).getPackageUidAsUser(
                eq(overridePackageName), anyInt());

        // Prepare config with access rules
        PersistableBundle config = new PersistableBundle();
        config.putStringArray(CarrierConfigManager.KEY_CARRIER_CERTIFICATE_STRING_ARRAY,
                new String[] { cert + ":" + overridePackageName });

        mCarrierConfigLoader.logCarrierServiceCarrierConfigOverrides(DEFAULT_PHONE_ID, config);

        assertThat(mCapturedCarrierId).isEqualTo(testSpecificCarrierId);
        assertThat(mCapturedCarrierServiceUid).isEqualTo(carrierUid);
        assertThat(mCapturedPackageUids).asList().containsExactly(overrideUid);
    }

    @Test
    public void testOverrideConfig_persistent_sdkSandboxUid_securityException() {
        mFakePermissionEnforcer.grant(android.Manifest.permission.MODIFY_PHONE_STATE);
        mFakeCallingUid = 25000; // Some UID in SDK Sandbox range
        mFakeIsSdkSandboxUid = true;

        assertThrows(SecurityException.class,
                () -> mCarrierConfigLoader.overrideConfig(DEFAULT_SUB_ID, new PersistableBundle(),
                        true/*persistent*/));
    }

    @Test
    public void testOverrideConfig_persistent_nonSystemApp_fails() throws Exception {
        mFakePermissionEnforcer.grant(android.Manifest.permission.MODIFY_PHONE_STATE);

        int nonSystemUid = 12345;
        mFakeCallingUid = nonSystemUid;
        String pkgName = "com.thirdparty.app";

        doReturn(new String[]{pkgName}).when(mPackageManager).getPackagesForUid(eq(nonSystemUid));
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.flags = 0; // Not a system app
        doReturn(appInfo).when(mPackageManager).getApplicationInfo(eq(pkgName), anyInt());
        assertThrows(SecurityException.class, () -> mCarrierConfigLoader
                .overrideConfig(DEFAULT_SUB_ID, getTestConfig(), true /*persistent*/));
    }

    @Test
    public void testOverrideConfig_sharedUid_systemApp_succeeds() throws Exception {
        if (!SubscriptionManager.isValidPhoneId(SubscriptionManager.getPhoneId(DEFAULT_SUB_ID))) {
            return;
        }
        mFakePermissionEnforcer.grant(android.Manifest.permission.MODIFY_PHONE_STATE);

        int sharedUid = 12345;
        mFakeCallingUid = sharedUid;
        String thirdPartyPkg = "com.thirdparty.app";
        String systemPkg = "com.system.app";

        doReturn(new String[]{thirdPartyPkg, systemPkg}).when(mPackageManager)
                .getPackagesForUid(eq(sharedUid));

        // First package throws NameNotFoundException
        doThrow(new PackageManager.NameNotFoundException()).when(mPackageManager)
                .getApplicationInfo(eq(thirdPartyPkg), anyInt());

        // Second package is a system app
        ApplicationInfo systemAppInfo = new ApplicationInfo();
        systemAppInfo.flags = ApplicationInfo.FLAG_SYSTEM;
        doReturn(systemAppInfo).when(mPackageManager)
                .getApplicationInfo(eq(systemPkg), anyInt());

        // Assert that no SecurityException is thrown (the method should execute successfully)
        mCarrierConfigLoader.overrideConfig(DEFAULT_SUB_ID, getTestConfig(), true /*persistent*/);
    }
}
