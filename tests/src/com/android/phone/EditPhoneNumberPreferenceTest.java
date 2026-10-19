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

package com.android.phone;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.Collections;

@RunWith(AndroidJUnit4.class)
public class EditPhoneNumberPreferenceTest {

    private static final int TEST_PREF_ID = 7;

    private PackageManager mMockPm;
    private Context mBaseContext;
    private Context mWrappedContext;

    @Before
    public void setUp() {
        mMockPm = Mockito.mock(PackageManager.class);
        mBaseContext = ApplicationProvider.getApplicationContext();
        mWrappedContext = new ContextWrapper(mBaseContext) {
            @Override
            public PackageManager getPackageManager() {
                return mMockPm;
            }
        };
    }

    @Test
    public void testContactPickButton_systemPickerInstalled_launchesSystemContactPicker() {
        ResolveInfo invalidEntry = new ResolveInfo();
        ResolveInfo systemPicker = new ResolveInfo();
        systemPicker.activityInfo = new ActivityInfo();
        systemPicker.activityInfo.packageName = "com.android.contacts";
        Mockito.doReturn(Arrays.asList(invalidEntry, systemPicker))
                .when(mMockPm)
                .queryIntentActivities(
                        Mockito.any(Intent.class), Mockito.eq(PackageManager.MATCH_SYSTEM_ONLY));

        EditPhoneNumberPreference preference = new EditPhoneNumberPreference(mWrappedContext);
        Activity mockActivity = Mockito.mock(Activity.class);
        preference.setParentActivity(mockActivity, TEST_PREF_ID);

        View dialogView = LayoutInflater.from(mBaseContext)
                .inflate(R.layout.pref_dialog_editphonenumber, null);
        ImageButton pickButton = dialogView.findViewById(R.id.select_contact);
        pickButton.setVisibility(View.GONE);
        preference.onBindDialogView(dialogView);
        assertEquals(View.VISIBLE, pickButton.getVisibility());

        pickButton.performClick();
        Mockito.verify(mockActivity).startActivityForResult(
                Mockito.argThat(i -> "com.android.contacts".equals(i.getPackage())),
                Mockito.eq(TEST_PREF_ID));
    }

    @Test
    public void testContactPickButton_noSystemPickerInstalled_hidesButtonAndDoesNotLaunch() {
        Mockito.doReturn(Collections.emptyList())
                .when(mMockPm)
                .queryIntentActivities(
                        Mockito.any(Intent.class), Mockito.eq(PackageManager.MATCH_SYSTEM_ONLY));

        EditPhoneNumberPreference preference = new EditPhoneNumberPreference(mWrappedContext);
        Activity mockActivity = Mockito.mock(Activity.class);
        preference.setParentActivity(mockActivity, TEST_PREF_ID);

        View dialogView = LayoutInflater.from(mBaseContext)
                .inflate(R.layout.pref_dialog_editphonenumber, null);
        ImageButton pickButton = dialogView.findViewById(R.id.select_contact);
        preference.onBindDialogView(dialogView);
        assertEquals(View.GONE, pickButton.getVisibility());

        pickButton.performClick();
        Mockito.verify(mockActivity, Mockito.never()).startActivityForResult(
                Mockito.any(Intent.class), Mockito.anyInt());
    }
}
