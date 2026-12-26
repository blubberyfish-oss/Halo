package com.yogeshpaliyal.halo.ui

import android.os.Build
import android.util.LruCache
import androidx.annotation.PluralsRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.graphics.drawable.toBitmap
import com.yogeshpaliyal.halo.R
import com.yogeshpaliyal.halo.data.AppEntry
import com.yogeshpaliyal.halo.data.BubbleSize
import com.yogeshpaliyal.halo.data.HoldDelay
import com.yogeshpaliyal.halo.data.IconShapes
import com.yogeshpaliyal.halo.data.Prefs
import com.yogeshpaliyal.halo.data.RecentWindow
import com.yogeshpaliyal.halo.data.TapAction
import com.yogeshpaliyal.halo.overlay.BubbleCharacter
import com.yogeshpaliyal.halo.overlay.BubblePalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Quantity string ("1 app" / "3 apps") in the current language. */
@Composable
fun plural(@PluralsRes id: Int, count: Int): String =
    LocalContext.current.resources.getQuantityString(id, count, count)

/** Rendered icons, so scrolling back or reopening a sheet shows them instantly. */
private val iconBitmaps = LruCache<String, ImageBitmap>(400)

/**
 * The app's icon as a bitmap, rendered in the background. Null for the first frame or two
 * while it loads; [AppIcon] shows a placeholder meanwhile.
 */
@Composable
fun rememberIcon(app: AppEntry): ImageBitmap? {
    val context = LocalContext.current
    val styleVersion = IconShapes.version
    val style = remember(styleVersion) { IconShapes.style(context).cacheKey }
    val cacheKey = remember(app.key, app.label, app.children, style) {
        app.key + "|" + app.label + "|" + app.children.joinToString(",") { it.key } + "#" + style
    }
    val bitmap = remember(cacheKey) { mutableStateOf(iconBitmaps.get(cacheKey)) }
    LaunchedEffect(cacheKey) {
        if (bitmap.value == null) {
            bitmap.value = withContext(Dispatchers.Default) {
                val icon = app.iconLoader()
                synchronized(icon) { icon.toBitmap(128, 128).asImageBitmap() }
            }.also { iconBitmaps.put(cacheKey, it) }
        }
    }
    return bitmap.value
}

/** App icon with a soft placeholder while it loads. */
@Composable
fun AppIcon(app: AppEntry, size: Dp, alpha: Float = 1f) {
    val bitmap = rememberIcon(app)
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = Modifier.size(size), alpha = alpha)
    } else {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
    }
}

// --- Hero: on/off switch plus a live preview of the menu ---------------------------------

@Composable
fun HeroCard(
    running: Boolean,
    canOverlay: Boolean,
    favorites: List<AppEntry>,
    onToggle: (Boolean) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (running) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        shape = RoundedCornerShape(28.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 20.dp, top = 20.dp, bottom = 20.dp),
            ) {
                Text(
                    stringResource(if (running) R.string.hero_on else R.string.hero_off),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    when {
                        !canOverlay -> stringResource(R.string.hero_need_overlay)
                        running -> stringResource(R.string.hero_running)
                        else -> stringResource(R.string.hero_off_hint)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Switch(checked = running, onCheckedChange = onToggle)
            }
            RadialPreview(
                favorites = favorites.map { rememberIcon(it) },
                modifier = Modifier
                    .width(170.dp)
                    .height(250.dp),
            )
        }
    }
}

/** A miniature of the real menu: bubble on the right, favourites inside, recents outside. */
@Composable
fun RadialPreview(favorites: List<ImageBitmap?>, modifier: Modifier = Modifier) {
    val band = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)
    val emptySlot = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    val recent = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f)
    val bubble = MaterialTheme.colorScheme.primary
    val bubbleRing = MaterialTheme.colorScheme.primaryContainer
    val bubbleDot = MaterialTheme.colorScheme.onPrimary

    Canvas(modifier) {
        val cx = size.width - 26.dp.toPx()
        val cy = size.height / 2f
        val inner = 64.dp.toPx()
        val outer = 108.dp.toPx()
        val icon = 26.dp.toPx()
        val span = 160f

        fun slot(radius: Float, i: Int, count: Int): Offset {
            val step = span / count
            val angle = Math.toRadians((180f + span / 2f - (i + 0.5f) * step).toDouble())
            return Offset(cx + radius * cos(angle).toFloat(), cy + radius * sin(angle).toFloat())
        }

        listOf(inner, outer).forEach { r ->
            drawArc(
                color = band,
                startAngle = 180f - span / 2f - 4f,
                sweepAngle = span + 8f,
                useCenter = false,
                topLeft = Offset(cx - r, cy - r),
                size = Size(2 * r, 2 * r),
                style = Stroke(width = icon + 12.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        repeat(Prefs.MAX_RECENTS) { i ->
            drawCircle(recent, radius = icon / 2f * 0.85f, center = slot(outer, i, Prefs.MAX_RECENTS))
        }
        repeat(Prefs.MAX_FAVORITES) { i ->
            val c = slot(inner, i, Prefs.MAX_FAVORITES)
            val image = favorites.getOrNull(i)
            if (image != null) {
                drawImage(
                    image,
                    dstOffset = IntOffset((c.x - icon / 2f).toInt(), (c.y - icon / 2f).toInt()),
                    dstSize = IntSize(icon.toInt(), icon.toInt()),
                )
            } else {
                drawCircle(emptySlot, radius = icon / 2f * 0.85f, center = c, style = Stroke(1.5.dp.toPx()))
            }
        }
        val b = 20.dp.toPx()
        drawCircle(bubble, radius = b, center = Offset(cx, cy))
        drawCircle(bubbleRing, radius = b * 0.58f, center = Offset(cx, cy), style = Stroke(b * 0.12f))
        drawCircle(bubbleDot, radius = b * 0.18f, center = Offset(cx, cy))
    }
}

// --- Setup checklist -----------------------------------------------------------------------

data class SetupStep(
    val title: String,
    val body: String,
    val done: Boolean,
    val restrictedHelp: (() -> Unit)? = null,
    val onGrant: () -> Unit,
)

@Composable
fun SetupCard(steps: List<SetupStep>) {
    val done = steps.count { it.done }
    Card(shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(
                    stringResource(R.string.setup_progress, done, steps.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { done.toFloat() / steps.size },
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape),
            )
            steps.forEachIndexed { index, step ->
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StepBadge(number = index + 1, done = step.done)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(step.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            step.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!step.done) {
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(onClick = step.onGrant) { Text(stringResource(R.string.allow)) }
                    }
                }
                val openAppInfo = step.restrictedHelp
                if (!step.done && openAppInfo != null) {
                    RestrictedHint(onOpenAppInfo = openAppInfo)
                }
            }
        }
    }
}

@Composable
private fun StepBadge(number: Int, done: Boolean) {
    Box(
        Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(
                if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (done) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = stringResource(R.string.done),
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(18.dp),
            )
        } else {
            Text("$number", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun RestrictedHint(onOpenAppInfo: () -> Unit) {
    Column(
        Modifier
            .padding(start = 46.dp, top = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(12.dp),
    ) {
        Text(
            stringResource(R.string.restricted_title),
            style = MaterialTheme.typography.labelLarge,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.restricted_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(
            onClick = onOpenAppInfo,
            contentPadding = PaddingValues(horizontal = 0.dp),
        ) { Text(stringResource(R.string.open_app_info)) }
    }
}

// --- Favourites: six ordered slots, hold and drag to reorder ----------------------------

private const val COLUMNS = 3

@Composable
fun FavoritesCard(
    favorites: List<AppEntry>,
    onAdd: () -> Unit,
    onRemove: (AppEntry) -> Unit,
    onMove: (index: Int, delta: Int) -> Unit,
    onSwap: (from: Int, to: Int) -> Unit,
    onEditFolder: (AppEntry) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val gapPx = with(LocalDensity.current) { 10.dp.toPx() }
    var slotSize by remember { mutableStateOf(IntSize.Zero) }
    var dragIndex by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }

    val count by rememberUpdatedState(favorites.size)
    val swap by rememberUpdatedState(onSwap)

    fun targetIndex(): Int {
        if (dragIndex < 0 || slotSize == IntSize.Zero || count == 0) return -1
        val col = dragIndex % COLUMNS + (dragOffset.x / (slotSize.width + gapPx)).roundToInt()
        val row = dragIndex / COLUMNS + (dragOffset.y / (slotSize.height + gapPx)).roundToInt()
        return (row.coerceAtLeast(0) * COLUMNS + col.coerceIn(0, COLUMNS - 1))
            .coerceIn(0, count - 1)
    }

    Card(shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.favourites), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.favourites_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onAdd) { Text(stringResource(R.string.edit)) }
            }
            Spacer(Modifier.height(14.dp))
            val target = targetIndex()
            (0 until Prefs.MAX_FAVORITES).chunked(COLUMNS).forEach { row ->
                Row(
                    Modifier.zIndex(if (dragIndex in row) 1f else 0f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    row.forEach { index ->
                        val app = favorites.getOrNull(index)
                        val dragging = index == dragIndex
                        Box(
                            Modifier
                                .weight(1f)
                                .zIndex(if (dragging) 1f else 0f)
                                .onSizeChanged { slotSize = it }
                                .graphicsLayer {
                                    if (dragging) {
                                        translationX = dragOffset.x
                                        translationY = dragOffset.y
                                        scaleX = 1.06f
                                        scaleY = 1.06f
                                        shadowElevation = 12.dp.toPx()
                                        shape = slotShape
                                        clip = true
                                    }
                                },
                        ) {
                            if (app != null) {
                                FilledSlot(
                                    app = app,
                                    position = index + 1,
                                    isDropTarget = dragIndex >= 0 && !dragging && index == target,
                                    canMoveUp = index > 0,
                                    canMoveDown = index < favorites.lastIndex,
                                    onMove = { delta -> onMove(index, delta) },
                                    onRemove = { onRemove(app) },
                                    onEdit = if (app.isFolder) ({ onEditFolder(app) }) else null,
                                    dragModifier = Modifier.pointerInput(app.key, index) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                dragIndex = index
                                                dragOffset = Offset.Zero
                                            },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                dragOffset += amount
                                            },
                                            onDragEnd = {
                                                val to = targetIndex()
                                                if (to >= 0 && to != dragIndex) swap(dragIndex, to)
                                                dragIndex = -1
                                                dragOffset = Offset.Zero
                                            },
                                            onDragCancel = {
                                                dragIndex = -1
                                                dragOffset = Offset.Zero
                                            },
                                        )
                                    },
                                )
                            } else {
                                EmptySlot(onAdd)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

private val slotShape = RoundedCornerShape(20.dp)

@Composable
private fun FilledSlot(
    app: AppEntry,
    position: Int,
    isDropTarget: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    onEdit: (() -> Unit)?,
    dragModifier: Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        Column(
            Modifier
                .fillMaxWidth()
                .height(108.dp)
                .clip(slotShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(
                    width = 2.dp,
                    color = if (isDropTarget) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shape = slotShape,
                )
                .then(dragModifier)
                .clickable { menuOpen = true }
                .padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AppIcon(app, 44.dp, alpha = if (app.available) 1f else 0.4f)
            Spacer(Modifier.height(6.dp))
            Text(
                app.label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            if (app.isWork) {
                Spacer(Modifier.height(4.dp))
                WorkTag(paused = !app.available)
            }
            if (app.isFolder) {
                Text(
                    plural(R.plurals.folder_apps, app.children.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            "$position",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 10.dp, top = 6.dp),
        )
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            shape = RoundedCornerShape(20.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            if (onEdit != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.folder_edit)) },
                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                    onClick = { menuOpen = false; onEdit() },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.move_earlier)) },
                leadingIcon = { Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = null) },
                enabled = canMoveUp,
                onClick = { menuOpen = false; onMove(-1) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.move_later)) },
                leadingIcon = { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null) },
                enabled = canMoveDown,
                onClick = { menuOpen = false; onMove(1) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                onClick = { menuOpen = false; onRemove() },
            )
        }
    }
}

@Composable
private fun EmptySlot(onAdd: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(108.dp)
            .clip(slotShape)
            .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, slotShape)
            .clickable(onClick = onAdd),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.Add,
            contentDescription = stringResource(R.string.add_favourite),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// --- Gestures: two fixed, three configurable --------------------------------------------

private fun tapIcon(action: TapAction) = when (action) {
    TapAction.PREVIOUS_APP -> SettingIcons.Previous
    TapAction.SECOND_APP -> SettingIcons.BeforeLast
    TapAction.OPEN_APP -> SettingIcons.Apps
    TapAction.OPEN_MENU -> SettingIcons.Menu
    TapAction.NOTHING -> SettingIcons.NoAction
}

private fun delayIcon(delay: HoldDelay) = when (delay) {
    HoldDelay.SHORT -> SettingIcons.Bolt
    HoldDelay.MEDIUM -> SettingIcons.Timer
    HoldDelay.LONG -> SettingIcons.Hourglass
}

private fun sizeIcon(size: BubbleSize) = when (size) {
    BubbleSize.TINY -> SettingIcons.DotTiny
    BubbleSize.SMALL -> SettingIcons.DotSmall
    BubbleSize.MEDIUM -> SettingIcons.DotMedium
    BubbleSize.LARGE -> SettingIcons.DotLarge
}

@Composable
fun GesturesCard(
    tapAction: TapAction,
    holdDelay: HoldDelay,
    haptics: Boolean,
    onTapAction: (TapAction) -> Unit,
    doubleTapAction: TapAction,
    onDoubleTapAction: (TapAction) -> Unit,
    tapApp: AppEntry?,
    doubleTapApp: AppEntry?,
    onChooseTapApp: () -> Unit,
    onChooseDoubleTapApp: () -> Unit,
    onHoldDelay: (HoldDelay) -> Unit,
    onHaptics: (Boolean) -> Unit,
    brightnessSlider: Boolean,
    onBrightnessSlider: (Boolean) -> Unit,
    volumeSlider: Boolean,
    onVolumeSlider: (Boolean) -> Unit,
    volumeOnTop: Boolean,
    onVolumeOnTop: (Boolean) -> Unit,
) {
    val res = LocalContext.current.resources
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HintCard(
                SettingIcons.Hold,
                stringResource(R.string.gesture_hold_title),
                stringResource(R.string.gesture_hold_body),
                Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            HintCard(
                SettingIcons.Drag,
                stringResource(R.string.gesture_drag_title),
                stringResource(R.string.gesture_drag_body),
                Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }

        SettingsGroup(stringResource(R.string.group_tap_actions)) {
            ChoiceRow(
                icon = SettingIcons.Tap,
                title = stringResource(R.string.gesture_tap_title),
                value = tapAction,
                options = TapAction.entries,
                label = { res.getString(it.labelRes) },
                detail = { tapDetail(res, it, tapApp) },
                optionIcon = ::tapIcon,
                onSelect = onTapAction,
            )
            if (tapAction == TapAction.OPEN_APP) GestureAppRow(tapApp, onChooseTapApp)
            ChoiceRow(
                icon = SettingIcons.DoubleTap,
                title = stringResource(R.string.gesture_double_title),
                value = doubleTapAction,
                options = TapAction.entries,
                label = { res.getString(it.labelRes) },
                detail = { tapDetail(res, it, doubleTapApp) },
                optionIcon = ::tapIcon,
                onSelect = onDoubleTapAction,
            )
            if (doubleTapAction == TapAction.OPEN_APP) GestureAppRow(doubleTapApp, onChooseDoubleTapApp)
        }

        SettingsGroup(stringResource(R.string.group_hold)) {
            ChoiceRow(
                icon = SettingIcons.Timer,
                title = stringResource(R.string.hold_delay),
                value = holdDelay,
                options = HoldDelay.entries,
                label = { res.getString(it.labelRes) },
                detail = { res.getString(R.string.unit_ms, it.millis.toInt()) },
                optionIcon = ::delayIcon,
                onSelect = onHoldDelay,
            )
            SwitchRow(
                SettingIcons.Haptics,
                stringResource(R.string.haptics),
                stringResource(R.string.haptics_body),
                haptics,
                onHaptics,
            )
        }

        SettingsGroup(stringResource(R.string.group_dial_sliders)) {
            SwitchRow(
                SettingIcons.Brightness,
                stringResource(R.string.brightness_slider),
                stringResource(R.string.brightness_slider_body),
                brightnessSlider,
                onBrightnessSlider,
            )
            SwitchRow(
                SettingIcons.Volume,
                stringResource(R.string.volume_slider),
                stringResource(R.string.volume_slider_body),
                volumeSlider,
                onVolumeSlider,
            )
            if (brightnessSlider && volumeSlider) {
                SwitchRow(
                    SettingIcons.Swap,
                    stringResource(R.string.volume_on_top),
                    stringResource(R.string.volume_on_top_body),
                    volumeOnTop,
                    onVolumeOnTop,
                )
            }
        }
    }
}

enum class BubbleSection {
    APPEARANCE,
    BASICS,
}

@Composable
fun BubbleCard(
    section: BubbleSection,
    character: BubbleCharacter,
    onCharacter: (BubbleCharacter) -> Unit,
    palette: BubblePalette,
    onPalette: (BubblePalette) -> Unit,
    animations: Boolean,
    onAnimations: (Boolean) -> Unit,
    reactions: Boolean,
    onReactions: (Boolean) -> Unit,
    customImage: android.graphics.Bitmap?,
    onPickPhoto: () -> Unit,
    accessory: com.yogeshpaliyal.halo.overlay.Accessory,
    switches: Int,
    onAccessory: (com.yogeshpaliyal.halo.overlay.Accessory) -> Unit,
    size: BubbleSize,
    onSize: (BubbleSize) -> Unit,
    opacity: Float,
    onOpacity: (Float) -> Unit,
    tuck: Boolean,
    onTuck: (Boolean) -> Unit,
    dual: Boolean,
    onDual: (Boolean) -> Unit,
    dualWideOnly: Boolean,
    onDualWideOnly: (Boolean) -> Unit,
    hideFullscreen: Boolean,
    onHideFullscreen: (Boolean) -> Unit,
    hiddenAppsCount: Int,
    hasUsage: Boolean,
    onChooseHiddenApps: () -> Unit,
    dots: Boolean,
    dotsAccess: Boolean,
    onDots: (Boolean) -> Unit,
) {
    when (section) {
        BubbleSection.APPEARANCE -> Card(shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(vertical = 12.dp)) {
                Text(
                    stringResource(R.string.style_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                Spacer(Modifier.height(10.dp))
                CharacterRow(character, palette, onCharacter, customImage, onPickPhoto)
                Spacer(Modifier.height(10.dp))
                PaletteRow(palette, onPalette)
                if (character != BubbleCharacter.CLASSIC) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        stringResource(R.string.accessories_title),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                    Text(
                        plural(R.plurals.accessories_progress, switches),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    AccessoryRow(character, palette, customImage, accessory, switches, onAccessory)
                    SwitchRow(
                        SettingIcons.Sparkle,
                        stringResource(R.string.animations_title),
                        stringResource(R.string.animations_body),
                        animations,
                        onAnimations,
                    )
                    SwitchRow(
                        SettingIcons.Mood,
                        stringResource(R.string.reactions_title),
                        stringResource(R.string.reactions_body),
                        reactions,
                        onReactions,
                    )
                }
            }
        }

        BubbleSection.BASICS -> BubbleBasics(
            size, onSize, opacity, onOpacity, tuck, onTuck, dual, onDual, dualWideOnly, onDualWideOnly,
            hideFullscreen, onHideFullscreen,
            hiddenAppsCount, hasUsage, onChooseHiddenApps, dots, dotsAccess, onDots,
        )
    }
}

@Composable
private fun BubbleBasics(
    size: BubbleSize,
    onSize: (BubbleSize) -> Unit,
    opacity: Float,
    onOpacity: (Float) -> Unit,
    tuck: Boolean,
    onTuck: (Boolean) -> Unit,
    dual: Boolean,
    onDual: (Boolean) -> Unit,
    dualWideOnly: Boolean,
    onDualWideOnly: (Boolean) -> Unit,
    hideFullscreen: Boolean,
    onHideFullscreen: (Boolean) -> Unit,
    hiddenAppsCount: Int,
    hasUsage: Boolean,
    onChooseHiddenApps: () -> Unit,
    dots: Boolean,
    dotsAccess: Boolean,
    onDots: (Boolean) -> Unit,
) {
    val res = LocalContext.current.resources
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsGroup(stringResource(R.string.group_look)) {
            ChoiceRow(
                icon = SettingIcons.Size,
                title = stringResource(R.string.size),
                value = size,
                options = BubbleSize.entries,
                label = { res.getString(it.labelRes) },
                detail = { res.getString(R.string.unit_dp, it.dp) },
                optionIcon = ::sizeIcon,
                onSelect = onSize,
            )
            SettingRow(
                SettingIcons.Opacity,
                stringResource(R.string.opacity),
                stringResource(R.string.opacity_body),
            ) {
                Text(
                    stringResource(R.string.unit_percent, (opacity * 100).roundToInt()),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = opacity,
                onValueChange = onOpacity,
                valueRange = 0.3f..1f,
                steps = 6,
                modifier = Modifier.padding(start = RowTextIndent, end = 20.dp),
            )
        }

        SettingsGroup(stringResource(R.string.group_position)) {
            SwitchRow(
                SettingIcons.Edge,
                stringResource(R.string.tuck_bubble),
                stringResource(R.string.tuck_bubble_body),
                tuck,
                onTuck,
            )
            SwitchRow(
                SettingIcons.BothEdges,
                stringResource(R.string.dual_bubble),
                stringResource(R.string.dual_bubble_body),
                dual,
                onDual,
            )
            if (dual) {
                SwitchRow(
                    SettingIcons.Tablet,
                    stringResource(R.string.dual_bubble_wide_only),
                    stringResource(R.string.dual_bubble_wide_only_body),
                    dualWideOnly,
                    onDualWideOnly,
                )
            }
        }

        SettingsGroup(stringResource(R.string.group_auto_hide)) {
            SwitchRow(
                SettingIcons.Fullscreen,
                stringResource(R.string.hide_fullscreen),
                stringResource(R.string.hide_fullscreen_body),
                hideFullscreen,
                onHideFullscreen,
            )
            ActionRow(
                SettingIcons.Apps,
                stringResource(R.string.hide_in_apps),
                when {
                    !hasUsage -> stringResource(R.string.hide_in_needs_usage)
                    hiddenAppsCount == 0 -> stringResource(R.string.hide_in_pick)
                    else -> plural(R.plurals.hidden_in_apps, hiddenAppsCount)
                },
                enabled = hasUsage,
                onClick = onChooseHiddenApps,
            )
        }

        SettingsGroup(stringResource(R.string.group_notifications)) {
            val dotsOn = dots && dotsAccess
            SwitchRow(
                SettingIcons.Dots,
                stringResource(R.string.dots_title),
                if (dots && !dotsAccess) stringResource(R.string.dots_need_access) else stringResource(R.string.dots_body),
                dotsOn,
                onDots,
            )
        }
    }
}

@Composable
fun RecentsCard(
    showRecents: Boolean,
    onShowRecents: (Boolean) -> Unit,
    hiddenCount: Int,
    hasUsage: Boolean,
    onChooseHidden: () -> Unit,
    recentCount: Int,
    onRecentCount: (Int) -> Unit,
    recentWindow: RecentWindow,
    onRecentWindow: (RecentWindow) -> Unit,
    hideClosed: Boolean,
    onHideClosed: (Boolean) -> Unit,
) {
    val res = LocalContext.current.resources
    Card(shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(vertical = 8.dp)) {
            SwitchRow(
                SettingIcons.Apps,
                stringResource(R.string.show_recents),
                stringResource(
                    when {
                        !showRecents -> R.string.show_recents_off
                        hasUsage -> R.string.recents_hint
                        else -> R.string.recents_need_usage
                    },
                ),
                showRecents,
                onShowRecents,
            )
            if (showRecents) {
                ChoiceRow(
                    icon = SettingIcons.Menu,
                    title = stringResource(R.string.recent_count_title),
                    value = recentCount,
                    options = (1..Prefs.MAX_RECENTS).toList(),
                    label = { it.toString() },
                    detail = { res.getQuantityString(R.plurals.recent_count_detail, it, it) },
                    optionIcon = { SettingIcons.Menu },
                    onSelect = onRecentCount,
                )
                ChoiceRow(
                    icon = SettingIcons.History,
                    title = stringResource(R.string.recent_window_title),
                    value = recentWindow,
                    options = RecentWindow.entries,
                    label = { res.getString(it.labelRes) },
                    detail = { res.getString(R.string.recent_window_detail, res.getString(it.labelRes)) },
                    optionIcon = { SettingIcons.History },
                    onSelect = onRecentWindow,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    SwitchRow(
                        SettingIcons.Closed,
                        stringResource(R.string.hide_closed_title),
                        stringResource(R.string.hide_closed_body),
                        hideClosed,
                        onHideClosed,
                    )
                }
                ActionRow(
                    SettingIcons.NoAction,
                    stringResource(R.string.hide_recents_title),
                    when (hiddenCount) {
                        0 -> stringResource(R.string.hide_recents_none)
                        else -> plural(R.plurals.hide_recents_count, hiddenCount)
                    },
                    onClick = onChooseHidden,
                )
            }
        }
    }
}

@Composable
fun ActionTag() {
    Text(
        stringResource(R.string.tag_action),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
fun WorkTag(paused: Boolean) {
    Text(
        stringResource(if (paused) R.string.tag_work_paused else R.string.tag_work),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
fun PrivateSpaceNote() {
    Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.Top) {
        Icon(
            Icons.Rounded.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(R.string.private_space_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun tapDetail(res: android.content.res.Resources, action: TapAction, app: AppEntry?): String =
    if (action == TapAction.OPEN_APP && app != null) res.getString(R.string.tap_opens, app.label)
    else res.getString(action.descriptionRes)

@Composable
private fun GestureAppRow(app: AppEntry?, onChoose: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onChoose)
            .padding(start = RowTextIndent, end = 20.dp, top = 2.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (app != null) {
            AppIcon(app, 28.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(
            app?.label ?: stringResource(R.string.gesture_app_none),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        TextButton(onClick = onChoose) {
            Text(stringResource(if (app == null) R.string.choose else R.string.gesture_app_change))
        }
    }
}
