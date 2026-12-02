package com.hd.emojibattery.runtime

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import com.hd.emojibattery.R

/** Uses only platform views so recovery does not depend on normal app initialization. */
class CrashRecoveryActivity : Activity() {
    companion object {
        const val EXTRA_ERROR = "crash_error_details"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val spacing = (24 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(spacing, spacing, spacing, spacing)
            fitsSystemWindows = true
        }
        content.addView(TextView(this).apply {
            setText(R.string.crash_recovery_title)
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.BLACK)
        })
        content.addView(TextView(this).apply {
            setText(R.string.crash_recovery_message)
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.DKGRAY)
            setPadding(0, spacing, 0, spacing)
        })
        val details = intent.getStringExtra(EXTRA_ERROR)
        if (!details.isNullOrBlank()) {
            content.addView(ScrollView(this).apply {
                isFillViewport = true
                addView(TextView(this@CrashRecoveryActivity).apply {
                    text = details
                    textSize = 12f
                    typeface = android.graphics.Typeface.MONOSPACE
                    setTextColor(android.graphics.Color.DKGRAY)
                    setTextIsSelectable(true)
                    setPadding(spacing / 2, spacing / 2, spacing / 2, spacing / 2)
                })
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        content.addView(Button(this).apply {
            setText(R.string.crash_recovery_restart)
            setOnClickListener {
                val launch = packageManager.getLaunchIntentForPackage(packageName)
                if (launch != null) {
                    runCatching {
                        startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    }.onSuccess { finishAndRemoveTask() }
                }
            }
        })
        content.addView(Button(this).apply {
            setText(R.string.crash_recovery_close)
            setOnClickListener { finishAndRemoveTask() }
        })
        setContentView(content)
    }
}
