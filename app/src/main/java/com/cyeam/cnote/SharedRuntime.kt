package com.cyeam.cnote

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import com.cyeam.cnote.sdk.NativeCore
import com.cyeam.cnote.sdk.SecureVault
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Process-scoped native session. Android owns platform services; Rust owns notes and cloud state. */
class SharedRuntime(private val app:CNoteApp) {
    class EventBus {
        private val mutable=MutableSharedFlow<JSONObject>(extraBufferCapacity=128)
        val flow=mutable.asSharedFlow()
        suspend fun send(event:JSONObject)=mutable.emit(event)
        fun trySend(event:JSONObject)=mutable.tryEmit(event)
    }
    val events=EventBus()
    private val syncLock=Mutex()
    private val syncStatuses=Channel<JSONObject>(Channel.CONFLATED)
    private val reminderWaiters=ConcurrentHashMap<String,CompletableDeferred<JSONObject>>()
    private val vault by lazy { SecureVault(app) }
    private val ready=CompletableDeferred<Unit>()
    private val commands=Channel<String>(Channel.UNLIMITED)
    init {
        app.scope.launch {
            try {
                app.getSystemService(JobScheduler::class.java).cancel(26001)
                val prefs=app.getSharedPreferences("shared-migration",Context.MODE_PRIVATE)
                if(!prefs.getBoolean("oauth-v1",false)) {
                    if(vault.get("onedrive-oauth")==null)TokenVault(app).read()?.let { tokens->
                        vault.set("onedrive-oauth",JSONObject().put("access_token",tokens.access).put("refresh_token",tokens.refresh).put("expires_at",tokens.expires/1000).toString())
                    }
                    check(prefs.edit().putBoolean("oauth-v1",true).commit()) { app.getString(R.string.oauth_migration_failed) }
                }
                val directory=File(app.filesDir,"shared-core").apply { mkdirs() }
                NativeCore.open(File(directory,"notes.db").path,app.getDatabasePath("notes.db").path,File(app.filesDir,"shared-downloads").path,vault)
                ready.complete(Unit)
                launch { for(raw in commands)try { NativeCore.dispatch(raw) }catch(t:Exception) { events.send(JSONObject().put("type","error").put("message",AppStrings.localizeNativeError(t.message))) } }
                while(isActive) {
                    val batch=JSONArray(NativeCore.poll())
                    for(i in 0 until batch.length()) {
                        val event=batch.getJSONObject(i)
                        when(event.optString("type")) {
                            "analytics"->analytics(event.getJSONObject("data"))
                            "sync_status"->syncStatuses.send(event)
                            "reminder_triggered"->{
                                event.optJSONObject("item")?.let { ReminderNotifications.showTriggered(app,it) }
                                events.send(event)
                            }
                            "reminders"->{
                                val result=event.optJSONObject("result")
                                result?.optJSONObject("data")?.optJSONArray("items")?.let { items->
                                    ReminderScheduler.syncAlarms(app,parseReminderItems(items))
                                }
                                val reqId=result?.opt("request")?.toString()
                                val waiter=if(reqId!=null)reminderWaiters.remove(reqId) else null
                                if(waiter!=null&&result!=null)waiter.complete(result) else events.send(event)
                            }
                            else->events.send(event)
                        }
                    }
                    delay(50)
                }
            } catch(t:Throwable) {
                ready.completeExceptionally(t)
                events.send(JSONObject().put("type","error").put("message",app.getString(R.string.shared_core_start_failed,AppStrings.localizeNativeError(t.message))))
            }
        }
    }
    private fun analytics(data:JSONObject) {
        when(data.optString("event")) {
            "note_created"->app.analytics.noteCreated()
            "note_deleted"->app.analytics.noteDeleted()
            "cloud"->app.analytics.sync(data.optString("operation"),data.optString("outcome"),data.optLong("duration_ms"))
        }
    }
    fun post(raw:String) { commands.trySend(raw);if(raw.contains("\"change\""))scheduleSync() }
    private fun scheduleSync() {
        val scheduler=app.getSystemService(JobScheduler::class.java)
        scheduler.schedule(JobInfo.Builder(0x434e,ComponentName(app,SharedSyncService::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setMinimumLatency(2000).setBackoffCriteria(30_000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build())
    }
    suspend fun sync():Boolean=syncLock.withLock {
        ready.await();while(syncStatuses.tryReceive().isSuccess){};post("{\"type\":\"save\"}")
        withTimeoutOrNull(25_000) {
            while(true){post("{\"type\":\"sync_status\"}");val state=syncStatuses.receive();if(state.optBoolean("authenticated")&&!state.optBoolean("pending"))return@withTimeoutOrNull false;if(!state.optBoolean("authenticated")&&vault.get("onedrive-oauth")==null)return@withTimeoutOrNull false;delay(1000)}
            @Suppress("UNREACHABLE_CODE") true
        }?:true
    }
    suspend fun syncReminders():Boolean {
        ready.await()
        val syncResult=requestReminders("sync",20_000)
        if(syncResult?.optJSONObject("data")?.optJSONArray("items")!=null)return true
        val listResult=requestReminders("list",5_000)
        return listResult?.optJSONObject("data")?.optJSONArray("items")!=null
    }
    private suspend fun requestReminders(op:String,timeoutMs:Long):JSONObject? {
        val requestId="android-bg-${UUID.randomUUID()}"
        val waiter=CompletableDeferred<JSONObject>()
        reminderWaiters[requestId]=waiter
        return try {
            post(JSONObject().put("type","reminders").put("request",requestId).put("op",op).toString())
            withTimeoutOrNull(timeoutMs) { waiter.await() }
        } finally {
            reminderWaiters.remove(requestId)
        }
    }
}
