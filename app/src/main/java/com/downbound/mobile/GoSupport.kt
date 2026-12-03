package com.downbound.mobile

import androidx.core.content.edit

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal object GoSupportPolicy {
    const val DAY=86400000L
    fun due(enabled:Boolean,last:Long,now:Long,visits:Int,downloads:Int,opened:Boolean):Boolean =
        enabled && (last==0L || (now>=last && now-last>=(if(opened) 7 else 2)*DAY && visits>=3 && downloads>=5))
}

internal object GoSupportUsage {
    const val PAYPAL="https://www.paypal.com/paypalme/aceevisuals"
    private val lock=Any()
    private fun prefs(c:Context)=c.applicationContext.getSharedPreferences("go_support_local",0)
    fun enabled(c:Context)=prefs(c).getBoolean("enabled",true)
    fun setEnabled(c:Context,value:Boolean) { prefs(c).edit { putBoolean("enabled",value) } }
    fun visit(c:Context)=synchronized(lock) {
        val p=prefs(c);val now=System.currentTimeMillis()
        if(now-p.getLong("lastVisit",0)>=1800000L) p.edit().putLong("lastVisit",now)
            .putInt("visits",(p.getInt("visits",0)+1).coerceAtMost(1000)).apply()
    }
    fun completed(c:Context)=synchronized(lock) {
        val p=prefs(c);p.edit { putInt("downloads",(p.getInt("downloads",0)+1).coerceAtMost(10000)) }
    }
    fun claim(c:Context,allowRepeat:Boolean=true):Boolean=synchronized(lock) {
        val p=prefs(c);val now=System.currentTimeMillis()
        if(!allowRepeat && p.getLong("lastShown",0)!=0L)return@synchronized false
        if(!GoSupportPolicy.due(enabled(c),p.getLong("lastShown",0),now,p.getInt("visits",0),p.getInt("downloads",0),p.getBoolean("opened",false)))return@synchronized false
        p.edit { putLong("lastShown",now).putInt("visits",0).putInt("downloads",0) }
        true
    }
    fun open(c:Context) {
        runCatching {
            c.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(PAYPAL)))
            synchronized(lock) { prefs(c).edit { putBoolean("opened",true).putLong("lastShown",System.currentTimeMillis()).putInt("downloads",0).putInt("visits",0) } }
        }.onFailure { android.widget.Toast.makeText(c,trText(c,"No browser available"),android.widget.Toast.LENGTH_SHORT).show() }
    }
}

@Composable
internal fun GoSupportDialog(dark:Boolean,onDismiss:()->Unit) {
    val c=LocalContext.current
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(
            modifier=Modifier.padding(horizontal=24.dp).widthIn(max=320.dp).fillMaxWidth(),
            shape=RoundedCornerShape(24.dp),
            color=MaterialTheme.colorScheme.surface,
            border=BorderStroke(1.dp,MaterialTheme.colorScheme.outline),
            tonalElevation=0.dp
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal=22.dp,vertical=24.dp),
                horizontalAlignment=Alignment.CenterHorizontally
            ) {
                Image(
                    painterResource(if(dark) R.drawable.go_mark_white else R.drawable.go_mark_black),
                    contentDescription=null,modifier=Modifier.size(42.dp)
                )
                Spacer(Modifier.height(16.dp))
                Text(tr("Thanks for being here."),style=MaterialTheme.typography.titleLarge.copy(
                    fontSize=21.sp,lineHeight=29.sp,fontWeight=FontWeight.SemiBold
                ),textAlign=TextAlign.Center)
                Spacer(Modifier.height(9.dp))
                Text(tr("Enjoying Downbound Go? If you\u2019d like, you can help us keep building it."),
                    style=MaterialTheme.typography.bodyMedium,
                    color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=TextAlign.Center)
                Spacer(Modifier.height(22.dp))
                Button(
                    onClick={onDismiss();GoSupportUsage.open(c)},
                    modifier=Modifier.fillMaxWidth().heightIn(min=50.dp),
                    shape=RoundedCornerShape(13.dp),
                    contentPadding=PaddingValues(horizontal=12.dp,vertical=12.dp)
                ) {
                    Icon(painterResource(R.drawable.ic_paypal_monochrome),null,Modifier.size(19.dp))
                    Spacer(Modifier.width(9.dp))
                    Text(tr("Support via PayPal"),textAlign=TextAlign.Center,style=MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick=onDismiss,
                    modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),
                    colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.onSurfaceVariant)
                ) { Text(tr("Maybe later"),style=MaterialTheme.typography.labelLarge) }
            }
        }
    }
}
