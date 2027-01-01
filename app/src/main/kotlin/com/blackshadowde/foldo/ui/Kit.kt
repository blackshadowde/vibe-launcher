// Copyright 2027 blackshadowde
// SPDX-License-Identifier: GPL-3.0-or-later

package com.blackshadowde.foldo.ui

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.blackshadowde.foldo.R
import com.blackshadowde.foldo.data.Item
import com.blackshadowde.foldo.data.Kind
import com.blackshadowde.foldo.data.Thumbs

// ---- text

val Round =
    FontFamily(
        Font(R.font.round_medium, FontWeight.Medium),
        Font(R.font.round_semibold, FontWeight.SemiBold),
        Font(R.font.round_extrabold, FontWeight.ExtraBold),
    )

fun type(
    size: TextUnit,
    weight: FontWeight = FontWeight.Medium,
    color: Color = White,
    align: TextAlign = TextAlign.Unspecified,
) = TextStyle(
    color = color,
    fontSize = size,
    fontWeight = weight,
    fontFamily = Round,
    textAlign = align,
    lineHeight = 1.3.em,
    letterSpacing = if (size.value >= 28f) (-0.01).em else 0.em,
)

@Composable
fun Words(
    text: String,
    size: TextUnit = 15.sp,
    weight: FontWeight = FontWeight.Medium,
    color: Color = White,
    lines: Int = Int.MAX_VALUE,
    align: TextAlign = TextAlign.Unspecified,
    modifier: Modifier = Modifier,
) = BasicText(text, modifier, type(size, weight, color, align), maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
fun Title(
    text: String,
    modifier: Modifier = Modifier,
) = Words(text, 18.sp, FontWeight.ExtraBold, lines = 1, modifier = modifier)

// ---- glass

/** What lies behind a floating panel, so that the panel can show it out of focus. */
@Stable
class Behind(
    internal val layer: GraphicsLayer,
) {
    internal var at by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberBehind(): Behind {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Behind(layer) }
}

val LocalBehind = staticCompositionLocalOf<Behind?> { null }

fun Modifier.seenBy(behind: Behind): Modifier =
    onGloballyPositioned { behind.at = it.positionInWindow() }.drawWithContent {
        behind.layer.record { this@drawWithContent.drawContent() }
        drawLayer(behind.layer)
    }

private val Rim = Brush.verticalGradient(listOf(Color(0x47FFFFFF), Color(0x12FFFFFF)))

/** Plain glass, for things that lie still on the wall. */
fun Modifier.pane(
    shape: Shape,
    alpha: Float = 0.11f,
): Modifier = clip(shape).background(White.copy(alpha = alpha)).border(1.dp, Rim, shape)

/** Frosted glass, for panels under which a page scrolls. */
fun Modifier.frosted(shape: Shape): Modifier =
    composed {
        val behind = LocalBehind.current
        val ground = LocalTones.current.ground
        val soft = rememberGraphicsLayer()
        var at by remember { mutableStateOf(Offset.Zero) }
        val blurs = behind != null && Build.VERSION.SDK_INT >= 31
        onGloballyPositioned { at = it.positionInWindow() }
            .clip(shape)
            .drawBehind {
                if (behind != null && blurs) {
                    val far = 26.dp.toPx()
                    soft.renderEffect = BlurEffect(far, far, TileMode.Mirror)
                    soft.record { translate(behind.at.x - at.x, behind.at.y - at.y) { drawLayer(behind.layer) } }
                    drawLayer(soft)
                }
                drawRect(ground.copy(alpha = if (blurs) 0.5f else 0.94f))
                drawRect(White.copy(alpha = 0.06f))
            }.border(1.dp, Rim, shape)
    }

// ---- touching

/** Gives way under the finger. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.press(
    label: String? = null,
    depth: Float = 0.94f,
    onLong: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier =
    composed {
        val source = remember { MutableInteractionSource() }
        val down by source.collectIsPressedAsState()
        val scale by animateFloatAsState(if (down) depth else 1f, spring(0.5f, if (down) 1200f else Spring.StiffnessMediumLow), label = "press")
        val touch = LocalHapticFeedback.current
        graphicsLayer {
            scaleX = scale
            scaleY = scale
        }.combinedClickable(
            source,
            null,
            onClickLabel = label,
            role = Role.Button,
            onLongClick =
                onLong?.let {
                    {
                        touch.performHapticFeedback(HapticFeedbackType.LongPress)
                        it()
                    }
                },
            onClick = onClick,
        )
    }

/** The same for things that are only a picture, whose name nobody could hear otherwise. */
fun Modifier.pressIcon(
    label: String,
    depth: Float = 0.94f,
    onClick: () -> Unit,
): Modifier = press(depth = depth, onClick = onClick).semantics { contentDescription = label }

@Composable
fun RoundButton(
    sign: Sign,
    label: String,
    modifier: Modifier = Modifier,
    side: Dp = 44.dp,
    frosted: Boolean = false,
    onClick: () -> Unit,
) = Box(
    modifier.press(onClick = onClick).size(side).then(if (frosted) Modifier.frosted(CircleShape) else Modifier.pane(CircleShape)).semantics { contentDescription = label },
    contentAlignment = Alignment.Center,
) { SignIcon(sign, side * 0.5f) }

@Composable
fun WideButton(
    text: String,
    modifier: Modifier = Modifier,
    strong: Boolean = true,
    sign: Sign? = null,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    val tones = LocalTones.current
    val ink = if (strong) tones.onAccent else White
    Row(
        modifier.press(onClick = onClick).heightIn(min = 52.dp).clip(RoundedCornerShape(20.dp)).background(if (strong) tones.accent else White.copy(alpha = 0.14f)).padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) Melting(22.dp, ink) else if (sign != null) SignIcon(sign, 21.dp, ink)
        Words(text, 16.sp, FontWeight.SemiBold, ink, lines = 1)
    }
}

@Composable
fun Chip(
    text: String,
    on: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tones = LocalTones.current
    val shape = RoundedCornerShape(if (on) 13.dp else 19.dp)
    Box(
        modifier.press(onClick = onClick).height(38.dp).then(if (on) Modifier.clip(shape).background(tones.accent) else Modifier.pane(shape)).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Words(text, 14.sp, if (on) FontWeight.SemiBold else FontWeight.Medium, if (on) tones.onAccent else White, lines = 1) }
}

// ---- progress

/** A thin bar that fills. Without a [part] nobody knows how long it takes. */
@Composable
fun ThinBar(
    part: Float?,
    modifier: Modifier = Modifier,
    color: Color = LocalTones.current.accent,
) {
    val shown by animateFloatAsState(part ?: 0f, spring(1f, 90f), label = "part")
    Box(modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(0x38FFFFFF)).semantics { progressBarRangeInfo = if (part == null) ProgressBarRangeInfo.Indeterminate else ProgressBarRangeInfo(part, 0f..1f) }) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(shown.coerceIn(0f, 1f)).clip(CircleShape).background(color))
    }
}

/** The same as a ring around something round. */
@Composable
fun ThinRing(
    part: Float?,
    side: Dp,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val color = LocalTones.current.accent
    val shown by animateFloatAsState(part ?: 0f, spring(1f, 90f), label = "part")
    Box(modifier.size(side).semantics { progressBarRangeInfo = if (part == null) ProgressBarRangeInfo.Indeterminate else ProgressBarRangeInfo(part, 0f..1f) }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val line = 3.dp.toPx()
            val at = Offset(line / 2, line / 2)
            val box = Size(size.width - line, size.height - line)
            drawArc(Color(0x38FFFFFF), 0f, 360f, false, at, box, style = Stroke(line))
            if (shown > 0f) drawArc(color, -90f, 360f * shown, false, at, box, style = Stroke(line, cap = StrokeCap.Round))
        }
        content()
    }
}

// ---- pictures

val LocalThumbs = staticCompositionLocalOf<Thumbs?> { null }

@Composable
fun rememberThumb(
    item: Item?,
    side: Int = Thumbs.SMALL,
): ImageBitmap? {
    val thumbs = LocalThumbs.current
    if (thumbs == null || item == null || item.dir) return null
    var image by remember(item.path, item.modified, side) { mutableStateOf(thumbs.ready(item, side)) }
    LaunchedEffect(item.path, item.modified, side) { if (image == null) image = thumbs.of(item, side) }
    return image
}

/** A small folder of coloured glass. What is newest in it looks out at the top. */
@Composable
fun FolderIcon(
    tint: Color,
    cover: ImageBitmap?,
    width: Dp,
    modifier: Modifier = Modifier,
) {
    // Seen through the frosted front: the same picture with hardly any pixels.
    val soft = remember(cover) { cover?.let { runCatching { android.graphics.Bitmap.createScaledBitmap(it.readable(), 5, 4, true).asImageBitmap() }.getOrNull() } }
    val back = remember { Path() }
    Box(modifier.size(width, width * 0.76f)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val r = w * 0.13f
            val t = h * 0.12f
            back.reset()
            back.moveTo(0f, r)
            back.quadraticTo(0f, 0f, r, 0f)
            back.lineTo(w * 0.32f, 0f)
            back.cubicTo(w * 0.4f, 0f, w * 0.4f, t, w * 0.49f, t)
            back.lineTo(w - r, t)
            back.quadraticTo(w, t, w, t + r)
            back.lineTo(w, h - r)
            back.quadraticTo(w, h, w - r, h)
            back.lineTo(r, h)
            back.quadraticTo(0f, h, 0f, h - r)
            back.close()
            drawPath(back, tint.copy(alpha = 0.62f))
        }
        Box(Modifier.padding(start = width * 0.12f, top = width * 0.76f * 0.22f).size(width * 0.76f, width * 0.76f * 0.5f).clip(RoundedCornerShape(width * 0.06f)).background(if (cover == null) Color(0xD9FFFFFF) else Color.Transparent)) {
            if (cover != null) Image(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        val shape = RoundedCornerShape(width * 0.13f)
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(width * 0.76f * 0.6f).clip(shape).background(tint.over(Color(0xFF6A5A70))).border(1.dp, Brush.verticalGradient(0f to Color(0x80FFFFFF), 0.4f to Color(0x14FFFFFF)), shape)) {
            if (soft != null) Image(soft, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, alpha = 0.45f, filterQuality = FilterQuality.High)
            Box(Modifier.fillMaxSize().background(tint.copy(alpha = 0.55f)))
        }
    }
}

fun ImageBitmap.readable(): android.graphics.Bitmap = asAndroidBitmap().let { if (it.config == android.graphics.Bitmap.Config.HARDWARE) it.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else it }

fun signOf(kind: Kind): Sign =
    when (kind) {
        Kind.Folder -> Sign.Folder
        Kind.Photo -> Sign.Photos
        Kind.Video -> Sign.Film
        Kind.Music -> Sign.Music
        Kind.Paper, Kind.Other -> Sign.Paper
        Kind.Table -> Sign.Tiles
        Kind.Archive -> Sign.Zip
        Kind.App -> Sign.App
    }

internal fun paperOf(kind: Kind): Pair<Color, Color> =
    when (kind) {
        Kind.Paper -> Color(0xFFDCE3FD) to Color(0xFF2B49B8)
        Kind.Table -> Color(0xFFD6EFE1) to Color(0xFF1C6E4A)
        Kind.Archive -> Color(0xFFFBE7B8) to Color(0xFF7A5200)
        Kind.Music -> Color(0xFFEADDF8) to Color(0xFF6A3A9C)
        Kind.App -> Color(0xFFDDF1D6) to Color(0xFF2A6A1F)
        else -> Color(0xFFE6E9F0) to Color(0xFF44506A)
    }

/** The picture of a file, or a sheet that says what it is. */
@Composable
fun Picture(
    item: Item,
    modifier: Modifier = Modifier,
    corner: Dp = 15.dp,
    big: Boolean = false,
) {
    val image = rememberThumb(item)
    val (paper, ink) = paperOf(item.kind)
    Box(modifier.clip(RoundedCornerShape(corner)).background(if (image != null) Color.Transparent else if (item.kind == Kind.Photo || item.kind == Kind.Video) White.copy(alpha = 0.12f) else paper), contentAlignment = Alignment.Center) {
        if (image != null) {
            // Of a page the beginning says more than the middle.
            Image(image, null, Modifier.fillMaxSize(), alignment = if (item.kind == Kind.Paper) Alignment.TopCenter else Alignment.Center, contentScale = ContentScale.Crop)
            if (item.kind == Kind.Video) {
                Box(Modifier.size(if (big) 34.dp else 22.dp).clip(CircleShape).background(Color(0x8C000000)), contentAlignment = Alignment.Center) { SignIcon(Sign.Play, if (big) 17.dp else 11.dp) }
            }
        } else if (item.kind == Kind.Photo || item.kind == Kind.Video) {
            SignIcon(signOf(item.kind), if (big) 28.dp else 21.dp, Soft)
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SignIcon(signOf(item.kind), if (big) 28.dp else 21.dp, ink)
                if (big && item.extension.length in 1..5) Words(item.extension.uppercase(), 11.sp, FontWeight.ExtraBold, ink, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** One line in a list. */
@Composable
fun ItemRow(
    item: Item,
    note: String,
    modifier: Modifier = Modifier,
    chosen: Boolean? = null,
    end: @Composable () -> Unit = {},
) = Row(modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    if (item.dir) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { FolderIcon(tintOf(item.name), null, 42.dp) } else Picture(item, Modifier.size(48.dp))
    Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
        Words(item.name, 15.sp, FontWeight.SemiBold, lines = 1)
        if (item.line != null) Words(item.line.trim(), 14.sp, lines = 2, modifier = Modifier.padding(vertical = 2.dp))
        Words(note, 13.sp, color = Soft, lines = 1)
    }
    if (chosen != null) Tick(chosen)
    end()
}

@Composable
fun Tick(
    on: Boolean,
    modifier: Modifier = Modifier,
) {
    val tones = LocalTones.current
    val size by animateFloatAsState(if (on) 1f else 0f, spring(0.5f, Spring.StiffnessMedium), label = "tick")
    Box(modifier.size(26.dp).clip(CircleShape).background(Color(0x33000000)).border(1.5.dp, if (on) Color.Transparent else Color(0x99FFFFFF), CircleShape), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = size
                    scaleY = size
                }.background(tones.accent, CircleShape),
            contentAlignment = Alignment.Center,
        ) { SignIcon(Sign.Check, 16.dp, tones.onAccent) }
    }
}

/** Remembers where something is on the screen, for pages that grow out of it. */
class Spot {
    var rect: Rect? = null
}

fun Modifier.spot(spot: Spot): Modifier = onGloballyPositioned { spot.rect = it.boundsInWindow() }

@Composable
fun Gap(size: Dp) = Spacer(Modifier.size(size))

@Composable
fun GapWide(size: Dp) = Spacer(Modifier.width(size))
