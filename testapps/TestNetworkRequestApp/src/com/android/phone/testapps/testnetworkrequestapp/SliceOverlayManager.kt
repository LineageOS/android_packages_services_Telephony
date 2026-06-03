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

package com.android.phone.testapps.testnetworkrequestapp

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.util.Log

class SliceOverlayManager(private val context: Context) {
    private val TAG = "SliceOverlayManager"
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var overlayView: View? = null
    private var params: WindowManager.LayoutParams? = null

    // UI References
    private var tvIface: TextView? = null
    private var tvTotalData: TextView? = null
    private var tvStats: TextView? = null
    private var appListLayout: LinearLayout? = null
    private var contentContainer: LinearLayout? = null

    fun show(iface: String, sliceType: String) {
        if (overlayView != null) {
            Log.d(TAG, "Overlay already showing, updating text: $sliceType")
            tvIface?.text = "Slice: $iface ($sliceType)"
            return
        }

        Log.d(TAG, "Showing overlay for iface: $iface, type: $sliceType")

        // Create root container
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 16)
            // Gray semi-transparent background with rounded corners
            background = GradientDrawable().apply {
                setColor(Color.argb(220, 30, 30, 30))
                cornerRadius = 24f
                setStroke(2, Color.DKGRAY)
            }
        }

        // Header: Title + Minimize
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        tvIface = TextView(context).apply {
            text = "Slice: $iface ($sliceType)"
            setTextColor(Color.GREEN)
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(tvIface)

        val btnMinimize = Button(context).apply {
            text = "-"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(80, 80)
            setOnClickListener {
                val container = contentContainer ?: return@setOnClickListener
                if (container.visibility == View.VISIBLE) {
                    container.visibility = View.GONE
                    text = "+"
                } else {
                    container.visibility = View.VISIBLE
                    text = "-"
                }
            }
        }
        header.addView(btnMinimize)

        val btnClose = Button(context).apply {
            text = "X"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(80, 80)
            setOnClickListener {
                hide()
            }
        }
        header.addView(btnClose)
        root.addView(header)

        // Content Container (collapsible)
        contentContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Stats
        tvTotalData = TextView(context).apply {
            text = "Total: 0 B"
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, 8, 0, 0)
        }
        contentContainer?.addView(tvTotalData)

        tvStats = TextView(context).apply {
            text = "Rx: 0 B | Tx: 0 B"
            setTextColor(Color.LTGRAY)
            textSize = 12f
            setPadding(0, 2, 0, 8)
        }
        contentContainer?.addView(tvStats)

        // Scrollable App List
        val scrollView = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                300 // Fixed height for app list to keep overlay compact
            )
        }

        appListLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        scrollView.addView(appListLayout)
        contentContainer?.addView(scrollView)

        root.addView(contentContainer)

        overlayView = root

        // Window layout parameters
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, // Full width, but we can set margins
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = 100 // Offset from top
            // Limit width to look like a card
            width = (context.resources.displayMetrics.widthPixels * 0.9).toInt()
        }

        // Implement simple drag-to-move
        root.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var initialTouchX = 0f
            private var initialTouchY = 0f

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                val p = params ?: return false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = p.x
                        initialY = p.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        p.x = initialX + (event.rawX - initialTouchX).toInt()
                        p.y = initialY + (event.rawY - initialTouchY).toInt()
                        windowManager.updateViewLayout(root, p)
                        return true
                    }
                }
                return false
            }
        })

        windowManager.addView(overlayView, params)
    }

    fun updateData(totalRx: Long, totalTx: Long, apps: List<AppUsage>) {
        if (overlayView == null) return

        tvTotalData?.text = "Total: ${formatBytes(totalRx + totalTx)}"
        tvStats?.text = "Rx: ${formatBytes(totalRx)} | Tx: ${formatBytes(totalTx)}"

        appListLayout?.removeAllViews()

        val sumAppBytes = apps.sumOf { it.rxBytes + it.txBytes }

        if (apps.isEmpty()) {
            val tvEmpty = TextView(context).apply {
                text = "No active app traffic detected yet."
                setTextColor(Color.GRAY)
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(0, 16, 0, 0)
            }
            appListLayout?.addView(tvEmpty)
            return
        }

        val grouped = apps.groupBy { it.sliceType }

        for ((category, appList) in grouped) {
            // Add Category Header Title
            val tvHeader = TextView(context).apply {
                text = "--- $category Slices ---"
                val color = when {
                    category.contains("Unified Comm") -> Color.GREEN
                    category.contains("Low Latency") -> Color.YELLOW
                    category.contains("High Bandwidth") -> Color.CYAN
                    category.contains("Enterprise") -> Color.MAGENTA
                    else -> Color.LTGRAY
                }
                setTextColor(color)
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(0, 12, 0, 4)
            }
            appListLayout?.addView(tvHeader)

            val sumGroupBytes = appList.sumOf { it.rxBytes + it.txBytes }

            for (app in appList) {
                val appBytes = app.rxBytes + app.txBytes
                val percentage = if (sumGroupBytes > 0) {
                    (appBytes.toFloat() / sumGroupBytes.toFloat())
                } else {
                    0f
                }

                val appRow = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, 4, 0, 4)
                }

                // Text Row
                val textRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                }

                val tvName = TextView(context).apply {
                    text = "${app.appName} (${app.uid})"
                    setTextColor(Color.WHITE)
                    textSize = 12f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f
                    )
                }
                textRow.addView(tvName)

                val tvUsage = TextView(context).apply {
                    text = "${formatBytes(appBytes)} (${(percentage * 100).toInt()}%)"
                    setTextColor(Color.WHITE)
                    textSize = 12f
                }
                textRow.addView(tvUsage)
                appRow.addView(textRow)

                // Progress Bar
                val progressBar = ProgressBar(
                    context,
                    null,
                    android.R.attr.progressBarStyleHorizontal
                ).apply {
                    max = 100
                    progress = (percentage * 100).toInt()
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        8
                    ).apply {
                        setMargins(0, 4, 0, 4)
                    }
                    val barColor = when {
                        category.contains("Unified Comm") -> Color.GREEN
                        category.contains("Low Latency") -> Color.YELLOW
                        category.contains("High Bandwidth") -> Color.CYAN
                        category.contains("Enterprise") -> Color.MAGENTA
                        else -> Color.GREEN // default fallback
                    }
                    progressDrawable?.setColorFilter(
                        barColor,
                        android.graphics.PorterDuff.Mode.SRC_IN
                    )
                }
                appRow.addView(progressBar)

                appListLayout?.addView(appRow)
            }
        }
    }

    fun hide() {
        if (overlayView != null) {
            Log.d(TAG, "Hiding overlay")
            windowManager.removeView(overlayView)
            overlayView = null
            params = null
        }
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val exp = (Math.log(bytes.toDouble()) / Math.log(1024.0)).toInt()
        val pre = "KMGTPE"[exp - 1]
        return String.format("%.1f %sB", bytes / Math.pow(1024.0, exp.toDouble()), pre)
    }
}
