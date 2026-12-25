package com.halo.companion.island

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.os.Build

/** Fires another app's intent, saying it may open a screen because the user asked. */
fun send(context: Context, intent: PendingIntent) {
    val options = ActivityOptions.makeBasic()
    if (Build.VERSION.SDK_INT >= 34) {
        options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
    }
    runCatching { intent.send(context, 0, null, null, null, null, options.toBundle()) }
}
