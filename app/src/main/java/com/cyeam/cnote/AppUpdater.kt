package com.cyeam.cnote

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import java.io.File
import java.security.MessageDigest

enum class UpdateStage { IDLE,CHECKING,DOWNLOADING,READY,FAILED }
data class UpdateState(val stage:UpdateStage=UpdateStage.IDLE,val version:String="",val notes:String="",val progress:Int=0,val message:String="",val id:Long = -1)

/** One application-owned monitor. All network, package parsing and file work stay off the UI thread. */
class AppUpdater(private val context:Context,private val scope:CoroutineScope,private val checkLatest:()->AppUpdate?={AppUpdateClient().check()}) {
    private val downloads=context.getSystemService(DownloadManager::class.java)
    private val prefs=context.getSharedPreferences("app_updates",Context.MODE_PRIVATE)
    private val lock=Mutex()
    private val mutable=MutableStateFlow(UpdateState())
    val state=mutable.asStateFlow()
    private var lastCheck=0L
    private val apk get()=File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),"updates/cnote-update.apk")
    fun checkForUpdate(manual:Boolean=false) {
        scope.launch {
            if(!lock.tryLock())return@launch
            try {
                val now=System.currentTimeMillis()
                if(!manual&&now-lastCheck<6*60*60*1000&&prefs.getLong("id",-1)<0)return@launch
                lastCheck=now
                var id=prefs.getLong("id",-1)
                if(id>=0&&prefs.getLong("versionCode",0)<=BuildConfig.VERSION_CODE){clear();id = -1}
                if(id<0||mutable.value.stage==UpdateStage.FAILED) {
                    clear();mutable.value=UpdateState(UpdateStage.CHECKING,message=context.getString(R.string.checking_updates))
                    val update=checkLatest()
                    if(update==null){mutable.value=UpdateState(message=context.getString(R.string.update_up_to_date));return@launch}
                    val directory=checkNotNull(apk.parentFile);check(directory.isDirectory||directory.mkdirs()) { context.getString(R.string.update_download_dir_failed) }
                    val request=DownloadManager.Request(android.net.Uri.parse(update.downloadUrl))
                        .setTitle("CNote ${update.versionName}").setDescription(context.getString(R.string.update_download_description))
                        .setMimeType("application/vnd.android.package-archive").setAllowedOverMetered(false).setAllowedOverRoaming(false)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                        .setDestinationInExternalFilesDir(context,Environment.DIRECTORY_DOWNLOADS,"updates/cnote-update.apk")
                    id=downloads.enqueue(request)
                    // Commit before monitoring so a process restart can recover the same system download.
                    val stored=prefs.edit().putLong("id",id).putLong("versionCode",update.versionCode).putLong("size",update.sizeBytes)
                        .putString("versionName",update.versionName).putString("notes",update.notes).putString("sha256",update.sha256).commit()
                    if(!stored){downloads.remove(id);error(context.getString(R.string.update_record_save_failed))}
                }
                val current=UpdateState(UpdateStage.DOWNLOADING,prefs.getString("versionName","").orEmpty(),prefs.getString("notes","").orEmpty(),id=id)
                while(currentCoroutineContext().isActive) {
                    val result=downloads.query(DownloadManager.Query().setFilterById(id)).use { cursor->
                        check(cursor.moveToFirst()) { context.getString(R.string.update_download_removed) }
                        Triple(cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)))
                    }
                    when(result.first) {
                        DownloadManager.STATUS_SUCCESSFUL->{verifyApk();mutable.value=current.copy(stage=UpdateStage.READY,progress=100,message=context.getString(R.string.update_download_complete));return@launch}
                        DownloadManager.STATUS_FAILED->{clear();throw AppUpdateCheckException(context.getString(R.string.update_download_failed))}
                        else->mutable.value=current.copy(progress=(result.second*100/prefs.getLong("size",1).coerceAtLeast(1)).toInt().coerceIn(0,100),message=if(result.first==DownloadManager.STATUS_PAUSED)context.getString(R.string.update_waiting_network) else context.getString(R.string.update_downloading_unmetered))
                    }
                    delay(1000)
                }
            } catch(e:CancellationException){throw e}
            catch(e:Exception){mutable.value=mutable.value.copy(stage=UpdateStage.FAILED,message=if(e is AppUpdateCheckException)e.message.orEmpty() else context.getString(R.string.update_failed_check_network))}
            finally { lock.unlock() }
        }
    }
    internal fun verifyApk()=verifyUpdateApk(context,apk,prefs.getLong("size",-1),prefs.getLong("versionCode",-1),prefs.getString("sha256",null))
    suspend fun installIntent():Intent=withContext(Dispatchers.IO) {
        check(state.value.stage==UpdateStage.READY);verifyApk()
        val uri=FileProvider.getUriForFile(context,"${context.packageName}.updates",apk)
        Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    private fun clear() {
        val id=prefs.getLong("id",-1);if(id>=0)downloads.remove(id)
        if(apk.exists())check(apk.delete()) { context.getString(R.string.update_cleanup_apk_failed) };check(prefs.edit().clear().commit()) { context.getString(R.string.update_cleanup_record_failed) }
    }
}

/** PackageManager parses real APK signing certificates on every supported Android version. */
@Suppress("DEPRECATION")
internal fun verifyUpdateApk(context:Context,apk:File,size:Long,version:Long,sha256:String?,installedVersion:Long=BuildConfig.VERSION_CODE.toLong()) {
    check(apk.isFile&&apk.length()==size) { context.getString(R.string.update_apk_incomplete) }
    sha256?.let { expected->
        val digest=MessageDigest.getInstance("SHA-256");apk.inputStream().use { input->val bytes=ByteArray(65536);while(true){val n=input.read(bytes);if(n<0)break;digest.update(bytes,0,n)} }
        check(digest.digest().joinToString(""){"%02x".format(it)}==expected) { context.getString(R.string.update_apk_digest_mismatch) }
    }
    val flags=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val pm=context.packageManager;val incoming=checkNotNull(pm.getPackageArchiveInfo(apk.absolutePath,flags)) { context.getString(R.string.update_apk_unreadable) };val installed=pm.getPackageInfo(context.packageName,flags)
    val code=if(Build.VERSION.SDK_INT>=28)incoming.longVersionCode else incoming.versionCode.toLong()
    check(incoming.packageName==context.packageName&&code==version&&code>installedVersion) { context.getString(R.string.update_apk_version_mismatch) }
    val next=if(Build.VERSION.SDK_INT>=28)incoming.signingInfo?.apkContentsSigners else incoming.signatures
    val current=if(Build.VERSION.SDK_INT>=28)installed.signingInfo?.apkContentsSigners else installed.signatures
    check(!next.isNullOrEmpty()&&!current.isNullOrEmpty()&&next.toSet()==current.toSet()) { context.getString(R.string.update_apk_signature_mismatch) }
}
