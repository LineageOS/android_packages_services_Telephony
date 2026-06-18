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

package com.android.phone.security;

import static android.content.Intent.ACTION_MAIN_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED;
import static android.content.Intent.ACTION_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED;
import static android.telephony.TelephonyManager.SIM_PIN_ENROLLMENT_STATUS_PLATFORM_MANAGED;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.OutcomeReceiver;
import android.os.UserHandle;
import android.os.UserManager;
import android.security.Flags;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;

import androidx.annotation.NonNull;

import com.android.internal.os.BackgroundThread;
import com.android.telephony.Rlog;

import java.util.List;

/**
 * Receiver for Lockscreen removal / addition events. Upon detecting that the LSKF was removed
 * for the main user, unsubscribe all physical SIM cards from automatic PIN management.
 */
public class LockscreenRemovalReceiver extends BroadcastReceiver {
    private static final String TAG = "LskfTeleReceiver";

    private static class UnenrollmentOutcomeReceiver
            implements OutcomeReceiver<Void, TelephonyManager.SimAutoPinManagementException> {
        private final int mSubscriptionId;

        private UnenrollmentOutcomeReceiver(int subscriptionId) {
            this.mSubscriptionId = subscriptionId;
        }

        @Override
        public void onResult(Void result) {
            Rlog.i(TAG, "Unenrollment successful for subscription: " + mSubscriptionId);
        }

        @Override
        public void onError(@NonNull TelephonyManager.SimAutoPinManagementException error) {
            Rlog.i(
                    TAG,
                    "Unenrollment failed for subscription: "
                            + mSubscriptionId
                            + " with error: "
                            + error.getErrorCode());
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (!ACTION_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED.equals(action)
                && !ACTION_MAIN_USER_LOCKSCREEN_KNOWLEDGE_FACTOR_CHANGED.equals(action)) {
            return;
        }

        if (!Flags.autoSimPinManagement()) {
            return;
        }

        UserManager userManager = context.getSystemService(UserManager.class);
        UserHandle mainUser = userManager.getMainUser();
        if (mainUser == null) {
            return;
        }

        KeyguardManager keyguardManager = context.getSystemService(KeyguardManager.class);
        // If failing to get the KeyguardManager, assume the device is secure so that the SIM PIN
        // is not deleted.
        boolean isDeviceSecure = keyguardManager != null
                ? keyguardManager.isDeviceSecure(mainUser.getIdentifier()) : true;
        Rlog.i(TAG, "Main user ID " + mainUser.getIdentifier() + " is secure? " + isDeviceSecure);

        if (isDeviceSecure) {
            return;
        }

        Rlog.i(TAG, "Looking for auto-managed SIM PINs to remove.");

        BackgroundThread.getHandler().post(()
                -> unenrollSubscriptions(context.getApplicationContext()));
    }

    private void unenrollSubscriptions(Context context) {
        SubscriptionManager sm = context.getSystemService(SubscriptionManager.class);
        TelephonyManager tm = context.getSystemService(TelephonyManager.class);

        List<SubscriptionInfo> subscriptions = sm.getActiveSubscriptionInfoList();
        if (subscriptions == null) {
            return;
        }

        for (SubscriptionInfo subscriptionInfo : subscriptions) {
            int subId = subscriptionInfo.getSubscriptionId();
            TelephonyManager subTm = tm.createForSubscriptionId(subId);
            if (!subscriptionInfo.isEmbedded()
                    && subTm.getSimAutoPinManagementEnrollmentStatus()
                            == SIM_PIN_ENROLLMENT_STATUS_PLATFORM_MANAGED) {
                Rlog.i(TAG, "Unenrolling subscription " + subId + " from auto PIN management.");
                subTm.unenrollSimFromAutoPinManagement(
                        context.getMainExecutor(), new UnenrollmentOutcomeReceiver(subId));
            }
        }
    }
}
