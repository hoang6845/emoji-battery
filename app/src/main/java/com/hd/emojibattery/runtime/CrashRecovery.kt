package com.hd.emojibattery.runtime

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.Process
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/** Shows recovery outside the damaged process, then preserves Firebase's fatal handler. */
object CrashRecovery {
    fun install(application: Application) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        val handling = AtomicBoolean(false)
        var foreground = WeakReference<Activity>(null)
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                foreground = WeakReference(activity)
            }

            override fun onActivityPaused(activity: Activity) {
                if (foreground.get() === activity) foreground.clear()
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (handling.compareAndSet(false, true)) {
                // Background crashes must not interrupt the user with a new screen.
                val activity = foreground.get()
                if (activity != null) {
                    runCatching {
                        activity.startActivity(Intent(activity, CrashRecoveryActivity::class.java).apply {
                            putExtra(CrashRecoveryActivity.EXTRA_ERROR, buildString {
                                append("Thread: ")
                                append(thread.name)
                                append("\n\n")
                                append(android.util.Log.getStackTraceString(error))
                            }.take(24_000))
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        })
                    }
                }
            }
            try {
                previous?.uncaughtException(thread, error)
            } finally {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
        }
    }
}
