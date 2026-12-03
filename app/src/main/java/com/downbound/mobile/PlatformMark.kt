package com.downbound.mobile

import androidx.compose.runtime.Composable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

@Composable
fun PlatformMark(provider:String) {
    val res=when(provider.lowercase()) {
        "instagram"->R.drawable.platform_instagram
        "tiktok"->R.drawable.platform_tiktok
        "facebook"->R.drawable.platform_facebook
        "youtube"->R.drawable.platform_youtube
        "x"->R.drawable.platform_x
        "reddit"->R.drawable.platform_reddit
        "pinterest"->R.drawable.platform_pinterest
        else->null
    }
    if(res!=null) Icon(painterResource(res),contentDescription=null,modifier=Modifier.size(15.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
}
