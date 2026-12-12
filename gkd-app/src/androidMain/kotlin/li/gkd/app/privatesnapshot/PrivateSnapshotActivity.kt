package li.gkd.app.privatesnapshot

import android.app.Activity
import android.app.AlertDialog
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import android.view.WindowManager
import android.widget.*
import java.io.File
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

class PrivateSnapshotActivity : Activity() {
    private val scope=MainScope()
    private lateinit var panel: LinearLayout
    private lateinit var status: TextView
    private lateinit var selection: Spinner
    private lateinit var preview: TextView
    private lateinit var image: ImageView
    private lateinit var includeImage: CheckBox
    private lateinit var includeText: CheckBox
    private lateinit var redact: EditText
    private lateinit var transport: PrivateSnapshotTransport
    private var records=emptyList<File>()
    private var current: File?=null
    private var data: JSONObject?=null
    private var busy=false
    private var previewPage=0
    private val pageSize=100
    private val uploads get()=getSharedPreferences("private_snapshot_uploads",MODE_PRIVATE)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        transport=PrivateSnapshotTransport(this)
        panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(24,24,24,24) }
        val scroll=ScrollView(this).apply { addView(panel) }
        setContentView(scroll)
        panel.addView(TextView(this).apply { text="Private Snapshots"; textSize=24f })
        status=TextView(this).apply { text="Saved locally. Upload only after review." }; panel.addView(status)
        button("Pair this device") { task { val r=transport.request("pair"); "Pairing code: "+r.getString("pairingCode")+" (valid for 60 min). Send this code to the account operator." } }
        button("Check pairing") { task { if(transport.request("status").optBoolean("authorized")) "Device paired." else "Not paired." } }
        selection=Spinner(this); panel.addView(selection)
        includeText=CheckBox(this).apply { text="Include visible node text and descriptions"; isChecked=true }; panel.addView(includeText)
        redact=EditText(this).apply { hint="Redact exact text (one term per line)"; maxLines=3 }; panel.addView(redact)
        includeImage=CheckBox(this).apply { text="Include screenshot (optional)"; isChecked=false }; panel.addView(includeImage)
        button("Upload Private Snapshot") { confirmUpload() }
        button("Delete uploaded copy") {
            val f=current ?: return@button
            val id=uploads.getString(f.name,null) ?: run { status.text="No uploaded copy recorded."; return@button }
            AlertDialog.Builder(this).setMessage("Delete the remote copy?").setNegativeButton("Cancel",null).setPositiveButton("Delete"){_,_->
                task { check(transport.request("delete",JSONObject().put("snapshotId",id)).optBoolean("ok")); uploads.edit().remove(f.name).apply(); "Remote copy deleted." }
            }.show()
        }
        button("Delete local snapshot") {
            if(busy)return@button
            val f=current ?: return@button
            AlertDialog.Builder(this).setMessage("Delete local snapshot? This does not delete a remote copy.").setNegativeButton("Cancel",null).setPositiveButton("Delete"){_,_->
                PrivateSnapshotStorage.delete(f); reload()
            }.show()
        }
        button("Refresh snapshots") { if(!busy)reload() }
        image=ImageView(this).apply { adjustViewBounds=true; maxHeight=650 }; panel.addView(image)
        val pages=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        pages.addView(Button(this).apply { text="Previous nodes";setOnClickListener{if(previewPage>0){previewPage--;renderPreview()}} },LinearLayout.LayoutParams(0,-2,1f))
        pages.addView(Button(this).apply { text="Next nodes";setOnClickListener{if((previewPage+1)*pageSize<(data?.optJSONArray("nodes")?.length()?:0)){previewPage++;renderPreview()}} },LinearLayout.LayoutParams(0,-2,1f))
        panel.addView(pages)
        preview=TextView(this).apply { textSize=12f; setTextIsSelectable(true) }; panel.addView(preview)
        selection.onItemSelectedListener=object: android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) { show(null) }
            override fun onItemSelected(parent: AdapterView<*>?,view: android.view.View?,position:Int,id:Long) { show(records.getOrNull(position)) }
        }
        reload()
    }
    private fun button(label:String, action:()->Unit){panel.addView(Button(this).apply{text=label;setOnClickListener{if(!busy)action()}})}
    private fun reload(){
        PrivateSnapshotStorage.prune(this)
        records=PrivateSnapshotStorage.records(this)
        selection.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,records.map{f->
            val pkg=runCatching{JSONObject(f.readText()).optString("appId")}.getOrDefault("Unknown")
            pkg+" — "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(f.lastModified()))
        })
        show(records.firstOrNull())
    }
    private fun show(f:File?){
        current=f; data=f?.let{runCatching{JSONObject(it.readText())}.getOrNull()}
        includeImage.isChecked=false; includeText.isChecked=true; redact.setText("")
        image.setImageDrawable(null)
        val img=f?.let{PrivateSnapshotStorage.image(it)}
        includeImage.isEnabled=img?.isFile==true
        if(img?.isFile==true) image.setImageBitmap(BitmapFactory.decodeFile(img.absolutePath))
        previewPage=0
        renderPreview()
    }
    private fun renderPreview(){
        val f=current
        val d=data
        preview.text=if(d==null) "No snapshots. Add the Capture Private Snapshot tile and tap it while viewing an app." else {
            val nodes=d.optJSONArray("nodes")?:JSONArray()
            buildString {
                append(d.optString("appId")).append(" — ").append(nodes.length()).append(" nodes; page ").append(previewPage+1).append("/").append(maxOf(1,(nodes.length()+pageSize-1)/pageSize)).append("\n")
                val uploaded=f?.let{uploads.getString(it.name,null)}
                if(uploaded!=null)append("Remote snapshot: ").append(uploaded).append("\n")
                for(i in previewPage*pageSize until minOf(nodes.length(),(previewPage+1)*pageSize)){
                    val n=nodes.optJSONObject(i)?:continue; val a=n.optJSONObject("attr")?:continue
                    append(" ".repeat(a.optInt("depth").coerceIn(0,16))).append("#").append(n.optInt("id")).append(" ").append(a.optString("name")).append(" ").append(a.optString("vid")).append(" ").append(a.optString("text")).append(" ").append(a.optString("desc")).append("\n")
                }
                append("Use Previous/Next nodes to review the entire tree.")
            }
        }
    }
    private fun confirmUpload(){
        val f=current ?: return
        val original=data ?: return
        if(uploads.contains(f.name)){status.text="Delete the previous remote copy before uploading again.";return}
        val terms=redact.text.toString().lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.toList()
        val wantImage=includeImage.isChecked
        if(wantImage&&terms.isNotEmpty()){status.text="Text redaction does not redact images. Uncheck screenshot before uploading.";return}
        val wantText=includeText.isChecked
        if(wantImage&&!wantText){status.text="Screenshot may contain text. Uncheck screenshot first.";return}
        AlertDialog.Builder(this).setTitle("Upload privately?")
            .setMessage("Send this snapshot to your private Cloudflare account for 24 hours. "+if(wantImage)"Screenshot included." else "No screenshot included.")
            .setNegativeButton("Cancel",null).setPositiveButton("Upload"){_,_->
                task {
                    val copy=JSONObject(original.toString())
                    val nodes=copy.getJSONArray("nodes")
                    for(i in 0 until nodes.length()){
                        val a=nodes.getJSONObject(i).getJSONObject("attr")
                        for(field in listOf("text","desc")){
                            if(!wantText)a.put(field,JSONObject.NULL)
                            else if(!a.isNull(field)){var s=a.optString(field);for(term in terms)s=s.replace(term,"[redacted]");a.put(field,s)}
                        }
                    }
                    if(wantImage){val img=PrivateSnapshotStorage.image(f);check(img.isFile);copy.put("screenshotJpegBase64",Base64.encodeToString(img.readBytes(),Base64.NO_WRAP))}
                    val result=transport.request("upload",copy)
                    val id=result.getString("snapshotId")
                    uploads.edit().putString(f.name,id).apply()
                    "Uploaded privately. Snapshot ID: "+id
                }
            }.show()
    }
    private fun task(block:()->String){
        if(busy)return
        busy=true;status.text="Working…"
        scope.launch{
            try{status.text=withContext(Dispatchers.IO){block()}}
            catch(e:CancellationException){throw e}
            catch(_:Exception){status.text="Request failed. Check pairing or network; local snapshots are unchanged."}
            finally{busy=false}
        }
    }
    override fun onDestroy(){scope.cancel();super.onDestroy()}
}
