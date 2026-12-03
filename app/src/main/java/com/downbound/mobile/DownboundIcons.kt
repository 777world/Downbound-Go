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