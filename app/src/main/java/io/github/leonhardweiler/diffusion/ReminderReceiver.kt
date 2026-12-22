package io.github.leonhardweiler.diffusion

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch

/** The alarm, and everything that deletes or shifts it. Nobody else can send to it, as it is not exported. */
@SuppressLint("UnsafeProtectedBroadcastReceiver")
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()

        MyApp.appModule.appScope.launch {
            try {
                MyApp.appModule.reminders.update()
            } finally {
                pending.finish()
            }
        }
    }
}
