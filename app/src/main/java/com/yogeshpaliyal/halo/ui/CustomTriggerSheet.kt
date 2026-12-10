package com.yogeshpaliyal.halo.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.yogeshpaliyal.halo.data.AppRepository
import com.yogeshpaliyal.halo.data.IconPackManager
import com.yogeshpaliyal.halo.overlay.HaloService
import com.yogeshpaliyal.halo.overlay.RadialMenuView
import com.yogeshpaliyal.halo.service.HaloAccessibilityService
import kotlin.math.roundToInt

private fun isSystemAutoBrightnessOn(context: Context): Boolean = runCatching {
    Settings.System.getInt(
        context.contentResolver,
        Settings.System.SCREEN_BRIGHTNESS_MODE,
    ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
}.getOrDefault(false)

private fun setSystemAutoBrightness(context: Context, enabled: Boolean): Boolean {
    if (!Settings.System.canWrite(context)) {
        val intent = Intent(
            Settings.ACTION_MANAGE_WRITE_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return false
    }
    return runCatching {
        Settings.System.putInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            if (enabled) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
            else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
        )
        true
    }.getOrDefault(false)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomTriggerSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(AppRepository.CUSTOM_PREFS, Context.MODE_PRIVATE) }
    val iconPacks = remember { IconPackManager(context).getInstalledIconPacks() }

    var autoBrightness by remember {
        mutableStateOf(isSystemAutoBrightnessOn(context))
    }
    var showHubTime by remember {
        mutableStateOf(prefs.getBoolean(RadialMenuView.KEY_HUB_SHOW_TIME, true))
    }
    var showHubDate by remember {
        mutableStateOf(prefs.getBoolean(RadialMenuView.KEY_HUB_SHOW_DATE, true))
    }
    var showHubBattery by remember {
        mutableStateOf(prefs.getBoolean(RadialMenuView.KEY_HUB_SHOW_BATTERY, true))
    }
    var isRectangle by remember {
        mutableStateOf(prefs.getBoolean(HaloService.KEY_TRIGGER_RECTANGLE, true))
    }
    var widthDp by remember {
        mutableFloatStateOf(prefs.getFloat(HaloService.KEY_TRIGGER_WIDTH_DP, 14f))
    }
    var heightDp by remember {
        mutableFloatStateOf(prefs.getFloat(HaloService.KEY_TRIGGER_HEIGHT_DP, 84f))
    }
    var radiusDp by remember {
        mutableFloatStateOf(prefs.getFloat(HaloService.KEY_TRIGGER_RADIUS_DP, 7f))
    }
    var opacity by remember {
        mutableFloatStateOf(prefs.getFloat(HaloService.KEY_TRIGGER_OPACITY, 0.55f))
    }
    var selectedPack by remember {
        mutableStateOf(prefs.getString(AppRepository.KEY_ICON_PACK, "") ?: "")
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Custom Trigger & Icons", style = MaterialTheme.typography.titleLarge)

            val a11yReady = HaloAccessibilityService.instance != null
            OutlinedButton(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (a11yReady) "Screenshot Service: Enabled"
                    else "Enable Screenshot Accessibility Service"
                )
            }

            // System Auto-Brightness toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-Brightness", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (Settings.System.canWrite(context)) "Toggle system adaptive screen brightness"
                        else "Tap to grant Modify System Settings permission",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = autoBrightness,
                    onCheckedChange = { target ->
                        if (setSystemAutoBrightness(context, target)) {
                            autoBrightness = target
                        }
                    },
                )
            }

            HorizontalDivider()

            Text("Center Hub Display", style = MaterialTheme.typography.titleMedium)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Show Time", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = showHubTime,
                    onCheckedChange = {
                        showHubTime = it
                        prefs.edit().putBoolean(RadialMenuView.KEY_HUB_SHOW_TIME, it).apply()
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Show Date", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = showHubDate,
                    onCheckedChange = {
                        showHubDate = it
                        prefs.edit().putBoolean(RadialMenuView.KEY_HUB_SHOW_DATE, it).apply()
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Show Battery %", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = showHubBattery,
                    onCheckedChange = {
                        showHubBattery = it
                        prefs.edit().putBoolean(RadialMenuView.KEY_HUB_SHOW_BATTERY, it).apply()
                    },
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Rectangle Edge Handle", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Slide immediately to open dial; hold still to drag",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = isRectangle,
                    onCheckedChange = {
                        isRectangle = it
                        prefs.edit().putBoolean(HaloService.KEY_TRIGGER_RECTANGLE, it).apply()
                    },
                )
            }

            if (isRectangle) {
                SliderRow(
                    label = "Width",
                    valueText = "${widthDp.roundToInt()} dp",
                    value = widthDp,
                    range = 8f..32f,
                    onChange = {
                        widthDp = it
                        prefs.edit().putFloat(HaloService.KEY_TRIGGER_WIDTH_DP, it).apply()
                    },
                )

                SliderRow(
                    label = "Height",
                    valueText = "${heightDp.roundToInt()} dp",
                    value = heightDp,
                    range = 40f..160f,
                    onChange = {
                        heightDp = it
                        prefs.edit().putFloat(HaloService.KEY_TRIGGER_HEIGHT_DP, it).apply()
                    },
                )

                SliderRow(
                    label = "Corner Radius",
                    valueText = "${radiusDp.roundToInt()} dp",
                    value = radiusDp,
                    range = 0f..20f,
                    onChange = {
                        radiusDp = it
                        prefs.edit().putFloat(HaloService.KEY_TRIGGER_RADIUS_DP, it).apply()
                    },
                )

                SliderRow(
                    label = "Opacity",
                    valueText = "${(opacity * 100).roundToInt()}%",
                    value = opacity,
                    range = 0.1f..1.0f,
                    onChange = {
                        opacity = it
                        prefs.edit().putFloat(HaloService.KEY_TRIGGER_OPACITY, it).apply()
                    },
                )
            }

            HorizontalDivider()

            Text("Icon Pack", style = MaterialTheme.typography.titleMedium)

            IconPackOptionRow(
                label = "System Default",
                selected = selectedPack.isEmpty(),
                onClick = {
                    selectedPack = ""
                    prefs.edit().remove(AppRepository.KEY_ICON_PACK).apply()
                },
            )

            if (iconPacks.isEmpty()) {
                Text(
                    "No third-party icon packs detected (install e.g. Icon Pack Studio, Lawnicons, or Delta).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                iconPacks.forEach { pack ->
                    IconPackOptionRow(
                        label = pack.label,
                        selected = selectedPack == pack.packageName,
                        onClick = {
                            selectedPack = pack.packageName
                            prefs.edit().putString(AppRepository.KEY_ICON_PACK, pack.packageName).apply()
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(valueText, style = MaterialTheme.typography.bodyMedium)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
        )
    }
}

@Composable
private fun IconPackOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}
