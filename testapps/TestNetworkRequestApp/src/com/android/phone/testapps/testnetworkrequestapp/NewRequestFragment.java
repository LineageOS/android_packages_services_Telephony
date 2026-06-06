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

import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.RadioButton;
import android.widget.Spinner;
import android.widget.ArrayAdapter;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import java.util.ArrayList;
import java.util.List;

public class NewRequestFragment extends Fragment {
    private NetworkViewModel mViewModel;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_new_request, container, false);

        mViewModel = new ViewModelProvider(requireActivity()).get(NetworkViewModel.class);

        int[] rbIds = {
            R.id.rb_internet,
            R.id.rb_mms,
            R.id.rb_supl,
            R.id.rb_dun,
            R.id.rb_fota,
            R.id.rb_ims,
            R.id.rb_cbs,
            R.id.rb_rcs,
            R.id.rb_xcap,
            R.id.rb_eims,
            R.id.rb_mcx,
            R.id.rb_enterprise,
            R.id.rb_vsim,
            R.id.rb_bip,
            R.id.rb_prioritize_latency,
            R.id.rb_prioritize_bandwidth,
            R.id.rb_prioritize_unified_communications
        };

        List<RadioButton> radioButtons = new ArrayList<>();
        for (int id : rbIds) {
            RadioButton rb = view.findViewById(id);
            if (rb != null) {
                radioButtons.add(rb);
                rb.setOnClickListener(
                        v -> {
                            for (RadioButton other : radioButtons) {
                                if (other != rb) {
                                    other.setChecked(false);
                                }
                            }
                            updateEnterpriseSpinnerVisibility(view);
                        });
            }
        }

        // Initialize Spinner
        Spinner spEnterpriseId = view.findViewById(R.id.sp_enterprise_id);
        if (spEnterpriseId != null) {
            String[] items = {
                    "Default (ID 1)",
                    "Enterprise ID 2",
                    "Enterprise ID 3",
                    "Enterprise ID 4",
                    "Enterprise ID 5"
            };
            ArrayAdapter<String> adapter = new ArrayAdapter<>(
                    requireContext(), android.R.layout.simple_spinner_item, items);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spEnterpriseId.setAdapter(adapter);
        }
        updateEnterpriseSpinnerVisibility(view);

        CheckBox cbCellular = view.findViewById(R.id.cb_cellular);
        CheckBox cbWifi = view.findViewById(R.id.cb_wifi);
        CheckBox cbBluetooth = view.findViewById(R.id.cb_bluetooth);
        CheckBox cbEthernet = view.findViewById(R.id.cb_ethernet);
        CheckBox cbSatellite = view.findViewById(R.id.cb_satellite);

        Button btnRequest = view.findViewById(R.id.btn_request);

        btnRequest.setOnClickListener(
                v -> {
                    List<Integer> caps = new ArrayList<>();
                    int checkedId = -1;
                    for (RadioButton rb : radioButtons) {
                        if (rb.isChecked()) {
                            checkedId = rb.getId();
                            break;
                        }
                    }

                    if (checkedId == R.id.rb_internet) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_INTERNET);
                    } else if (checkedId == R.id.rb_mms) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_MMS);
                    } else if (checkedId == R.id.rb_supl) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_SUPL);
                    } else if (checkedId == R.id.rb_dun) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_DUN);
                    } else if (checkedId == R.id.rb_fota) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_FOTA);
                    } else if (checkedId == R.id.rb_ims) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_IMS);
                    } else if (checkedId == R.id.rb_cbs) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_CBS);
                    } else if (checkedId == R.id.rb_rcs) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_RCS);
                    } else if (checkedId == R.id.rb_xcap) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_XCAP);
                    } else if (checkedId == R.id.rb_eims) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_EIMS);
                    } else if (checkedId == R.id.rb_mcx) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_MCX);
                    } else if (checkedId == R.id.rb_enterprise) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_ENTERPRISE);
                    } else if (checkedId == R.id.rb_vsim) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_VSIM);
                    } else if (checkedId == R.id.rb_bip) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_BIP);
                    } else if (checkedId == R.id.rb_prioritize_latency) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_LATENCY);
                    } else if (checkedId == R.id.rb_prioritize_bandwidth) {
                        caps.add(NetworkCapabilities.NET_CAPABILITY_PRIORITIZE_BANDWIDTH);
                    } else if (checkedId == R.id.rb_prioritize_unified_communications) {
                        caps.add(
                                NetworkCapabilities
                                        .NET_CAPABILITY_PRIORITIZE_UNIFIED_COMMUNICATIONS);
                    }

                    List<Integer> trans = new ArrayList<>();
                    if (cbCellular.isChecked()) trans.add(NetworkCapabilities.TRANSPORT_CELLULAR);
                    if (cbWifi.isChecked()) trans.add(NetworkCapabilities.TRANSPORT_WIFI);
                    if (cbBluetooth.isChecked()) trans.add(NetworkCapabilities.TRANSPORT_BLUETOOTH);
                    if (cbEthernet.isChecked()) trans.add(NetworkCapabilities.TRANSPORT_ETHERNET);
                    if (cbSatellite.isChecked()) trans.add(NetworkCapabilities.TRANSPORT_SATELLITE);

                    int enterpriseId = -1;
                    if (checkedId == R.id.rb_enterprise && spEnterpriseId != null) {
                        enterpriseId = spEnterpriseId.getSelectedItemPosition() + 1;
                    }

                    mViewModel.createNewNetworkRequest(caps, trans, 10000, 1, enterpriseId);

                    // Auto-navigate back to Active Networks
                    if (getActivity() instanceof MainActivity) {
                        ((MainActivity) getActivity()).switchToActiveNetworks();
                    }
                });

        return view;
    }

    private void updateEnterpriseSpinnerVisibility(View rootView) {
        RadioButton rbEnterprise = rootView.findViewById(R.id.rb_enterprise);
        Spinner spEnterpriseId = rootView.findViewById(R.id.sp_enterprise_id);
        if (rbEnterprise != null && spEnterpriseId != null) {
            spEnterpriseId.setVisibility(rbEnterprise.isChecked() ? View.VISIBLE : View.GONE);
        }
    }
}
