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

package com.android.phone.settings.fdn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;

import android.app.FragmentManager;
import android.content.Context;
import android.content.Intent;
import android.telephony.TelephonyManager;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.TelephonyTestBase;
import com.android.internal.telephony.HalVersion;
import com.android.internal.telephony.IccCard;
import com.android.internal.telephony.IccCardConstants;
import com.android.phone.R;
import com.android.phone.SubscriptionInfoHelper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.Mockito;

@RunWith(AndroidJUnit4.class)
public class FdnSettingTest extends TelephonyTestBase {

    @Mock
    private IccCard mIccCard;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();

        // Ensure default behavior
        FdnSetting.sPhoneReader = SubscriptionInfoHelper::getPhone;
        BaseFdnContactScreen.sPhoneReader = SubscriptionInfoHelper::getPhone;

        Mockito.doReturn(0).when(mPhone).getSubId();
        Mockito.doReturn(mIccCard).when(mPhone).getIccCard();
        Mockito.doReturn(new HalVersion(2, 1)).when(mPhone)
                .getHalVersion(Mockito.anyInt());
        Mockito.doReturn(true).when(mIccCard).hasIccCard();
        Mockito.doReturn(IccCardConstants.State.READY).when(mIccCard).getState();
        Mockito.doReturn(false).when(mIccCard).getIccFdnEnabled();
        Mockito.doReturn(false).when(mIccCard).getIccPin2Blocked();
        Mockito.doReturn(false).when(mIccCard).getIccPuk2Blocked();
    }

    @After
    @Override
    public void tearDown() throws Exception {
        FdnSetting.sPhoneReader = SubscriptionInfoHelper::getPhone;
        BaseFdnContactScreen.sPhoneReader = SubscriptionInfoHelper::getPhone;
        super.tearDown();
    }

    @Test
    public void testOnCreate_phoneNotReady_finishesActivity() {
        FdnSetting.sPhoneReader = (h) -> { throw new IllegalStateException(); };
        try (ActivityScenario<FdnSetting> scenario = ActivityScenario.launch(FdnSetting.class)) {
            assertEquals(androidx.lifecycle.Lifecycle.State.DESTROYED, scenario.getState());
        }
    }

    @Test
    public void testDeleteFdnContactScreen_onCreate_phoneNotReady_finishesActivity() {
        BaseFdnContactScreen.sPhoneReader = (h) -> { throw new IllegalStateException(); };
        Context context = ApplicationProvider.getApplicationContext();
        Intent intent = new Intent(context, DeleteFdnContactScreen.class);
        intent.putExtra("number", "12345");
        try (ActivityScenario<DeleteFdnContactScreen> scenario =
                     ActivityScenario.launch(intent)) {
            assertEquals(androidx.lifecycle.Lifecycle.State.DESTROYED, scenario.getState());
        }
    }

    @Test
    public void testEditFdnContactScreen_onCreate_phoneNotReady_finishesActivity() {
        BaseFdnContactScreen.sPhoneReader = (h) -> { throw new IllegalStateException(); };
        try (ActivityScenario<EditFdnContactScreen> scenario =
                     ActivityScenario.launch(EditFdnContactScreen.class)) {
            assertEquals(androidx.lifecycle.Lifecycle.State.DESTROYED, scenario.getState());
        }
    }

    @Test
    public void testShowFdnErrorDialog_isFinishing_doesNotAddFragment() throws Exception {
        try (ActivityScenario<FdnSetting> scenario = ActivityScenario.launch(FdnSetting.class)) {
            scenario.onActivity(activity -> {
                activity.finish();
                activity.showFdnErrorDialog(
                        FdnErrorDialogFragment.DIALOG_ID_INCORRECT_PIN2_ENTRY,
                        R.string.badPin2, 3);
                FragmentManager fm = activity.getFragmentManager();
                FdnErrorDialogFragment fragment = (FdnErrorDialogFragment) fm
                        .findFragmentByTag(FdnErrorDialogFragment.TAG_PIN2_LOCKED_DIALOG);
                assertNull("Fragment should not be added when activity is finishing", fragment);
            });
        }
    }

    @Test
    public void testShowFdnErrorDialog_replacesExistingFragment() throws Exception {
        try (ActivityScenario<FdnSetting> scenario = ActivityScenario.launch(FdnSetting.class)) {
            scenario.onActivity(activity -> {
                try {
                    FragmentManager fm = activity.getFragmentManager();

                    // Show first dialog
                    activity.showFdnErrorDialog(
                            FdnErrorDialogFragment.DIALOG_ID_INCORRECT_PIN2_ENTRY,
                            R.string.badPin2, 3);
                    fm.executePendingTransactions();
                    FdnErrorDialogFragment firstFragment = (FdnErrorDialogFragment) fm
                            .findFragmentByTag(FdnErrorDialogFragment.TAG_PIN2_LOCKED_DIALOG);
                    assertNotNull("First fragment should be shown", firstFragment);
                    assertEquals(3, firstFragment.getArguments().getInt(
                            FdnErrorDialogFragment.KEY_ATTEMPTS_REMAINING));

                    // Show second dialog with different attempts
                    activity.showFdnErrorDialog(
                            FdnErrorDialogFragment.DIALOG_ID_INCORRECT_PIN2_ENTRY,
                            R.string.badPin2, 2);
                    fm.executePendingTransactions();
                    FdnErrorDialogFragment secondFragment = (FdnErrorDialogFragment) fm
                            .findFragmentByTag(FdnErrorDialogFragment.TAG_PIN2_LOCKED_DIALOG);

                    assertNotNull("Second fragment should be shown", secondFragment);

                    assertNotSame("Fragment instance should be different", firstFragment,
                            secondFragment);
                    assertEquals("Attempts remaining should be updated", 2,
                            secondFragment.getArguments().getInt(
                                    FdnErrorDialogFragment.KEY_ATTEMPTS_REMAINING));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }

    @Test
    public void testBaseFdnContactScreen_showFdnErrorDialog_replacesExistingFragment() {
        Context context = ApplicationProvider.getApplicationContext();
        Intent intent = new Intent(context, DeleteFdnContactScreen.class);
        intent.putExtra("number", "12345");
        // Use DeleteFdnContactScreen as a concrete activity that extends BaseFdnContactScreen
        try (ActivityScenario<DeleteFdnContactScreen> scenario =
                     ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                try {
                    FragmentManager fm = activity.getFragmentManager();

                    // Show first dialog
                    activity.showFdnErrorDialog(
                            FdnErrorDialogFragment.DIALOG_ID_PIN2_ALREADY_BLOCKED);
                    fm.executePendingTransactions();
                    FdnErrorDialogFragment firstFragment = (FdnErrorDialogFragment) fm
                            .findFragmentByTag(FdnErrorDialogFragment.TAG_PIN2_LOCKED_DIALOG);
                    assertNotNull("First fragment should be shown", firstFragment);

                    // Show second dialog
                    activity.showFdnErrorDialog(
                            FdnErrorDialogFragment.DIALOG_ID_PUK2_REQUESTED_ON_PIN_ENTRY);
                    fm.executePendingTransactions();
                    FdnErrorDialogFragment secondFragment = (FdnErrorDialogFragment) fm
                            .findFragmentByTag(FdnErrorDialogFragment.TAG_PIN2_LOCKED_DIALOG);

                    assertNotNull("Second fragment should be shown", secondFragment);
                    assertNotSame("Fragment instance should be different", firstFragment,
                            secondFragment);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }
}
