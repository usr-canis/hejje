package com.canis.hejje.ui.share

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.canis.hejje.domain.DriveWave
import com.canis.hejje.domain.DriveWave.Kind
import com.canis.hejje.ui.components.piece

/** The same line on paper: from [x] on, [width] wide, around [y]. */
fun drawWave(canvas: android.graphics.Canvas, parts: List<DriveWave.Part>, x: Float, y: Float, width: Float, accent: Color, quiet: Color) {
    val widths = DriveWave.widths(parts, width, 26f, 6f)
    var at = x
    parts.forEachIndexed { i, p -> waveMark(canvas, p.kind, at, at + widths[i], y, accent, quiet, small = false); at += widths[i] }
}

/** One part of it, or its mark in the list of what they mean. */
fun waveMark(canvas: android.graphics.Canvas, kind: Kind, from: Float, to: Float, y: Float, accent: Color, quiet: Color, small: Boolean = true) =
    CanvasDrawScope().draw(Density(.8f), LayoutDirection.Ltr, Canvas(canvas), Size(to, 2 * y)) { piece(kind, from, to, accent, quiet, small) }
