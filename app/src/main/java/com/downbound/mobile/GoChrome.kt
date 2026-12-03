package com.downbound.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Balanced slots keep the title centered even when only one action exists. */
@Composable
internal fun GoSheetHeader(title:String,onClose:()->Unit,onBack:(()->Unit)?=null,enabled:Boolean=true) {
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.width(48.dp),contentAlignment=Alignment.Center) {
            if(onBack!=null) IconButton(onClick=onBack,enabled=enabled) {
                DirectionalIcon(DownboundIcons.ArrowLeft,tr("Back"))
            }
        }
        Text(tr(title),modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,
            textAlign=TextAlign.Center,maxLines=2,overflow=TextOverflow.Ellipsis)
        Box(Modifier.width(48.dp),contentAlignment=Alignment.Center) {
            IconButton(onClick=onClose,enabled=enabled) {
                Box(Modifier.size(30.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center) {
                    Icon(Icons.Filled.Close,tr("Close"),Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
internal fun GoEmptyState(title:String,message:String,icon:ImageVector,modifier:Modifier=Modifier,scrollable:Boolean=true) {
    Box(modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        Column(Modifier.widthIn(max=320.dp).then(if(scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(horizontal=24.dp,vertical=32.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Icon(icon,null,Modifier.size(32.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
            Text(tr(title),style=MaterialTheme.typography.titleLarge,textAlign=TextAlign.Center)
            if(message.isNotBlank()) Text(tr(message),style=MaterialTheme.typography.bodyMedium,
                color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=TextAlign.Center)
        }
    }
}

/** Only real, running transfer progress interpolates. Compose applies the system motion scale. */
@Composable
internal fun GoTransferProgress(progress:Float,active:Boolean,determinate:Boolean=true) {
    val target=progress.coerceIn(0f,1f)
    val displayed=if(active && determinate) {
        val animated by animateFloatAsState(targetValue=target,animationSpec=tween(220),label="Transfer progress")
        animated
    } else target
    val track=Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
    if(determinate) {
        LinearProgressIndicator(progress={displayed},modifier=track,
            color=if(active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            trackColor=MaterialTheme.colorScheme.surfaceVariant)
    } else {
        // Unknown length has no invented percentage or repeating motion, including while paused.
        Box(track.background(MaterialTheme.colorScheme.surfaceVariant).semantics {
            progressBarRangeInfo=ProgressBarRangeInfo.Indeterminate
        })
    }
}

/** Keep paired controls readable instead of squeezing translated labels at large font sizes. */
@Composable
internal fun GoAdaptivePair(first:@Composable (Modifier)->Unit,second:@Composable (Modifier)->Unit) {
    val fontScale=LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if(maxWidth/fontScale<260.dp) {
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        } else {
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        }
    }
}
