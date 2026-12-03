package com.downbound.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal fun goQualityLabel(h:Int)=h.toString()+"p"

@Composable internal fun GoOptionRow(label:String,value:String,click:()->Unit) {
    Surface(onClick=click,shape=RoundedCornerShape(10.dp),color=MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=12.dp,vertical=8.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
            Text(value,modifier=Modifier.weight(1.6f),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=androidx.compose.ui.text.style.TextAlign.End,maxLines=3,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            DirectionalIcon(DownboundIcons.Chevron,null,Modifier.size(16.dp))
        }
    }
}

@Composable internal fun GoQualityPicker(qualities:List<Int>,formats:List<GoMediaFormat>,selected:Int,exact:GoMediaFormat?,choose:(Int,GoMediaFormat?)->Unit,close:()->Unit) {
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxWidth(.92f).widthIn(max=460.dp),shape=RoundedCornerShape(20.dp),color=MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                GoSheetHeader("Quality",close)
                LazyColumn(Modifier.heightIn(max=400.dp),contentPadding=PaddingValues(bottom=6.dp)) {
                    item(key="best"){
                        Row(Modifier.fillMaxWidth().heightIn(min=56.dp).selectable(selected==0 && exact==null,role=Role.RadioButton,onClick={choose(0,null)}),verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(start=4.dp)){
                                Text(tr("Best available"),style=MaterialTheme.typography.titleMedium)
                                Text(tr("Engine selects the format"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            RadioButton(selected==0 && exact==null,onClick=null)
                        }
                        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                    }
                    items(formats.size,key={"fmt-"+formats[it].key},contentType={"format"}) { i ->
                        val f=formats[i]
                        val parts=listOf(GoMediaFormats.codecLabel(f.videoCodec),GoMediaFormats.codecLabel(f.audioCodec).ifBlank{tr("Separate audio")},if(f.bitrateKbps>0)f.bitrateKbps.toString()+" kbps" else "",
                            if(f.fps>0)java.text.DecimalFormat("0.#").format(f.fps)+" fps" else "").filter{it.isNotBlank()}
                        Row(Modifier.fillMaxWidth().heightIn(min=64.dp).selectable(exact?.key==f.key,role=Role.RadioButton,onClick={choose(f.height,f)}).padding(vertical=8.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f).padding(start=4.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                                Text(f.dimensions+" · "+f.container.uppercase(java.util.Locale.ROOT)+(if(f.separateAudio)" · "+tr("Video stream") else ""),style=MaterialTheme.typography.titleMedium)
                                Text(parts.joinToString(" · "),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                if(f.bytes>0)Text((if(f.estimated)"~" else "")+formatBytes(f.bytes)+(if(f.separateAudio)" · "+tr("Video only") else ""),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            RadioButton(exact?.key==f.key,onClick=null)
                        }
                        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                    }
                    val remaining=qualities.filter{h->formats.none{it.height==h} || (selected==h && exact==null)}
                    items(remaining.size,key={"height-"+remaining[it]}) { i ->
                        val h=remaining[i]
                        Row(Modifier.fillMaxWidth().heightIn(min=52.dp).selectable(exact==null && selected==h,role=Role.RadioButton,onClick={choose(h,null)}),verticalAlignment=Alignment.CenterVertically){
                            Column(Modifier.weight(1f).padding(start=4.dp)){
                                Text(goQualityLabel(h),style=MaterialTheme.typography.titleMedium)
                                if(formats.any{it.height==h})Text(tr("Automatic format"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            RadioButton(exact==null && selected==h,onClick=null)
                        }
                    }
                }
                if(formats.any{it.separateAudio})Text(tr("Video streams are combined with audio. Sizes shown are for the listed source stream."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.padding(bottom=6.dp))
            }
        }
    }
}

@Composable internal fun GoSubtitlePicker(tracks:List<GoSubtitle>,selected:Set<GoSubtitle>,change:(Set<GoSubtitle>)->Unit,close:()->Unit) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(0) }
    val visible=remember(tracks,query,filter) {
        tracks.filter{(filter==0 || it.automatic==(filter==2)) && (it.name.contains(query.trim(),true)||it.code.contains(query.trim(),true))}
    }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxWidth(.92f).widthIn(max=440.dp).heightIn(max=560.dp),shape=RoundedCornerShape(22.dp),color=MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(tr("Subtitles"),Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    Text(selected.size.toString()+" "+tr("Selected"),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedTextField(query,{query=it},singleLine=true,placeholder={Text(tr("Search languages"))},modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    listOf("All","Original","Auto-generated").forEachIndexed { index,label ->
                        FilterChip(filter==index,{filter=index},label={Text(tr(label),style=MaterialTheme.typography.labelSmall)})
                    }
                }
                HorizontalDivider()
                LazyColumn(Modifier.weight(1f,fill=false).heightIn(max=300.dp),contentPadding=PaddingValues(bottom=4.dp)) {
                    items(visible.size,key={i->visible[i].code+":"+visible[i].automatic},contentType={"subtitle"}) { i->
                        val track=visible[i]
                        val checked=track in selected
                        Row(Modifier.fillMaxWidth().heightIn(min=52.dp).toggleable(checked,role=Role.Checkbox,onValueChange={yes->change(if(yes) selected+track else selected-track)}),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            Checkbox(checked,onCheckedChange=null)
                            Column(Modifier.weight(1f)) {
                                Text(track.name,style=MaterialTheme.typography.bodyMedium)
                                Text(track.code+" - "+tr(if(track.automatic)"Auto-generated" else "Original"),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if(visible.isEmpty())item(key="empty"){Text(tr("No languages found"),Modifier.padding(12.dp),style=MaterialTheme.typography.bodySmall)}
                }
                HorizontalDivider()
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick={change(emptySet())},enabled=selected.isNotEmpty()){Text(tr("Clear all"))}
                    Button(onClick=close,modifier=Modifier.weight(1f).heightIn(min=48.dp),shape=RoundedCornerShape(12.dp)){Text(tr("Done"))}
                }
            }
        }
    }
}
