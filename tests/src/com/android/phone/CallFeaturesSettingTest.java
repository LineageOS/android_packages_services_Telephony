/*
 * Copyright (C) 2018 The Android Open Source Project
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

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.PackageManager;

import androidx.test.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.FlakyTest;
import androidx.test.rule.ActivityTestRule;

import com.android.internal.telephony.IccCard;
import com.android.internal.telephony.Phone;
import com.android.internal.telephony.PhoneConstants;

import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Ignore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.lang.reflect.Field;

@RunWith(AndroidJUnit4.class)
public class CallFeaturesSettingTest {
    @Mock
    Phone mMockPhone;
    @Mock
    IccCard mMockIccCard;
    @Rule
    public ActivityTestRule<CallFeaturesSetting> mRule =
            new ActivityTestRule<>(CallFeaturesSetting.class, false, true);
    private CallFeaturesSetting mActivity;

    @BeforeClass
    public static void checkFeatureSupport() {
        Context context = InstrumentationRegistry.getInstrumentation().getContext();
        PackageManager pm = context.getPackageManager();
        boolean hasTelephonyCalling = pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_CALLING);
        boolean hasAutomotive = pm.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE);
        // If FEATURE_TELEPHONY_CALLING is NOT available, skip all tests in this class
        assumeTrue("Test class skipped: FEATURE_TELEPHONY_CALLING is not supported on this device.",
                hasTelephonyCalling);

        // If FEATURE_AUTOMOTIVE, skip all these tests.
        assumeFalse("Test class skipped; FEATURE_AUTOMOTIVE is set so no Telephony UI",
                hasAutomotive);
    }

    @Before
    public void setUp() throws Throwable {
        Context targetContext = InstrumentationRegistry.getTargetContext();
        MockitoAnnotations.initMocks(this);
        mActivity = mRule.getActivity();
        doReturn(targetContext).when(mMockPhone).getContext();
        keepScreenOn(mRule, mActivity);
    }

    @Ignore
    @FlakyTest
    @Test
    public void onResume_fdnIsAvailable_shouldShowFdnMenu() throws NoSuchFieldException,
            IllegalAccessException {
        when(mMockPhone.getPhoneType()).thenReturn(PhoneConstants.PHONE_TYPE_GSM);
        when(mMockPhone.getIccCard()).thenReturn(mMockIccCard);
        when(mMockIccCard.getIccFdnAvailable()).thenReturn(true);
        getField("mPhone").set(mActivity, mMockPhone);

        mActivity.runOnUiThread(() -> mActivity.onResume());

        // Check the FDN menu is displayed.
        onView(withText(R.string.fdn)).check(matches(isDisplayed()));
    }

    @Ignore
    @FlakyTest
    @Test
    public void onResume_iccCardIsNull_shouldNotShowFdnMenu() throws NoSuchFieldException,
            IllegalAccessException {
        when(mMockPhone.getPhoneType()).thenReturn(PhoneConstants.PHONE_TYPE_GSM);
        when(mMockPhone.getIccCard()).thenReturn(null);
        getField("mPhone").set(mActivity, mMockPhone);

        mActivity.runOnUiThread(() -> mActivity.onResume());

        // Check the FDN menu is not displayed.
        onView(withText(R.string.fdn)).check(doesNotExist());
    }

    @Ignore
    @FlakyTest
    @Test
    public void onResume_fdnIsNotAvailable_shouldNotShowFdnMenu() throws NoSuchFieldException,
            IllegalAccessException {
        when(mMockPhone.getPhoneType()).thenReturn(PhoneConstants.PHONE_TYPE_GSM);
        when(mMockPhone.getIccCard()).thenReturn(mMockIccCard);
        when(mMockIccCard.getIccFdnAvailable()).thenReturn(false);
        getField("mPhone").set(mActivity, mMockPhone);

        mActivity.runOnUiThread(() -> mActivity.onResume());

        // Check the FDN menu is not displayed.
        onView(withText(R.string.fdn)).check(doesNotExist());
    }

    @Test
    public void testAirplaneMode_disablesVideoAndWifiCalling() throws Exception {
        mActivity.runOnUiThread(() -> {
            mActivity.handleAirplaneModeChange(true);
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        if (mActivity.getEnableVideoCallingPref() != null) {
            assertThat(mActivity.getEnableVideoCallingPref().isEnabled()).isFalse();
        }
        if (mActivity.getButtonWifiCallingPref() != null) {
            assertThat(mActivity.getButtonWifiCallingPref().isEnabled()).isFalse();
        }
    }

    private Field getField(String fieldName) throws NoSuchFieldException {
        Field field = mActivity.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        return field;
    }

    /**
     * Automatically wake up device to perform tests.
     */
    private static void keepScreenOn(ActivityTestRule activityTestRule,
            final CallFeaturesSetting activity) throws Throwable {
        activityTestRule.runOnUiThread(() -> {
            activity.setTurnScreenOn(true);
            activity.setShowWhenLocked(true);
            KeyguardManager keyguardManager =
                    activity.getSystemService(KeyguardManager.class);
            keyguardManager.requestDismissKeyguard(activity, null);
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }
}
