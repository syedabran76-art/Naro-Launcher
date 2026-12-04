package com.narostudios.launcher.ui.customize

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/**
 * Flat front-view preview drawn straight from the skin texture (nearest-neighbour, no 3D).
 * Layout units are skin texels; a 16-wide, 32-tall figure.
 */
@Composable
fun SkinFrontPreview(skin: ImageBitmap, slim: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().aspectRatio(1f)) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val s = minOf(size.width / 20f, size.height / 34f)           // pixels per texel
            val ox = (size.width - 16 * s) / 2f
            val oy = (size.height - 32 * s) / 2f
            val arm = if (slim) 3 else 4
            fun part(sx: Int, sy: Int, sw: Int, sh: Int, dx: Float, dy: Float) =
                drawTexels(skin, sx, sy, sw, sh, ox + dx * s, oy + dy * s, s)
            // base layer
            part(8, 8, 8, 8, 4f, 0f)                 // head
            part(20, 20, 8, 12, 4f, 8f)              // torso
            part(44, 20, arm, 12, (4 - arm).toFloat(), 8f)       // right arm (viewer's left)
            part(36, 52, arm, 12, 12f, 8f)           // left arm
            part(4, 20, 4, 12, 4f, 20f)              // right leg
            part(20, 52, 4, 12, 8f, 20f)             // left leg
            // second layer (hat, jacket, sleeves, pants)
            part(40, 8, 8, 8, 4f, 0f)
            part(20, 36, 8, 12, 4f, 8f)
            part(44, 36, arm, 12, (4 - arm).toFloat(), 8f)
            part(52, 52, arm, 12, 12f, 8f)
            part(4, 36, 4, 12, 4f, 20f)
            part(4, 52, 4, 12, 8f, 20f)
        }
    }
}

/** Back view of a cape texture: the 10x16 face at (1,1), scaled by the texture's resolution. */
@Composable
fun CapeBackPreview(cape: ImageBitmap, modifier: Modifier = Modifier) {
    Canvas(modifier.aspectRatio(10f / 16f)) {
        val k = (cape.width / 64).coerceAtLeast(1)                       // 22x17 capes are not previewed at scale
        if (cape.width == 22) return@Canvas
        drawImage(cape, IntOffset(1 * k, 1 * k), IntSize(10 * k, 16 * k), IntOffset.Zero,
            IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.None)
    }
}

private fun DrawScope.drawTexels(img: ImageBitmap, sx: Int, sy: Int, sw: Int, sh: Int, x: Float, y: Float, s: Float) {
    if (sx + sw > img.width || sy + sh > img.height) return
    drawImage(
        img, IntOffset(sx, sy), IntSize(sw, sh),
        IntOffset(x.toInt(), y.toInt()), IntSize((sw * s).toInt(), (sh * s).toInt()),
        filterQuality = FilterQuality.None,
    )
}
