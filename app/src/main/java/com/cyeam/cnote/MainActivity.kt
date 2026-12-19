package com.cyeam.cnote

import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.content.MutableContextWrapper
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.print.PrintManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.webkit.WebViewAssetLoader
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.UUID

open class MainActivity:ComponentActivity() {
    protected open val useSharedCore=true
    private val coreVm:CoreNotebookViewModel by viewModels()
    private val legacyVm:NotebookViewModel by viewModels()
    private val sharedVm:SharedViewModel by viewModels()
    private val vm:NotebookSession get()=if(useSharedCore)coreVm else legacyVm
    private val app get()=application as CNoteApp
    private lateinit var root:FrameLayout
    private lateinit var listPane:LinearLayout
    private lateinit var editPane:LinearLayout
    private lateinit var workspaceSelector:WorkspaceSelector
    private lateinit var addButton:Button
    private lateinit var notesContent:LinearLayout
    private lateinit var featureContainer:FrameLayout
    private lateinit var subtitle:TextView
    private lateinit var syncLabel:TextView
    private lateinit var empty:TextView
    private lateinit var count:TextView
    private lateinit var updateBanner:TextView
    private var updateDialog:AlertDialog?=null
    private var updateMessage:TextView?=null
    private var updateProgress:ProgressBar?=null
    private lateinit var adapter:NotesAdapter
    private var web:WebView?=null
    private val ready get()=vm.editorReady
    private var editorVisible=false
    private var workspace=0
    private var featureFileCallback:ValueCallback<Array<Uri>>?=null
    private var featurePrinting=false
    private var askedNotificationPermission=false
    private var downloadsPermission:kotlinx.coroutines.CompletableDeferred<Boolean>?=null
    private var search=""
    private var lastNotes:List<Summary>?=null
    private val queued get()=vm.pendingScripts
    private var loginDialog:AlertDialog?=null
    private var exportData:Pair<String,String>?=null
    private var imageNote:String?=null
    private val dark get()=resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK==Configuration.UI_MODE_NIGHT_YES
    private val ink get()=Color.parseColor(if(dark)"#DFE7F3" else "#253047")
    private val bg get()=Color.parseColor(if(dark)"#151A24" else "#F5F7FB")
    private val paper get()=Color.parseColor(if(dark)"#191E29" else "#FFFFFF")
    private val muted get()=Color.parseColor(if(dark)"#A4AFC0" else "#68788E")
    private val blue get()=Color.parseColor(if(dark)"#8DB7FF" else "#2870E8")
    private val dates=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT)
    private val font by lazy { Typeface.createFromAsset(assets,"cnote/editor/bootstrap-icons.ttf") }
    private val installPermission=registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val pending=vm.pendingInstall;vm.pendingInstall=false
        if(BuildConfig.SIDELOAD_UPDATES&&pending&&packageManager.canRequestPackageInstalls())action("install_update")
    }
    private val exportLauncher=registerForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri->
        val data=exportData;exportData=null
        if(uri!=null&&data!=null)lifecycleScope.launch(Dispatchers.IO) { try { contentResolver.openOutputStream(uri,"wt")!!.use { it.write(data.second.toByteArray()) };withContext(Dispatchers.Main){toast(getString(R.string.exported)) } }catch(t:Exception){withContext(Dispatchers.Main){toast(getString(R.string.export_failed))}} }
    }
    private val imageLauncher=registerForActivityResult(ActivityResultContracts.GetContent()) { uri->
        val target=imageNote;imageNote=null
        if(uri!=null)lifecycleScope.launch {
            try {
                val data=withContext(Dispatchers.IO) {
                    val mime=contentResolver.getType(uri).orEmpty();require(mime in setOf("image/png","image/jpeg","image/webp","image/gif","image/bmp")) { getString(R.string.supported_images) }
                    val bytes=contentResolver.openInputStream(uri)!!.use { it.readBytesBounded(8*1024*1024) }
                    "data:$mime;base64,"+android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP)
                }
                if(target==vm.state.value.selected)js("window.cnote.insertImage(${JSONObject.quote(data)})")
            }catch(t:Exception){toast(t.message?:getString(R.string.image_read_failed))}
        }
    }
    private val featurePicker=registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result->
        val data=result.data
        val uris=if(result.resultCode==RESULT_OK) data?.clipData?.let { clip->Array(clip.itemCount){clip.getItemAt(it).uri} } ?: data?.data?.let { arrayOf(it) } else null
        featureFileCallback?.onReceiveValue(uris);featureFileCallback=null
    }
    private val featureExporter=registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri->
        val data=sharedVm.export;val request=sharedVm.exportRequest;sharedVm.export=null;sharedVm.exportRequest=null
        lifecycleScope.launch {
            val result=runCatching { if(uri!=null&&data!=null)withContext(Dispatchers.IO){contentResolver.openOutputStream(uri,"wt")!!.use { it.write(data.second) }} }
            if(request!=null)sharedVm.reply(request,JSONObject().put("saved",uri!=null&&result.isSuccess),result.exceptionOrNull()?.message)
            if(result.isFailure)toast(getString(R.string.export_failed))
        }
    }
    private val featureImagePicker=registerForActivityResult(ActivityResultContracts.GetContent()) { uri->
        val target=sharedVm.imageTarget;sharedVm.imageTarget=null
        if(uri!=null)lifecycleScope.launch {
            try {
                val data=withContext(Dispatchers.IO){val mime=contentResolver.getType(uri).orEmpty();require(mime in setOf("image/png","image/jpeg","image/webp","image/gif","image/bmp")){getString(R.string.unsupported_image_format)};val bytes=contentResolver.openInputStream(uri)!!.use { it.readBytesBounded(8*1024*1024) };"data:$mime;base64,"+android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP)}
                if(target==sharedVm.selected)featureJs("cnoteMobile.insertImage(${JSONObject.quote(data)})")
            }catch(t:Exception){toast(t.message?:getString(R.string.image_read_failed))}
        }
    }
    private val requestNotificationPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()) { _-> }
    private val requestDownloadsPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted->downloadsPermission?.complete(granted);downloadsPermission=null }
    private fun maybeRequestNotificationPermission() {
        if(askedNotificationPermission||android.os.Build.VERSION.SDK_INT<33)return
        if(androidx.core.content.ContextCompat.checkSelfPermission(this,android.Manifest.permission.POST_NOTIFICATIONS)==android.content.pm.PackageManager.PERMISSION_GRANTED)return
        askedNotificationPermission=true
        requestNotificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    private suspend fun ensureDownloadsPermission(){
        if(android.os.Build.VERSION.SDK_INT>=29||androidx.core.content.ContextCompat.checkSelfPermission(this,android.Manifest.permission.WRITE_EXTERNAL_STORAGE)==android.content.pm.PackageManager.PERMISSION_GRANTED)return
        val pending=kotlinx.coroutines.CompletableDeferred<Boolean>();downloadsPermission=pending
        requestDownloadsPermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if(!pending.await())throw SecurityException(getString(R.string.download_permission_missing))
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        workspace=savedInstanceState?.getInt("workspace")
            ?: intent.getIntExtra("workspace",-1).takeIf { it in setOf(0,4,5,6) }
            ?: if(intent.action==Intent.ACTION_MAIN&&intent.hasCategory(Intent.CATEGORY_LAUNCHER)) app.lastWorkspace else 0
        if(workspace !in setOf(0,4,5,6)) workspace=0
        androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).isAppearanceLightNavigationBars=!dark
        root=FrameLayout(this).apply { setBackgroundColor(bg) };setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view,insets->val bars=insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime());view.setPadding(bars.left,bars.top,bars.right,bars.bottom);insets }
        buildList();buildEditor();web=vm.editorView
        if(workspace==0 && savedInstanceState?.getBoolean("editor_visible")==true)showEditor() else selectWorkspace(workspace)
        if(vm.editorView==null)savedInstanceState?.getString("note_id")?.let { action("open",JSONObject().put("id",it)) }
        lifecycleScope.launch { vm.state.collect { state->
            subtitle.text=if(state.session.id.isEmpty())getString(R.string.local_notes) else "${state.session.name} · OneDrive"
            syncLabel.text=localizeNoteStatus(state.status)
            if(lastNotes!==state.notes){lastNotes=state.notes;filterNotes()}
        } }
        lifecycleScope.launch { repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { for(event in vm.effects)effect(event) } }
        lifecycleScope.launch { sharedVm.runtime.events.flow.collect { event->if(sharedVm.web!=null)featureEffect(event) } }
        if (BuildConfig.SIDELOAD_UPDATES) lifecycleScope.launch { app.updater.state.collect { state->
            renderUpdate(state)
            if(state.stage==UpdateStage.READY&&vm.promptedUpdate!=state.id&&lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                vm.promptedUpdate=state.id;showUpdateDialog()
            }
        } }
        onBackPressedDispatcher.addCallback(this,object:OnBackPressedCallback(true){ override fun handleOnBackPressed(){
            val view=web
            if(editorVisible&&ready&&view!=null)view.evaluateJavascript("window.cnote.dismissOverlay()"){handled->if(handled!="true")showList()}
            else if(editorVisible)showList()
            else if(workspace!=0){
                val fweb=sharedVm.web
                if(sharedVm.ready&&fweb!=null)fweb.evaluateJavascript("(()=>{const d=[...document.querySelectorAll('dialog[open]')].pop();if(d){d.close();return true;}return false;})()"){handled->if(handled!="true")selectWorkspace(0)}
                else selectWorkspace(0)
            }
            else if(ready)action("close") else finish()
        } })
        // Let the native list draw first. The one local editor is retained for every note.
        root.post { initializeEditor();if(BuildConfig.SIDELOAD_UPDATES && !BuildConfig.DEBUG)app.updater.checkForUpdate() }
        vm.command("sync")
    }
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val target=intent.getIntExtra("workspace",-1)
        if(target in setOf(0,4,5,6)) selectWorkspace(target)
    }
    private fun dp(value:Int)=(value*resources.displayMetrics.density+.5f).toInt()
    private fun localizeNoteStatus(status: String): String = when (status) {
        "离线模式 · 笔记保存在本机" -> getString(R.string.offline_status)
        "已保存到本机" -> getString(R.string.saved_locally)
        "已处理云端删除，草稿已保存到本机" -> getString(R.string.cloud_deletion_saved)
        else -> status
    }
    private fun label(value:String,size:Float=16f,color:Int=ink)=TextView(this).apply { text=value;textSize=size;setTextColor(color);gravity=Gravity.CENTER_VERTICAL }
    private fun column()=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
    private fun row()=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL }
    private fun round(color:Int,radius:Int=16)=GradientDrawable().apply { setColor(color);cornerRadius=dp(radius).toFloat() }
    private fun icon(code:Int,description:String,click:()->Unit)=Button(this,null,android.R.attr.borderlessButtonStyle).apply {
        text=code.toChar().toString();typeface=font;textSize=21f;setTextColor(blue);contentDescription=description;minWidth=0;minimumWidth=0;setPadding(0,0,0,0);setOnClickListener { click() }
        layoutParams=LinearLayout.LayoutParams(dp(48),dp(48))
    }
    private fun workspaceTitle(size:Float)=WorkspaceSelector(this,workspace,size) { index->
        if(index==0)selectWorkspace(0) else if(ready&&editorVisible)action("switch_workspace",JSONObject().put("workspace",index))
        else selectWorkspace(index)
    }.apply { layoutParams=LinearLayout.LayoutParams(-2,-2) }
    private fun selectWorkspace(target:Int) {
        if(target !in setOf(0,4,5,6)) return
        workspace=target
        app.lastWorkspace=target
        workspaceSelector.updateValue(target)
        subtitle.visibility=if(target==0)View.VISIBLE else View.GONE
        updateAddButton(target)
        if(target==0) {
            notesContent.visibility=View.VISIBLE
            featureContainer.visibility=View.GONE
            if(sharedVm.ready)featureJs("cnoteMobile.flush()")
            showList()
        } else {
            editorVisible=false
            listPane.visibility=View.VISIBLE
            editPane.visibility=View.INVISIBLE
            notesContent.visibility=View.GONE
            featureContainer.visibility=View.VISIBLE
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(root.windowToken,0)
            ensureFeatureWeb()
            featureJs("cnoteMobile.featureMode($target)")
            if(target==6)maybeRequestNotificationPermission()
            app.analytics.screen(when(target){4->"trello";5->"onedrive";6->"reminders";else->"shared"})
        }
    }
    private fun updateAddButton(target:Int) {
        when(target) {
            0->{addButton.visibility=View.VISIBLE;addButton.contentDescription=getString(R.string.new_note)}
            5->{addButton.visibility=View.VISIBLE;addButton.contentDescription=getString(R.string.onedrive_add)}
            6->{addButton.visibility=View.VISIBLE;addButton.contentDescription=getString(R.string.new_reminder)}
            else->addButton.visibility=View.GONE
        }
    }
    private fun onAddClicked() {
        when(workspace) {
            0->newNote()
            6->featureJs("document.getElementById('rem-new')?.click()")
            5->{
                val popup=PopupMenu(this,addButton)
                popup.menu.add(0,0,0,getString(R.string.new_folder))
                popup.menu.add(0,1,1,getString(R.string.new_text_file))
                popup.menu.add(0,2,2,getString(R.string.upload_files))
                popup.setOnMenuItemClickListener { item->
                    when(item.itemId) {
                        0->featureJs("document.getElementById('drive-mkdir')?.click()")
                        1->featureJs("document.getElementById('drive-new')?.click()")
                        2->featureJs("document.getElementById('drive-upload')?.click()")
                    }
                    true
                }
                popup.show()
            }
        }
    }
    @Suppress("SetJavaScriptEnabled") private fun ensureFeatureWeb() {
        val existing=sharedVm.web
        if(existing!=null && existing.parent===featureContainer) return
        val loader=WebViewAssetLoader.Builder().addPathHandler("/assets/",WebViewAssetLoader.AssetsPathHandler(applicationContext)).build()
        val fweb=existing?:WebView(MutableContextWrapper(this)).also { sharedVm.web=it }
        (fweb.context as MutableContextWrapper).baseContext=this
        (fweb.parent as? ViewGroup)?.removeView(fweb)
        featureContainer.addView(fweb,FrameLayout.LayoutParams(-1,-1))
        fweb.setBackgroundColor(bg)
        fweb.settings.apply { javaScriptEnabled=true;domStorageEnabled=false;allowFileAccess=false;allowContentAccess=true;mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW;setSupportMultipleWindows(false);javaScriptCanOpenWindowsAutomatically=false;setGeolocationEnabled(false) }
        val model=sharedVm
        fweb.addJavascriptInterface(object {
            @JavascriptInterface fun postMessage(raw:String) { model.bridge(raw) }
        },"cnoteHost")
        fweb.webViewClient=object:WebViewClient() {
            override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse? {
                if(request.url.scheme=="https"&&request.url.host=="appassets.androidplatform.net")return loader.shouldInterceptRequest(request.url)
                return if(request.url.scheme=="https"&&!request.isForMainFrame)null else WebResourceResponse("text/plain","utf-8",403,"Forbidden",emptyMap(),null)
            }
            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean { if(request.url.toString()==SharedActivity.URL)return false;if(request.isForMainFrame)openLink(request.url.toString());return true }
        }
        fweb.webChromeClient=object:WebChromeClient() {
            override fun onShowFileChooser(view:WebView,callback:ValueCallback<Array<Uri>>,params:FileChooserParams):Boolean {
                featureFileCallback?.onReceiveValue(null);featureFileCallback=callback
                return try { featurePicker.launch(params.createIntent().addCategory(Intent.CATEGORY_OPENABLE));true }catch(_:Exception){featureFileCallback=null;callback.onReceiveValue(null);true}
            }
        }
        if(existing==null)fweb.loadUrl(SharedActivity.URL) else featureJs(FEATURE_HOST_STYLE_JS)
    }
    private fun featureJs(script:String) { if(!sharedVm.ready){sharedVm.scripts.addLast(script);return};sharedVm.web?.evaluateJavascript(script,null) }
    private fun featureReceive(e:JSONObject)=featureJs("cnoteMobile.receive($e)")
    private fun featureEffect(e:JSONObject) {
        when(e.optString("type")) {
            "mobile_ready"->{
                sharedVm.ready=true
                while(sharedVm.scripts.isNotEmpty())featureJs(sharedVm.scripts.removeFirst())
                if (!BuildConfig.SIDELOAD_UPDATES) featureJs("document.getElementById('mobile-update')?.remove()")
                featureJs(FEATURE_HOST_STYLE_JS)
                if(workspace in setOf(4,5,6)) featureJs("cnoteMobile.featureMode($workspace)")
            }
            "preload","load","selected","saved","save_failed","close_failed","closed"->Unit
            "state"->{sharedVm.selected=e.optString("selected").takeIf { it.isNotEmpty()&&it!="null" };featureReceive(e)}
            "dialog"->if(e.optString("kind")=="login_done")featureReceive(e)
            "trello_media"->featureMedia(e)
            "drive"->{featureReceive(e);val result=e.optJSONObject("result")?.optJSONObject("data");result?.optJSONArray("paths")?.let { paths->
                lifecycleScope.launch {
                    try {
                        val files=withContext(Dispatchers.IO){
                            val rootDir=File(filesDir,"shared-downloads").canonicalFile
                            val inputs=(0 until paths.length()).map { i->File(paths.getString(i)).canonicalFile.also { require(it.toPath().startsWith(rootDir.toPath())) } }
                            if(inputs.none { it.isDirectory })inputs else {
                                val folder=File(cacheDir,"clipboard_images").apply { mkdirs() };val zip=File(folder,"OneDrive-${UUID.randomUUID()}.zip")
                                java.util.zip.ZipOutputStream(zip.outputStream().buffered()).use { output->
                                    inputs.forEach { input->input.walkTopDown().forEach { file->
                                        val entry=input.name+(if(file==input)"" else "/"+file.relativeTo(input).invariantSeparatorsPath)+(if(file.isDirectory)"/" else "")
                                        output.putNextEntry(java.util.zip.ZipEntry(entry));if(file.isFile)file.inputStream().use { it.copyTo(output) };output.closeEntry()
                                    } }
                                };listOf(zip)
                            }
                        }
                        if(result.optBoolean("open")&&files.size==1)openFile(files.first()) else shareFiles(files)
                    }catch(t:Exception){toast(t.message?:getString(R.string.download_open_failed))}
                }
            }}
            "link"->openLink(e.optString("url"))
            "image"->{sharedVm.imageTarget=sharedVm.selected;featureImagePicker.launch("image/*")}
            "image_clipboard"->lifecycleScope.launch { val result=runCatching { ImageClipboard.copy(applicationContext,e.getString("src")) };featureReceive(JSONObject().put("type","image_clipboard_result").put("token",e.getLong("token")).put("ok",result.isSuccess).put("message",result.exceptionOrNull()?.message.orEmpty())) }
            "export"->{sharedVm.export=(e.getString("title")+".html") to ("<!doctype html><meta charset=utf-8>"+e.getString("html")).toByteArray();sharedVm.exportRequest=null;featureExporter.launch(sharedVm.export!!.first)}
            "print"->if(!featurePrinting){featurePrinting=true;val view=sharedVm.web;if(view!=null)(getSystemService(PRINT_SERVICE) as PrintManager).print("CNote",view.createPrintDocumentAdapter("CNote"),null);featurePrinting=false}
            "check_update"->checkForUpdate()
            "install_update"->installUpdate()
            "close"->selectWorkspace(0)
            "refresh_workspace"->sharedVm.post("{\"type\":\"refresh\"}")
            "sidebar"->featureJs("cnoteMobile.back()")
            "guard","tool_guard","workspace"->Unit
            "error"->{featureReceive(e);if(!sharedVm.ready)toast(e.optString("message"))}
            else->featureReceive(e)
        }
    }
    private fun featureMedia(e:JSONObject) {
        val request=e.getLong("request");val op=e.getString("op")
        lifecycleScope.launch {
            try {
                val data=e.getJSONObject("data");val mime=data.getString("mime")
                val bytes=withContext(Dispatchers.IO){android.util.Base64.decode(data.getString("base64"),android.util.Base64.DEFAULT)}
                when(op) {
                    "copy_image"->{require(mime.startsWith("image/"));ImageClipboard.copy(applicationContext,"data:$mime;base64,"+data.getString("base64"));sharedVm.reply(request)}
                    "download_homework_attachment"->{ensureDownloadsPermission();val path=withContext(Dispatchers.IO){HomeworkDownloads.save(applicationContext,e.getString("name"),mime,bytes)};sharedVm.reply(request,JSONObject().put("saved",true).put("path",path))}
                    "download","download_audio"->{check(sharedVm.export==null){getString(R.string.finish_file_save)};sharedVm.export=(e.optString("name").takeIf { it.isNotBlank()&&it!="null" }?:"attachment") to bytes;sharedVm.exportRequest=request;featureExporter.launch(sharedVm.export!!.first)}
                    "share_image"->{require(mime.startsWith("image/"));val file=withContext(Dispatchers.IO){File(cacheDir,"clipboard_images").apply { mkdirs() }.let { File(it,UUID.randomUUID().toString()+"."+mime.substringAfter('/').replace(Regex("[^a-zA-Z0-9]"),"")).apply { writeBytes(bytes) } }};shareFiles(listOf(file),mime);sharedVm.reply(request,JSONObject().put("shared",true))}
                    "recognize_image"->{require(mime.startsWith("image/"));val bitmap=withContext(Dispatchers.IO){
                        val bounds=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true };android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
                        require(bounds.outWidth>0&&bounds.outHeight>0){getString(R.string.invalid_image_file)};var sample=1;while(maxOf(bounds.outWidth,bounds.outHeight)/sample>4096)sample*=2
                        android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,android.graphics.BitmapFactory.Options().apply { inSampleSize=sample })
                    }?:error(getString(R.string.invalid_image_file));val recognizer=TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build());recognizer.process(InputImage.fromBitmap(bitmap,0)).addOnSuccessListener { text->sharedVm.reply(request,JSONObject().put("text",text.text)) }.addOnFailureListener { t->sharedVm.reply(request,error=t.message?:getString(R.string.recognition_failed)) }.addOnCompleteListener { recognizer.close();bitmap.recycle() }}
                }
            }catch(t:Exception){sharedVm.reply(request,error=t.message?:getString(R.string.attachment_failed),code=if(op=="download_homework_attachment"&&t is SecurityException)"download_permission_denied" else null)}
        }
    }
    private fun openFile(file:File) {
        try {val uri=FileProvider.getUriForFile(this,"$packageName.images",file);val intent=Intent(Intent.ACTION_VIEW).setDataAndType(uri,contentResolver.getType(uri)?:"application/octet-stream").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(Intent.createChooser(intent,getString(R.string.open_file)))}
        catch(_:Exception){shareFiles(listOf(file))}
    }
    private fun shareFiles(files:List<File>,mime:String="*/*") {
        if(files.isEmpty()){toast(getString(R.string.no_files_to_share));return};if(files.size>500){toast(getString(R.string.share_file_limit));return}
        try {
            val uris=ArrayList(files.map { FileProvider.getUriForFile(this,"$packageName.images",it) })
            val intent=Intent(Intent.ACTION_SEND_MULTIPLE).setType(mime).putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.clipData=ClipData.newUri(contentResolver,getString(R.string.cnote_files),uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
            startActivity(Intent.createChooser(intent,getString(R.string.save_or_open_file)))
        }catch(_:Exception){toast(getString(R.string.no_file_handler))}
    }
    private fun buildList() {
        listPane=column();root.addView(listPane,FrameLayout.LayoutParams(-1,-1))
        val top=row().apply { setPadding(dp(20),dp(12),dp(10),dp(2)) }
        workspaceSelector=workspaceTitle(32f)
        val headings=column();headings.addView(workspaceSelector);subtitle=label(getString(R.string.local_notes),12f,muted);headings.addView(subtitle)
        addButton=icon(0xf64d,getString(R.string.new_note),::onAddClicked)
        top.addView(headings,LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));top.addView(addButton);top.addView(menuButton(false));listPane.addView(top)
        val contentHost=FrameLayout(this);listPane.addView(contentHost,LinearLayout.LayoutParams(-1,0,1f))
        notesContent=column();contentHost.addView(notesContent,FrameLayout.LayoutParams(-1,-1))
        val input=EditText(this).apply { hint=getString(R.string.search_notes);textSize=15f;setSingleLine();setTextColor(ink);setHintTextColor(muted);background=round(paper,12);setPadding(dp(16),0,dp(16),0);contentDescription=getString(R.string.search_notes) }
        input.addTextChangedListener(object:android.text.TextWatcher { override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int)=Unit;override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){search=s?.toString().orEmpty();filterNotes()};override fun afterTextChanged(s:android.text.Editable?)=Unit })
        notesContent.addView(input,LinearLayout.LayoutParams(-1,dp(46)).apply { setMargins(dp(20),dp(10),dp(20),dp(12)) })
        count=label("",12f,muted).apply { setPadding(dp(24),0,dp(24),0) };notesContent.addView(count,LinearLayout.LayoutParams(-1,dp(30)))
        val area=FrameLayout(this);notesContent.addView(area,LinearLayout.LayoutParams(-1,0,1f))
        adapter=NotesAdapter { item->open(item) }
        val list=RecyclerView(this).apply { layoutManager=LinearLayoutManager(this@MainActivity);adapter=this@MainActivity.adapter;setPadding(dp(16),0,dp(16),dp(20));clipToPadding=false;itemAnimator=null }
        area.addView(list,FrameLayout.LayoutParams(-1,-1))
        empty=label(getString(R.string.empty_notes),16f,muted).apply { gravity=Gravity.CENTER;setLineSpacing(dp(5).toFloat(),1f) };area.addView(empty,FrameLayout.LayoutParams(-1,-1))
        val footer=row().apply { setPadding(dp(20),dp(6),dp(12),dp(10)) }
        syncLabel=label(getString(R.string.storage_ready),11f,muted).apply { maxLines=2;setOnClickListener { reviewOrSync() } };footer.addView(syncLabel,LinearLayout.LayoutParams(0,dp(45),1f));footer.addView(icon(0xf130,getString(R.string.sync_onedrive)){vm.command("sync")});notesContent.addView(footer)
        featureContainer=FrameLayout(this).apply { visibility=View.GONE };contentHost.addView(featureContainer,FrameLayout.LayoutParams(-1,-1))
        if (BuildConfig.SIDELOAD_UPDATES) {
            updateBanner=label("",13f,blue).apply { visibility=View.GONE;gravity=Gravity.CENTER;setOnClickListener { showUpdateDialog() } }
            listPane.addView(updateBanner,LinearLayout.LayoutParams(-1,dp(42)))
        }
    }
    private fun buildEditor() {
        editPane=column().apply { setBackgroundColor(paper);visibility=View.INVISIBLE };root.addView(editPane,FrameLayout.LayoutParams(-1,-1))
        val top=row().apply { setPadding(dp(4),0,dp(8),0) }
        top.addView(Button(this,null,android.R.attr.borderlessButtonStyle).apply { text=getString(R.string.back_to_notes);textSize=17f;setTextColor(blue);setOnClickListener{showList()} },LinearLayout.LayoutParams(dp(90),dp(52)))
        top.addView(label(getString(R.string.autosave),12f,muted),LinearLayout.LayoutParams(0,dp(52),1f));top.addView(icon(0xf42a,getString(R.string.insert_image)) { if(ready&&vm.state.value.selected!=null){js("window.cnote.focusEditor()");imageNote=vm.state.value.selected;imageLauncher.launch("image/*")} });top.addView(menuButton(true));editPane.addView(top)
    }
    @Suppress("SetJavaScriptEnabled") private fun initializeEditor() {
        vm.editorView?.let { retained->
            (retained.context as android.content.MutableContextWrapper).baseContext=this
            web=retained;retained.setBackgroundColor(paper)
            editPane.addView(retained,LinearLayout.LayoutParams(-1,0,1f));syncEditorTheme();return
        }
        val model=vm
        val loader=WebViewAssetLoader.Builder().addPathHandler("/assets/",WebViewAssetLoader.AssetsPathHandler(applicationContext)).build()
        val view=WebView(android.content.MutableContextWrapper(this));web=view;vm.editorView=view
        view.setBackgroundColor(paper);view.isFocusableInTouchMode=true
        view.settings.apply { javaScriptEnabled=true;domStorageEnabled=false;allowFileAccess=false;allowContentAccess=false;mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW;setSupportMultipleWindows(false);javaScriptCanOpenWindowsAutomatically=false;builtInZoomControls=false;setGeolocationEnabled(false);mediaPlaybackRequiresUserGesture=true }
        view.addJavascriptInterface(object {
            @JavascriptInterface
            fun editorLanguage(): String = view.context.getString(R.string.editor_language_tag)

            @JavascriptInterface fun postMessage(raw:String) {
                model.bridge(raw)
            }
        },"Android")
        view.webViewClient=object:WebViewClient() {
            override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest)=loader.shouldInterceptRequest(request.url)
            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean { if(request.url.toString()==EDITOR_URL)return false;if(request.isForMainFrame)model.command("link",JSONObject().put("url",request.url.toString()));return true }
        }
        editPane.addView(view,LinearLayout.LayoutParams(-1,0,1f));view.loadUrl(EDITOR_URL)
    }
    private fun menuButton(editing:Boolean)=Button(this,null,android.R.attr.borderlessButtonStyle).apply { text="⋮";textSize=27f;setTextColor(ink);contentDescription=getString(R.string.more_options);layoutParams=LinearLayout.LayoutParams(dp(42),dp(48));setOnClickListener { anchor->
        val popup=PopupMenu(this@MainActivity,anchor)
        val choices=if(editing)listOf(getString(R.string.save_now),getString(R.string.resolve_sync),getString(R.string.export_html),getString(R.string.print_note),getString(R.string.delete_note),getString(R.string.check_updates),getString(R.string.paste_image)) else listOf(if(vm.state.value.session.id.isEmpty())getString(R.string.sign_in_onedrive) else getString(R.string.sign_out_onedrive), getString(R.string.sync_now),if(app.analytics.enabled())getString(R.string.analytics_off) else getString(R.string.analytics_on),getString(R.string.check_updates),getString(R.string.about_cnote))
        choices.forEachIndexed { index,title->popup.menu.add(0,index,index,title) }
        if (!BuildConfig.SIDELOAD_UPDATES) popup.menu.removeItem(if (editing) 5 else 3)
        if (!editing) {
            popup.menu.add(0, 8, 2, getString(R.string.ai_model_settings))
            popup.menu.add(0, 7, 7, getString(R.string.privacy_policy))
        }
        popup.setOnMenuItemClickListener { item->
            if(editing)when(item.itemId){0->action("save");1->reviewOrSync();2->js("document.getElementById('export').click()");3->js("document.getElementById('print').click()");4->action("delete");5->checkForUpdate();6->pasteClipboardImage()}
            else when(item.itemId){0->if(vm.state.value.session.id.isEmpty())action("login") else action("logout");1->vm.command("sync");2->{app.analytics.enabled(!app.analytics.enabled());toast(if(app.analytics.enabled())getString(R.string.analytics_on_notice) else getString(R.string.analytics_off_notice))};3->checkForUpdate();4->AlertDialog.Builder(this@MainActivity).setTitle("CNote ${BuildConfig.VERSION_NAME}").setMessage(getString(R.string.about_description)).setPositiveButton(getString(R.string.ok),null).show();7->openLink("https://blog.cyeam.com/cnote/privacy/");8->showAiModelDialog()}
            true
        };popup.show()
    } }
    private fun showAiModelDialog() {
        val existing = runCatching { AiModelConfig.load(applicationContext) }.getOrNull()
        val hasToken = !existing?.token.isNullOrBlank()
        val content = column().apply { setPadding(dp(22), dp(10), dp(22), dp(6)) }
        val hint = label(getString(R.string.ai_model_hint), 12f, muted).apply { setLineSpacing(dp(3).toFloat(), 1f) }
        content.addView(hint, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        content.addView(label(getString(R.string.ai_model_url_label), 13f, ink))
        val urlInput = EditText(this).apply {
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            this.hint = getString(R.string.ai_model_url_hint)
            setText(existing?.url.orEmpty())
        }
        content.addView(urlInput, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        content.addView(label(getString(R.string.ai_model_token_label), 13f, ink))
        val tokenInput = EditText(this).apply {
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            this.hint = getString(if (hasToken) R.string.ai_model_token_saved_hint else R.string.ai_model_token_hint)
        }
        content.addView(tokenInput, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        content.addView(label(getString(R.string.ai_model_name_label), 13f, ink))
        val modelRow = row()
        val modelInput = EditText(this).apply {
            setSingleLine()
            this.hint = getString(R.string.ai_model_name_hint)
            setText(existing?.model.orEmpty())
        }
        val fetchButton = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = getString(R.string.ai_model_fetch)
            textSize = 13f
            setTextColor(blue)
            isAllCaps = false
        }
        modelRow.addView(modelInput, LinearLayout.LayoutParams(0, -2, 1f))
        modelRow.addView(fetchButton, LinearLayout.LayoutParams(-2, -2))
        content.addView(modelRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val errorLabel = label("", 12f, Color.parseColor("#C53535")).apply { visibility = View.GONE }
        content.addView(errorLabel, LinearLayout.LayoutParams(-1, -2))

        fun showError(message: String?) {
            if (message.isNullOrBlank()) {
                errorLabel.visibility = View.GONE
            } else {
                errorLabel.text = message
                errorLabel.visibility = View.VISIBLE
            }
        }

        fetchButton.setOnClickListener {
            val rawUrl = urlInput.text.toString()
            val rawToken = tokenInput.text.toString()
            showError(null)
            fetchButton.isEnabled = false
            fetchButton.text = getString(R.string.ai_model_fetching)
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { AiModelConfig.fetchModels(rawUrl, rawToken, existing?.token.orEmpty()) }
                }
                fetchButton.isEnabled = true
                fetchButton.text = getString(R.string.ai_model_fetch)
                result.onSuccess { models ->
                    val items = models.toTypedArray()
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(getString(R.string.ai_model_choose))
                        .setItems(items) { _, which -> modelInput.setText(items[which]) }
                        .setNegativeButton(getString(R.string.cancel), null)
                        .show()
                }.onFailure { err ->
                    showError(err.message)
                }
            }
        }

        val builder = AlertDialog.Builder(this)
            .setTitle(getString(R.string.ai_model_settings))
            .setView(ScrollView(this).apply { addView(content) })
            .setNegativeButton(getString(R.string.cancel), null)
            .setPositiveButton(getString(R.string.ai_model_save), null)
        if (existing != null) {
            builder.setNeutralButton(getString(R.string.ai_model_clear)) { _, _ ->
                runCatching { AiModelConfig.clear(applicationContext) }
                    .onSuccess { toast(getString(R.string.ai_model_cleared)) }
                    .onFailure { toast(it.message ?: getString(R.string.ai_model_settings)) }
            }
        }
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val u = urlInput.text.toString().trim()
                val t = tokenInput.text.toString().trim()
                val m = modelInput.text.toString().trim()
                if (u.isEmpty() && t.isEmpty() && m.isEmpty()) {
                    runCatching { AiModelConfig.clear(applicationContext) }
                        .onSuccess { dialog.dismiss(); toast(getString(R.string.ai_model_cleared)) }
                        .onFailure { showError(it.message) }
                    return@setOnClickListener
                }
                runCatching { AiModelConfig.save(applicationContext, u, t, m) }
                    .onSuccess { dialog.dismiss(); toast(getString(R.string.ai_model_saved)) }
                    .onFailure { showError(it.message) }
            }
        }
        dialog.show()
    }
    private fun filterNotes() { if(!::adapter.isInitialized)return;val all=lastNotes.orEmpty();val matches=all.filter { search.isEmpty()||it.title.contains(search,true) };adapter.submitList(matches);empty.visibility=if(matches.isEmpty())View.VISIBLE else View.GONE;empty.text=if(search.isEmpty())getString(R.string.empty_notes) else getString(R.string.no_matching_notes);count.text=if(search.isEmpty())resources.getQuantityString(R.plurals.note_count,all.size,all.size) else resources.getQuantityString(R.plurals.match_count,matches.size,matches.size) }
    private fun newNote() { val input=EditText(this).apply { hint=getString(R.string.note_name);setSingleLine();setPadding(dp(24),dp(8),dp(24),dp(8)) };val dialog=AlertDialog.Builder(this).setTitle(getString(R.string.new_note)).setView(input).setNegativeButton(getString(R.string.cancel),null).setPositiveButton(getString(R.string.create),null).create();dialog.setOnShowListener { dialog.getButton(-1).setOnClickListener { try { val title=Rules.title(input.text.toString());vm.command("new",JSONObject().put("title",title));dialog.dismiss();showEditor() }catch(t:Exception){input.error=t.message} } };dialog.show();input.requestFocus() }
    private fun open(item:Summary) { showEditor();action("open",JSONObject().put("id",item.id).put("title",item.title));app.analytics.screen("note") }
    private fun showEditor() { editorVisible=true;listPane.visibility=View.INVISIBLE;editPane.visibility=View.VISIBLE;(getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(root.windowToken,0) }
    private fun showList() { editorVisible=false;listPane.visibility=View.VISIBLE;editPane.visibility=View.INVISIBLE;if(ready)js("window.cnote.flushAll()");vm.command("list");(getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(root.windowToken,0);app.analytics.screen("notes") }
    private fun action(type:String,data:JSONObject=JSONObject())=js("window.cnote.action(${JSONObject.quote(type)},$data)")
    private fun js(script:String) { if(!ready){queued.addLast(script);return};web?.evaluateJavascript(script,null) }
    private fun syncEditorTheme() { web?.setBackgroundColor(paper);js("window.cnote.setTheme(${JSONObject.quote(if(dark)"dark" else "light")})") }
    private fun receive(event:JSONObject)=js("window.cnote.receive($event)")
    private fun reviewOrSync() { val issue=vm.state.value.notes.firstOrNull { it.id==vm.state.value.selected&&it.conflict }?:vm.state.value.notes.firstOrNull { it.conflict };if(issue==null)vm.command("sync") else { showEditor();action("review",JSONObject().put("id",issue.id)) } }
    private fun effect(event:JSONObject) {
        when(event.getString("type")) {
            "web_ready"->{while(queued.isNotEmpty())js(queued.removeFirst());syncEditorTheme()}
            "load"->{receive(event);if(!event.isNull("id"))showEditor()}
            "state","cache_reset","link_metadata_result","save_failed","error","invalidate","dialog","image_clipboard_result"->receive(event)
            "saved"->{receive(event);if(!editorVisible)vm.command("list")}
            "list","sidebar"->showList()
            "close"->finish()
            "install_update"->installUpdate()
            "switch_workspace"->selectWorkspace(event.getInt("workspace"))
            "link"->openLink(event.getString("url"))
            "paste_image"->pasteClipboardImage()
            "image"->{imageNote=vm.state.value.selected;imageLauncher.launch("image/*")}
            "export"->{exportData=event.getString("title") to ("<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>CNote</title></head><body>"+event.getString("html")+"</body></html>");exportLauncher.launch(event.getString("title")+".html")}
            "print"->{val view=web?:return;(getSystemService(PRINT_SERVICE) as PrintManager).print("CNote",view.createPrintDocumentAdapter("CNote"),null)}
            "login_code"->{if(vm.state.value.session.authenticated)return;loginDialog?.dismiss();val code=event.getString("code");val url=event.getString("url");loginDialog=AlertDialog.Builder(this).setTitle(getString(R.string.sign_in_onedrive)).setMessage(getString(R.string.device_code_instructions, code)).setNegativeButton(getString(R.string.cancel_sign_in)){_,_->vm.command("cancel_login")}.setNeutralButton(getString(R.string.copy_device_code)){_,_->(getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.microsoft_code),code));showLoginAgain(code,url)}.setPositiveButton(getString(R.string.open_sign_in)){_,_->openLink(url);showLoginAgain(code,url)}.setOnCancelListener { vm.command("cancel_login") }.show() }
            "commit_login"->action("commit_login")
            "login_done"->{loginDialog?.dismiss();loginDialog=null}

        }
    }
    private fun pasteClipboardImage() {
        val target=vm.state.value.selected?:return
        lifecycleScope.launch {
            try {
                val manager=getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val clip=manager.primaryClip?:error(getString(R.string.clipboard_no_image))
                val uri=clip.getItemAt(0).uri?:error(getString(R.string.clipboard_no_image))
                require(uri.scheme=="content") { getString(R.string.invalid_image_uri) }
                val source=withContext(Dispatchers.IO) {
                    val mime=contentResolver.getType(uri).orEmpty();require(mime in setOf("image/png","image/jpeg","image/webp","image/gif","image/bmp")) { getString(R.string.clipboard_no_supported_image) }
                    val bytes=contentResolver.openInputStream(uri)!!.use { it.readBytesBounded(8*1024*1024) }
                    "data:$mime;base64,"+android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP)
                }
                if(target==vm.state.value.selected)js("window.cnote.insertImage(${JSONObject.quote(source)})")
            }catch(t:Exception) { toast(t.message?:getString(R.string.paste_failed)) }
        }
    }
    private fun renderUpdate(state:UpdateState) {
        updateBanner.visibility=if(state.stage in listOf(UpdateStage.DOWNLOADING,UpdateStage.READY))View.VISIBLE else View.GONE
        updateBanner.text=if(state.stage==UpdateStage.READY)getString(R.string.update_ready, state.version) else getString(R.string.update_progress, state.progress)
        updateMessage?.text=listOf(getString(R.string.current_version, BuildConfig.VERSION_NAME),state.version.takeIf { it.isNotEmpty() }?.let { getString(R.string.new_version, it) },state.notes.takeIf { it.isNotEmpty() },state.message.takeIf { it.isNotEmpty() }).filterNotNull().joinToString("\n\n")
        updateProgress?.apply { visibility=if(state.stage==UpdateStage.DOWNLOADING)View.VISIBLE else View.GONE;progress=state.progress }
        updateDialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.text=when(state.stage){UpdateStage.READY->getString(R.string.install_update);UpdateStage.FAILED,UpdateStage.IDLE->getString(R.string.check_again);else->getString(R.string.continue_background)}
    }
    private fun showUpdateDialog() {
        if(updateDialog?.isShowing==true)return
        val contents=column().apply { setPadding(dp(24),dp(8),dp(24),dp(8)) }
        updateMessage=label("",14f).apply { gravity=Gravity.TOP };contents.addView(updateMessage)
        updateProgress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply { max=100 };contents.addView(updateProgress,LinearLayout.LayoutParams(-1,dp(24)))
        updateDialog=AlertDialog.Builder(this).setTitle(getString(R.string.app_update)).setView(ScrollView(this).apply { addView(contents) }).setNegativeButton(getString(R.string.later),null).setPositiveButton(getString(R.string.check_updates),null).create().apply {
            setOnDismissListener { updateDialog=null;updateMessage=null;updateProgress=null }
            show();getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                when(app.updater.state.value.stage) {
                    UpdateStage.READY->{dismiss();action("install_update")}
                    UpdateStage.FAILED,UpdateStage.IDLE->app.updater.checkForUpdate(true)
                    else->dismiss()
                }
            }
        }
        renderUpdate(app.updater.state.value)
    }
    private fun installUpdate() {
        if (!BuildConfig.SIDELOAD_UPDATES) return
        if(app.updater.state.value.stage!=UpdateStage.READY){showUpdateDialog();return}
        if(!packageManager.canRequestPackageInstalls()) {
            vm.pendingInstall=true
            try { installPermission.launch(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:$packageName"))) }
            catch(_:Exception){vm.pendingInstall=false;toast(getString(R.string.update_permission_failed))}
            return
        }
        lifecycleScope.launch {
            try { val intent=app.updater.installIntent();startActivity(intent) }
            catch(_:Exception){toast(getString(R.string.install_update_failed_retry))}
        }
    }
    override fun onResume() {
        super.onResume()
        if(BuildConfig.SIDELOAD_UPDATES && ::updateBanner.isInitialized) {
            val state=app.updater.state.value
            if(state.stage==UpdateStage.READY&&vm.promptedUpdate!=state.id){vm.promptedUpdate=state.id;showUpdateDialog()}
        }
    }
    private fun checkForUpdate() {
        if (BuildConfig.SIDELOAD_UPDATES) {
            app.updater.checkForUpdate(true)
            showUpdateDialog()
        }
    }
    private fun showLoginAgain(code:String,url:String) { effect(JSONObject().put("type","login_code").put("code",code).put("url",url)) }
    private fun openLink(value:String) { try { val uri=Uri.parse(value);require(uri.scheme in listOf("https","http","mailto"));startActivity(Intent(Intent.ACTION_VIEW,uri)) }catch(t:Exception){toast(getString(R.string.no_link_handler))} }
    private fun toast(message:String)=Toast.makeText(this,message,Toast.LENGTH_LONG).show()
    override fun onStop() { if(ready)js("window.cnote.flushAll()");if(sharedVm.ready)featureJs("cnoteMobile.flush()");super.onStop() }
    override fun onSaveInstanceState(outState:Bundle) { outState.putInt("workspace",workspace);outState.putBoolean("editor_visible",editorVisible);vm.state.value.selected?.let { outState.putString("note_id",it) };super.onSaveInstanceState(outState) }
    override fun onDestroy() {
        featureFileCallback?.onReceiveValue(null);featureFileCallback=null
        loginDialog?.dismiss();updateDialog?.dismiss()
        web?.let { view->
            (view.parent as? ViewGroup)?.removeView(view)
            if(isChangingConfigurations)(view.context as MutableContextWrapper).baseContext=applicationContext
            else { vm.editorView=null;vm.editorReady=false;queued.clear();view.removeJavascriptInterface("Android");view.destroy() }
        }
        sharedVm.web?.let { view->
            (view.parent as? ViewGroup)?.removeView(view)
            view.webChromeClient=null;view.webViewClient=WebViewClient()
            if(!isChangingConfigurations)view.removeJavascriptInterface("cnoteHost")
            (view.context as MutableContextWrapper).baseContext=applicationContext
        }
        super.onDestroy()
    }
    internal fun editorForTest()=web
    internal fun sharedWebForTest()=sharedVm.web
    private inner class NotesAdapter(private val click:(Summary)->Unit):ListAdapter<Summary,NoteHolder>(object:DiffUtil.ItemCallback<Summary>(){override fun areItemsTheSame(a:Summary,b:Summary)=a.id==b.id;override fun areContentsTheSame(a:Summary,b:Summary)=a==b}) {
        init { setHasStableIds(true) }
        override fun getItemId(position:Int)=java.util.UUID.fromString(getItem(position).id).mostSignificantBits
        override fun onCreateViewHolder(parent:ViewGroup,viewType:Int):NoteHolder {
            val container=row().apply { background=round(paper);setPadding(dp(16),dp(16),dp(14),dp(16));layoutParams=RecyclerView.LayoutParams(-1,dp(92)).apply { bottomMargin=dp(8) } }
            container.addView(label(0xf444.toChar().toString(),25f,blue).apply { typeface=font },LinearLayout.LayoutParams(dp(44),-1))
            val texts=column();val title=label("",17f).apply { typeface=Typeface.DEFAULT_BOLD;maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END };val detail=label("",12f,muted).apply { maxLines=1 };texts.addView(title,LinearLayout.LayoutParams(-1,0,1f));texts.addView(detail,LinearLayout.LayoutParams(-1,0,1f));container.addView(texts,LinearLayout.LayoutParams(0,-1,1f));return NoteHolder(container,title,detail)
        }
        override fun onBindViewHolder(holder:NoteHolder,position:Int) { val n=getItem(position);holder.title.text=n.title;holder.detail.text=dates.format(Date(n.modified))+" · "+if(n.conflict)getString(R.string.sync_conflict) else if(n.dirty)getString(R.string.saved_locally) else getString(R.string.synced);holder.itemView.setOnClickListener { click(n) };holder.itemView.setOnLongClickListener { action("delete",JSONObject().put("id",n.id).put("title",n.title));true } }
    }
    private class NoteHolder(view:View,val title:TextView,val detail:TextView):RecyclerView.ViewHolder(view)
    companion object {
        const val EDITOR_URL="https://appassets.androidplatform.net/assets/editor/index.html"
        internal const val FEATURE_HOST_STYLE_JS="(()=>{let s=document.getElementById('cnote-android-host-style');if(!s){s=document.createElement('style');s.id='cnote-android-host-style';document.head.appendChild(s);}s.textContent='#trello-tool .trello-header h1,#reminders-tool .rem-heading h1{display:none!important}';})()"
    }
}
internal fun java.io.InputStream.readBytesBounded(max:Int):ByteArray { val output=java.io.ByteArrayOutputStream();val buffer=ByteArray(16384);while(true){val count=read(buffer);if(count<0)break;require(output.size()+count<=max){AppStrings.get(R.string.image_max_size_mb,"Images can be up to %1\$d MB.",max/1024/1024)};output.write(buffer,0,count)};return output.toByteArray() }
