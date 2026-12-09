package com.downbound.mobile

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object DownboundIcons {
    val Download: ImageVector = ImageVector.Builder(
        name = "Download",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(12f, 3f)
            verticalLineTo(15f)
            moveTo(7f, 10f)
            lineTo(12f, 15f)
            lineTo(17f, 10f)
            moveTo(4f, 20f)
            horizontalLineTo(20f)
        }
    }.build()

    val Folder: ImageVector = ImageVector.Builder(
        name = "Folder",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(3f, 7f)
            horizontalLineTo(9.5f)
            lineTo(11.5f, 9f)
            horizontalLineTo(21f)
            verticalLineTo(18f)
            horizontalLineTo(3f)
            close()
            moveTo(3f, 7f)
            verticalLineTo(5f)
            horizontalLineTo(9f)
            lineTo(11f, 7f)
        }
    }.build()

    val Clipboard: ImageVector = ImageVector.Builder(
        name = "Clipboard",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(8f, 5f)
            horizontalLineTo(5f)
            verticalLineTo(21f)
            horizontalLineTo(19f)
            verticalLineTo(5f)
            horizontalLineTo(16f)
            moveTo(9f, 3f)
            horizontalLineTo(15f)
            verticalLineTo(7f)
            horizontalLineTo(9f)
            close()
            moveTo(9f, 11f)
            horizontalLineTo(15f)
            moveTo(9f, 15f)
            horizontalLineTo(15f)
        }
    }.build()

    val Link: ImageVector = ImageVector.Builder(
        name = "Link",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(9.5f, 14.5f)
            lineTo(7.5f, 16.5f)
            lineTo(5.5f, 16.5f)
            lineTo(4f, 15f)
            lineTo(4f, 13f)
            lineTo(9f, 8f)
            lineTo(11f, 8f)
            lineTo(12f, 9f)
            moveTo(14.5f, 9.5f)
            lineTo(16.5f, 7.5f)
            lineTo(18.5f, 7.5f)
            lineTo(20f, 9f)
            lineTo(20f, 11f)
            lineTo(15f, 16f)
            lineTo(13f, 16f)
            lineTo(12f, 15f)
            moveTo(9f, 12f)
            lineTo(15f, 12f)
        }
    }.build()
    private fun strokeIcon(name:String, draw:androidx.compose.ui.graphics.vector.PathBuilder.()->Unit):ImageVector =
        ImageVector.Builder(name,24.dp,24.dp,24f,24f).apply {
            path(fill=null,stroke=SolidColor(Color.Black),strokeLineWidth=1.8f,strokeLineCap=StrokeCap.Round,strokeLineJoin=StrokeJoin.Round,pathBuilder=draw)
        }.build()
    val Translate=strokeIcon("Language") {
        moveTo(3f,5.5f);horizontalLineTo(13f)
        moveTo(8f,2.5f);verticalLineTo(5.5f)
        moveTo(11f,5.5f);curveTo(10.4f,10f,7.8f,13.3f,3f,15.5f)
        moveTo(5.2f,8f);curveTo(6.1f,10.7f,8f,12.7f,10.5f,14f)
        moveTo(12f,21f);lineTo(16.5f,10f);lineTo(21f,21f)
        moveTo(13.8f,17f);horizontalLineTo(19.2f)
    }
    val Eye=strokeIcon("Show recent") {
        moveTo(2.5f,12f);curveTo(5f,7.5f,8f,5.8f,12f,5.8f)
        curveTo(16f,5.8f,19f,7.5f,21.5f,12f)
        curveTo(19f,16.5f,16f,18.2f,12f,18.2f)
        curveTo(8f,18.2f,5f,16.5f,2.5f,12f);close()
        moveTo(12f,9f);curveTo(13.66f,9f,15f,10.34f,15f,12f)
        curveTo(15f,13.66f,13.66f,15f,12f,15f)
        curveTo(10.34f,15f,9f,13.66f,9f,12f)
        curveTo(9f,10.34f,10.34f,9f,12f,9f);close()
    }
    val EyeOff=strokeIcon("Hide recent") {
        moveTo(3f,3f);lineTo(21f,21f)
        moveTo(9.7f,6.1f);curveTo(14.7f,4.8f,18.7f,7.2f,21.5f,12f)
        curveTo(20.6f,13.5f,19.7f,14.6f,18.6f,15.5f)
        moveTo(6.1f,7.8f);curveTo(4.8f,8.8f,3.6f,10.1f,2.5f,12f)
        curveTo(5.4f,17f,9.9f,19.5f,14.8f,17.8f)
        moveTo(9f,11.6f);curveTo(8.8f,13.6f,10.4f,15.2f,12.4f,15f)
    }
    val Sun=strokeIcon("Light") {
        moveTo(12f,7.5f);curveTo(14.49f,7.5f,16.5f,9.51f,16.5f,12f)
        curveTo(16.5f,14.49f,14.49f,16.5f,12f,16.5f)
        curveTo(9.51f,16.5f,7.5f,14.49f,7.5f,12f)
        curveTo(7.5f,9.51f,9.51f,7.5f,12f,7.5f);close()
        moveTo(12f,2.5f);verticalLineTo(4.5f);moveTo(12f,19.5f);verticalLineTo(21.5f)
        moveTo(2.5f,12f);horizontalLineTo(4.5f);moveTo(19.5f,12f);horizontalLineTo(21.5f)
        moveTo(5.3f,5.3f);lineTo(6.7f,6.7f);moveTo(17.3f,17.3f);lineTo(18.7f,18.7f)
        moveTo(5.3f,18.7f);lineTo(6.7f,17.3f);moveTo(17.3f,6.7f);lineTo(18.7f,5.3f)
    }
    val Moon=strokeIcon("Dark") {
        moveTo(20.8f,14f)
        curveTo(17.4f,15.1f,13.6f,14.2f,11.4f,11.8f)
        curveTo(9.2f,9.4f,8.8f,6.1f,10.1f,3.2f)
        curveTo(5.9f,4.1f,3f,7.7f,3f,12.1f)
        curveTo(3f,17f,7f,21f,12f,21f)
        curveTo(16.2f,21f,19.7f,18.1f,20.8f,14f);close()
    }
    val Home=strokeIcon("Home") { moveTo(3f,10f);lineTo(12f,3f);lineTo(21f,10f);lineTo(21f,20f);lineTo(15f,20f);lineTo(15f,13f);lineTo(9f,13f);lineTo(9f,20f);lineTo(3f,20f);close() }
    val Chevron=strokeIcon("Chevron") {moveTo(9f,6f);lineTo(15f,12f);lineTo(9f,18f)}
    val ArrowRight=strokeIcon("Arrow right") {moveTo(4f,12f);horizontalLineTo(20f);moveTo(14f,6f);lineTo(20f,12f);lineTo(14f,18f)}
    val ArrowLeft=strokeIcon("Back") {moveTo(20f,12f);horizontalLineTo(4f);moveTo(10f,6f);lineTo(4f,12f);lineTo(10f,18f)}
    val Share=strokeIcon("Share") {moveTo(12f,3f);verticalLineTo(15f);moveTo(7f,8f);lineTo(12f,3f);lineTo(17f,8f);moveTo(5f,13f);verticalLineTo(21f);horizontalLineTo(19f);verticalLineTo(13f)}
    val Settings=strokeIcon("Settings") {
        moveTo(4f,6f);horizontalLineTo(9f);moveTo(15f,6f);horizontalLineTo(20f);moveTo(9f,3f);verticalLineTo(9f);horizontalLineTo(15f);verticalLineTo(3f);close()
        moveTo(4f,18f);horizontalLineTo(13f);moveTo(18f,18f);horizontalLineTo(20f);moveTo(13f,15f);verticalLineTo(21f);horizontalLineTo(18f);verticalLineTo(15f);close()
    }
    val Trash=strokeIcon("Trash") {
        moveTo(4f,7f);horizontalLineTo(20f)
        moveTo(9f,7f);verticalLineTo(4f);horizontalLineTo(15f);verticalLineTo(7f)
        moveTo(6f,7f);lineTo(7f,20f);horizontalLineTo(17f);lineTo(18f,7f)
        moveTo(10f,11f);verticalLineTo(17f);moveTo(14f,11f);verticalLineTo(17f)
    }
    val Windows=strokeIcon("Windows") {
        moveTo(3f,5f);lineTo(10.5f,4f);verticalLineTo(11f);horizontalLineTo(3f);close()
        moveTo(13f,3.7f);lineTo(21f,2.5f);verticalLineTo(11f);horizontalLineTo(13f);close()
        moveTo(3f,13f);horizontalLineTo(10.5f);verticalLineTo(20f);lineTo(3f,19f);close()
        moveTo(13f,13f);horizontalLineTo(21f);verticalLineTo(21.5f);lineTo(13f,20.3f);close()
    }
}