package cc.stkmn.kalplan.ui

import android.app.*
import android.appwidget.*
import android.content.*
import android.widget.RemoteViews
import android.os.Bundle
import androidx.work.*
import cc.stkmn.kalplan.MainActivity
import cc.stkmn.kalplan.R
import cc.stkmn.kalplan.domain.port.MailFolderRef
import java.time.*
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*

internal object Sync {
    private val lock=Mutex()
    private const val name="mail-poll"
    fun schedule(ctx:Context,s:Settings) {
        val wm=WorkManager.getInstance(ctx)
        val constraints=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        if(s.interval>=15) {
            wm.cancelUniqueWork("quick")
            wm.enqueueUniquePeriodicWork(name,ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<MailWorker>(s.interval.toLong(),TimeUnit.MINUTES)
                    .setConstraints(constraints).build())
        } else {
            wm.cancelUniqueWork(name)
            if(s.interval>=5) quick(ctx,s) else wm.cancelUniqueWork("quick")
        }
    }
    fun quick(ctx:Context,s:Settings) {
        if(s.interval !in 5..14) return
        WorkManager.getInstance(ctx).enqueueUniqueWork("quick",ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<MailWorker>().setInitialDelay(s.interval.toLong(),TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }
    suspend fun run(ctx:Context,manual:Boolean):Int=withContext(Dispatchers.IO) {
        if(!lock.tryLock()) return@withContext 0
        try {
            val initial=Vault.read(ctx)
            if(!manual && (initial.settings.interval==0 || !permitted(initial.settings,LocalDate.now()))) return@withContext 0
            var errors=0
            val incoming=mutableListOf<Letter>()
            val known=(initial.seen+initial.letters.map { it.id }).toMutableSet()
            for(a in initial.accounts) for(f in a.folders.split(';').map { it.trim() }.distinct()) {
                try {
                    val mail=a.reader(ctx)
                    val folder=MailFolderRef(a.id,f)
                    if(incoming.size>=60) break
                    val list=mail.listNewMessages(folder,null,30).sortedByDescending { it.receivedAt }
                    val missing=list.filterNot { it.stableId in known }.take(60-incoming.size)
                    val loaded=mail.batch(folder,missing)
                    errors+=missing.size-loaded.size
                    for(message in loaded) {
                        ensureActive()
                        try {
                            incoming+=message.letter(a.id,f)
                            known+=message.envelope.stableId
                        } catch(_:Exception){ errors++ }
                    }
                } catch(e:CancellationException){ throw e } catch(_:Exception){ errors++ }
            }
            val now=System.currentTimeMillis()
            val updated=Vault.edit(ctx) { b ->
                val fresh=incoming.filter { l -> b.accounts.any { it.id==l.account } && l.id !in b.seen }
                val keep=b.letters.filter { it.state !in setOf("sent","test","simulated","done") ||
                    it.reserved.isNotBlank() || now-it.received<b.settings.retention*86400000L }
                val added=fresh.take((300-keep.size).coerceAtLeast(0))
                if(added.size<fresh.size) errors++
                b.copy(letters=(added+keep).distinctBy { it.id },last=now,errors=errors,
                    seen=(added.map { it.id }+b.seen).distinct().take(5000))
            }
            if(updated.settings.notifications) incoming.filter { it in updated.letters }.take(5).forEach {
                notifyRequest(ctx,it)
            }
            Panel.refresh(ctx,updated)
            errors
        } finally { lock.unlock() }
    }
}
class MailWorker(ctx:Context,params:WorkerParameters):CoroutineWorker(ctx,params) {
    override suspend fun doWork():Result {
        return try {
            val errors=Sync.run(applicationContext,false)
            if(errors>0 && runAttemptCount<3) Result.retry() else {
                Sync.quick(applicationContext,Vault.read(applicationContext).settings)
                Result.success()
            }
        } catch(e:CancellationException){ throw e } catch(_:Exception){ Result.retry() }
    }
}
internal fun ticket(ctx:Context,l:Letter,action:String):PendingIntent {
    val intent=Intent(ctx,MainActivity::class.java).apply {
        flags=Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra("focus",l.id)
        putExtra("decision",action)
        this.action="kalplan."+l.id.hashCode()+action
    }
    return PendingIntent.getActivity(ctx,0,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}
private fun notifyRequest(ctx:Context,l:Letter) {
    if(android.os.Build.VERSION.SDK_INT>=33 && ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0) return
    val manager=ctx.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel("requests","KalPlan",NotificationManager.IMPORTANCE_DEFAULT))
    val msg=Notification.Builder(ctx,"requests").setSmallIcon(R.drawable.ic_inbox)
        .setContentTitle("KalPlan").setContentText(ctx.getString(R.string.new_request))
        .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true)
        .setContentIntent(ticket(ctx,l,""))
        .addAction(0,ctx.getString(R.string.accept_slot),ticket(ctx,l,"yes"))
        .addAction(0,ctx.getString(R.string.decline_slot),ticket(ctx,l,"no")).build()
    manager.notify(l.id.hashCode(),msg)
}
class Panel:AppWidgetProvider() {
    override fun onUpdate(ctx:Context,manager:AppWidgetManager,ids:IntArray) {
        val pending=goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { refresh(ctx,Vault.read(ctx)) } finally { pending.finish() }
        }
    }
    override fun onAppWidgetOptionsChanged(ctx:Context,m:AppWidgetManager,id:Int,opts:Bundle) {
        onUpdate(ctx,m,intArrayOf(id))
    }
    companion object {
        internal fun refresh(ctx:Context,b:Book) {
            val m=AppWidgetManager.getInstance(ctx)
            for(id in m.getAppWidgetIds(ComponentName(ctx,Panel::class.java))) {
                val view=RemoteViews(ctx.packageName,R.layout.panel)
                val count=if(m.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)<160) 1 else 12
                val open=b.letters.filter { it.state.isBlank() }
                view.setTextViewText(R.id.refresh,"KalPlan · "+open.size+"   ↻")
                view.setOnClickPendingIntent(R.id.refresh,PendingIntent.getBroadcast(ctx,1,
                    Intent(ctx,Refresh::class.java),PendingIntent.FLAG_IMMUTABLE))
                view.removeAllViews(R.id.rows)
                open.take(count).forEachIndexed { index,l ->
                    val row=RemoteViews(ctx.packageName,R.layout.request_row)
                    row.setTextViewText(R.id.openItem,ctx.getString(R.string.new_request)+" "+(index+1))
                    row.setOnClickPendingIntent(R.id.openItem,ticket(ctx,l,""))
                    row.setOnClickPendingIntent(R.id.acceptItem,ticket(ctx,l,"yes"))
                    row.setOnClickPendingIntent(R.id.rejectItem,ticket(ctx,l,"no"))
                    view.addView(R.id.rows,row)
                }
                m.updateAppWidget(id,view)
            }
        }
    }
}
class Refresh:BroadcastReceiver() {
    override fun onReceive(ctx:Context,intent:Intent) {
        WorkManager.getInstance(ctx).enqueueUniqueWork("manual",ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ManualWorker>().build())
    }
}
class ManualWorker(ctx:Context,p:WorkerParameters):CoroutineWorker(ctx,p) {
    override suspend fun doWork():Result {
        Sync.run(applicationContext,true)
        return Result.success()
    }
}
