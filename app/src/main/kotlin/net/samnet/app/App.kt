package net.samnet.app

import android.app.Application
import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        I18n.lang = Store.settings.value.lang
        Engine.init(this)
        RefreshWorker.schedule(this)
        // the admin manifest is read at every start
        Thread { runCatching { Engine.refreshManifest() } }.start()
    }
}

/** Periodic refresh: admin manifest, subscriptions set to auto-update, then free configs collected and really tested. */
class RefreshWorker(ctx: Context, p: WorkerParameters) : Worker(ctx, p) {
    override fun doWork(): Result {
        runCatching { Engine.refreshManifest() }
        Store.subs.value.filter { it.autoUpdate }.forEach { runCatching { Engine.updateSub(it) } }
        runCatching { Engine.refreshFree() }
        runCatching { Engine.testProfiles(Store.profiles.value.filter { it.group.startsWith("sub:") || it.group.startsWith("admin:") }.map { it.id }.toSet()) }
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context, replace: Boolean = false) {
            val h = Store.settings.value.autoRefreshHours.toLong().coerceAtLeast(1)
            val req = PeriodicWorkRequestBuilder<RefreshWorker>(h, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("free-refresh", if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
