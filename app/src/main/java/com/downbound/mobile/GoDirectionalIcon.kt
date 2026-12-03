package com.downbound.mobile
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
@Composable
internal fun DirectionalIcon(imageVector:ImageVector,contentDescription:String?,modifier:Modifier=Modifier,tint:Color=LocalContentColor.current) {
    val rtl=LocalLayoutDirection.current==LayoutDirection.Rtl
    Icon(imageVector,contentDescription,modifier.graphicsLayer { scaleX=if(rtl) -1f else 1f },tint=tint)
}
