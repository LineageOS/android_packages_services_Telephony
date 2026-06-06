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

package com.android.phone.testapps.testnetworkrequestapp;

import android.app.AlertDialog;
import android.os.Bundle;
import android.telephony.SubscriptionInfo;
import android.telephony.TelephonyManager;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.tabs.TabLayout;

import java.util.List;

/** Main activity for the TestNetworkRequestApp. */
public class MainActivity extends AppCompatActivity {
    private NetworkViewModel mViewModel;
    private TelephonyManager mTm;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        mViewModel = new ViewModelProvider(this).get(NetworkViewModel.class);

        mTm = getSystemService(TelephonyManager.class);
        TabLayout tabLayout = findViewById(R.id.tab_layout);
        int phoneCount = mTm.getActiveModemCount();
        for (int i = 0; i < phoneCount; i++) {
            tabLayout.addTab(tabLayout.newTab().setText("PHONE " + i));
        }

        tabLayout.addOnTabSelectedListener(
                new com.google.android.material.tabs.TabLayout.OnTabSelectedListener() {
                    @Override
                    public void onTabSelected(com.google.android.material.tabs.TabLayout.Tab tab) {
                        mViewModel.selectPhone(tab.getPosition());
                        updateCarrierCard(tab.getPosition());
                    }

                    @Override
                    public void onTabUnselected(
                            com.google.android.material.tabs.TabLayout.Tab tab) {}

                    @Override
                    public void onTabReselected(
                            com.google.android.material.tabs.TabLayout.Tab tab) {}
                });

        mViewModel
                .getActiveSubscriptions()
                .observe(
                        this,
                        subs -> {
                            updateCarrierCard(tabLayout.getSelectedTabPosition());
                        });

        BottomNavigationView bottomNav = findViewById(R.id.bottom_navigation);
        bottomNav.setOnNavigationItemSelectedListener(
                item -> {
                    if (item.getItemId() == R.id.action_active_networks) {
                        loadFragment(new ActiveNetworksFragment());
                        return true;
                    } else if (item.getItemId() == R.id.action_new_request) {
                        loadFragment(new NewRequestFragment());
                        return true;
                    } else if (item.getItemId() == R.id.action_data_usage) {
                        loadFragment(new DataUsageFragment());
                        return true;
                    } else if (item.getItemId() == R.id.action_slice_monitor) {
                        loadFragment(new SliceMonitorFragment());
                        return true;
                    }
                    return false;
                });

        if (savedInstanceState == null) {
            loadFragment(new ActiveNetworksFragment());
        }
    }

    private void loadFragment(Fragment fragment) {
        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.fragment_container, fragment)
                .commit();
    }

    /** Switches to the active networks tab. */
    public void switchToActiveNetworks() {
        BottomNavigationView bottomNav = findViewById(R.id.bottom_navigation);
        bottomNav.setSelectedItemId(R.id.action_active_networks);
    }

    private void updateCarrierCard(int slotIndex) {
        TextView tvCarrierName = findViewById(R.id.tv_carrier_name);
        TextView tvStatusBadge = findViewById(R.id.tv_status_badge);
        TextView tvSubId = findViewById(R.id.tv_metadata_subid);
        TextView tvSlot = findViewById(R.id.tv_metadata_slot);
        TextView tvType = findViewById(R.id.tv_metadata_type);

        List<SubscriptionInfo> subs = mViewModel.getActiveSubscriptions().getValue();
        SubscriptionInfo activeSub = null;
        if (subs != null) {
            for (SubscriptionInfo info : subs) {
                if (info.getSimSlotIndex() == slotIndex) {
                    activeSub = info;
                    break;
                }
            }
        }

        if (activeSub != null) {
            tvCarrierName.setText(activeSub.getDisplayName());
            tvSubId.setText(String.valueOf(activeSub.getSubscriptionId()));
            tvSlot.setText(String.valueOf(activeSub.getSimSlotIndex()));
            tvType.setText(activeSub.isEmbedded() ? "eSIM" : "Physical");

            int simState = mTm.getSimState(activeSub.getSimSlotIndex());
            if (simState == TelephonyManager.SIM_STATE_READY) {
                tvStatusBadge.setText("ACTIVE");
                tvStatusBadge.setBackgroundColor(getResources().getColor(R.color.badgeBackground));
                tvStatusBadge.setTextColor(getResources().getColor(R.color.badgeTextColor));
            } else {
                tvStatusBadge.setText("INACTIVE");
                tvStatusBadge.setBackgroundColor(android.graphics.Color.GRAY);
                tvStatusBadge.setTextColor(android.graphics.Color.WHITE);
            }
        } else {
            tvCarrierName.setText("No SIM");
            tvSubId.setText("N/A");
            tvSlot.setText(String.valueOf(slotIndex));
            tvType.setText("N/A");
            tvStatusBadge.setText("EMPTY");
            tvStatusBadge.setBackgroundColor(android.graphics.Color.GRAY);
            tvStatusBadge.setTextColor(android.graphics.Color.WHITE);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, "Slicing Info").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == 1) {
            mViewModel.fetchSlicingConfig();
            showSlicingInfo();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void showSlicingInfo() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Slicing & URSP Config");
        TextView tv = new TextView(this);
        tv.setPadding(32, 32, 32, 32);
        tv.setTextSize(12);

        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(tv);
        builder.setView(scrollView);

        mViewModel
                .getSlicingConfig()
                .observe(
                        this,
                        config -> {
                            if (config != null) {
                                tv.setText(config.toString());
                            }
                        });

        builder.setPositiveButton("Close", null);
        builder.show();
    }
}
