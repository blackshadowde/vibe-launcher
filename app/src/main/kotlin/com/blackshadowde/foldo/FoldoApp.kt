// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.blackshadowde.foldo.engine.Engine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class FoldoApp : Application() {
    val scope: CoroutineScope = MainScope()
    val state: AppState by lazy { AppState(this, scope) }

    override fun onCreate() {
        super.onCreate()
        Engine.start(cacheDir)
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(WorkService.CHANNEL, "Copying and packing", NotificationManager.IMPORTANCE_LOW))
        // Also when the system only starts the receiver again.
        state.nearby.prepare()
        // Files that were opened out of archives.
        scope.launch(Dispatchers.IO) { cacheDir.resolve("opened").deleteRecursively() }
    }
}

/** Keeps the app alive while something is copied, and says so. */
class WorkService : Service() {
    private val scope = MainScope()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        val work = (application as FoldoApp).state.work
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        runCatching { ServiceCompat.startForeground(this, 1, notice(work.shown), type) }
        scope.launch {
            val shade = getSystemService(NotificationManager::class.java)
            while (isActive) {
                delay(700)
                val task = work.shown ?: break
                shade.notify(1, notice(task))
            }
            ServiceCompat.stopForeground(this@WorkService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notice(task: Task?) =
        NotificationCompat
            .Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.notice)
            .setContentTitle(if (task == null) "Foldo" else "${task.doing.now} ${task.what}")
            .setProgress(100, ((task?.part ?: 0f) * 100).toInt(), task?.part == null)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true)
            .setSilent(true)
            .build()

    // Android 15 ends this kind of service after six hours.
    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) = stopSelf()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "work"
    }
}
