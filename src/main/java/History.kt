package app.simy.study

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.google.firebase.firestore.*
import java.text.DateFormat
import java.util.Date

private data class NewsEntry(val id:String,val at:Long,val title:String,val body:String,val code:Long?,val url:String?)

@Composable internal fun HistoryButton(){
    var open by remember { mutableStateOf(false) }
    TextButton(onClick={open=true}){
        Icon(Icons.Rounded.History,null,Modifier.size(19.dp))
        Spacer(Modifier.width(7.dp))
        Text("Announcement history")
    }
    if(open) HistoryDialog {open=false}
}

@Composable private fun HistoryDialog(close:()->Unit){
    val ctx=LocalContext.current
    val prefs=remember {ctx.getSharedPreferences("announcement_history",0)}
    var hidden by remember { mutableStateOf(prefs.getStringSet("hidden",emptySet()).orEmpty().toSet()) }
    var cutoff by remember { mutableLongStateOf(prefs.getLong("cleared",0)) }
    var records by remember {mutableStateOf(emptyList<NewsEntry>())}
    var state by remember {mutableStateOf("Loading…")}
    var pending by remember {mutableStateOf<List<NewsEntry>>(emptyList())}
    var clear by remember {mutableStateOf(false)}
    var retry by remember {mutableIntStateOf(0)}
    val format=remember {DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT)}
    DisposableEffect(retry){
        val listener=FirebaseFirestore.getInstance().collection("simyHistory")
            .orderBy("at",Query.Direction.DESCENDING).limit(100)
            .addSnapshotListener(MetadataChanges.INCLUDE){ snapshot,error ->
                if(error!=null){state="Couldn’t sync. Tap to retry.";return@addSnapshotListener}
                records=snapshot?.documents.orEmpty().mapNotNull { d->
                    NewsEntry(d.id,d.getTimestamp("at")?.toDate()?.time ?: return@mapNotNull null,
                        d.getString("title") ?: return@mapNotNull null,
                        d.getString("body") ?: return@mapNotNull null,
                        d.getLong("code"),d.getString("link"))
                }
                state=if(snapshot?.metadata?.isFromCache==true)"Saved on device" else ""
            }
        onDispose {listener.remove()}
    }
    val visible=records.filter { it.at>cutoff && it.id !in hidden }
    Dialog(onDismissRequest=close){
        Column(Modifier.fillMaxWidth().heightIn(max=560.dp)
            .background(Color(0xff141522),RoundedCornerShape(28.dp)).glass().padding(18.dp)){
            Label("Announcement history",19,true)
            Label("Latest 100 · Changes only affect this device",12,c=soft)
            if(state.isNotEmpty())TextButton({retry++}){Text(state)}
            if(visible.isEmpty() && state.isEmpty()){
                Spacer(Modifier.height(28.dp))
                Label("No announcements yet",15,true,lavender)
                Spacer(Modifier.height(24.dp))
            }
            LazyColumn(Modifier.weight(1f,fill=false).fillMaxWidth().animateContentSize(),
                verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=12.dp)){
                items(visible,key={it.id}){entry->
                    Column(Modifier.animateItem().fillMaxWidth()
                        .background(Color.White.copy(.065f),RoundedCornerShape(20.dp)).padding(14.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Column(Modifier.weight(1f)){
                                Label(format.format(Date(entry.at)),11,c=lavender)
                                Label(entry.title,16,true)
                            }
                            IconButton({clear=false;pending=listOf(entry)}){
                                Icon(Icons.Rounded.DeleteOutline,"Delete "+entry.title,tint=soft)
                            }
                        }
                        Label(entry.body,14,c=soft)
                        if(entry.code!=null){
                            val versionLabel="v1.${(entry.code-1).coerceAtLeast(0)}"
                            if(entry.code>BuildConfig.VERSION_CODE && entry.url!=null && allowedLink(entry.url)){
                                TextButton({runCatching {ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(entry.url)))}
                                    .onFailure{android.widget.Toast.makeText(ctx,"No browser available",0).show()}}){
                                    Text("Download "+versionLabel)
                                }
                            }else Label(versionLabel,12,c=lavender)
                        }
                    }
                }
            }
            HorizontalDivider(color=Color.White.copy(.12f))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                TextButton({clear=true;pending=visible},enabled=visible.isNotEmpty()){Text("Clear all",color=if(visible.isEmpty())soft else Color(0xffffb4ad))}
                TextButton(close){Text("Done")}
            }
        }
    }
    if(pending.isNotEmpty())AlertDialog(onDismissRequest={pending=emptyList()},
        title={Text(if(clear)"Clear history?" else "Delete announcement?")},
        text={Text(if(clear)"Remove all past announcements from this device? Other users keep their history."
            else "Remove “"+pending.first().title+"” from this device?")},
        dismissButton={TextButton({pending=emptyList()}){Text("Cancel")}},
        confirmButton={TextButton({
            if(clear){
                cutoff=pending.maxOf {it.at}
                hidden=emptySet()
                prefs.edit().putLong("cleared",cutoff).remove("hidden").apply()
            }else{
                hidden=hidden+pending.first().id
                prefs.edit().putStringSet("hidden",hidden).apply()
            }
            pending=emptyList()
        }){Text(if(clear)"Clear all" else "Delete")}})
}
