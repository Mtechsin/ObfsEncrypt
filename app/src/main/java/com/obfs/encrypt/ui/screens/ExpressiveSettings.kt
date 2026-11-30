package com.obfs.encrypt.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.obfs.encrypt.R
import com.obfs.encrypt.ui.theme.AppTheme
import com.obfs.encrypt.ui.theme.ThemeMode

internal enum class SettingsRowPosition { Single, First, Middle, Last }

private fun settingsShape(position: SettingsRowPosition) = when (position) {
    SettingsRowPosition.Single -> RoundedCornerShape(28.dp)
    SettingsRowPosition.First -> RoundedCornerShape(28.dp, 28.dp, 6.dp, 6.dp)
    SettingsRowPosition.Middle -> RoundedCornerShape(6.dp)
    SettingsRowPosition.Last -> RoundedCornerShape(6.dp, 6.dp, 28.dp, 28.dp)
}

@Composable
internal fun SettingsHero() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.settings), style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.settings_intro), style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Surface(shape = RoundedCornerShape(18.dp, 34.dp, 18.dp, 34.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer) {
            Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Tune, null, Modifier.size(32.dp),
                    tint = MaterialTheme.colorScheme.onTertiaryContainer)
            }
        }
    }
}

@Composable
internal fun SettingsSectionHeader(title: String) {
    Text(title, Modifier.padding(start = 8.dp, top = 16.dp, bottom = 12.dp),
        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface)
}

@Composable
internal fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp), content = content)
}

@Composable
private fun SettingsIcon(icon: ImageVector, destructive: Boolean = false) {
    Surface(shape = RoundedCornerShape(16.dp), color = if (destructive) {
        MaterialTheme.colorScheme.errorContainer
    } else MaterialTheme.colorScheme.secondaryContainer) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = if (destructive) {
                MaterialTheme.colorScheme.onErrorContainer
            } else MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

@Composable
internal fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    position: SettingsRowPosition = SettingsRowPosition.Single,
    destructive: Boolean = false,
    trailing: @Composable (() -> Unit)? = null
) {
    val content: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            SettingsIcon(icon, destructive)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium,
                    color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                if (subtitle.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (trailing != null) trailing()
            else if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (onClick != null) {
        Surface(onClick = onClick, shape = settingsShape(position),
            color = MaterialTheme.colorScheme.surfaceContainerLow, content = content)
    } else {
        Surface(shape = settingsShape(position), color = MaterialTheme.colorScheme.surfaceContainerLow,
            content = content)
    }
}

@Composable
internal fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    position: SettingsRowPosition = SettingsRowPosition.Single
) {
    Surface(shape = settingsShape(position), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch,
            onValueChange = onCheckedChange).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            SettingsIcon(icon)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(3.dp))
                Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked, onCheckedChange = null, enabled = enabled,
                thumbContent = if (checked) {{ Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }} else null)
        }
    }
}

@Composable
internal fun ThemeSelectorCard(
    currentMode: ThemeMode,
    currentAppTheme: AppTheme,
    dynamicColor: Boolean,
    amoledMode: Boolean,
    onModeSelected: (ThemeMode) -> Unit,
    onAppThemeSelected: (AppTheme) -> Unit,
    onDynamicColorChanged: (Boolean) -> Unit,
    onAmoledModeChanged: (Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.primaryContainer) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.Palette, null, Modifier.size(28.dp), MaterialTheme.colorScheme.onPrimaryContainer)
                    Column {
                        Text(stringResource(R.string.settings_personalize), style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(R.string.settings_color_preview), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                ThemeModeChoices(currentMode, onModeSelected)
                AnimatedVisibility(!dynamicColor,
                    enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    ThemeColorChoices(currentAppTheme, onAppThemeSelected)
                }
            }
        }
        SettingsGroup {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SettingsSwitchRow(Icons.Default.Wallpaper, stringResource(R.string.material_you),
                    stringResource(R.string.adapt_colors), dynamicColor, onDynamicColorChanged,
                    position = SettingsRowPosition.First)
            }
            SettingsSwitchRow(Icons.Default.DarkMode, stringResource(R.string.theme_amoled),
                stringResource(R.string.amoled_mode_subtitle), amoledMode, onAmoledModeChanged,
                position = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SettingsRowPosition.Last
                else SettingsRowPosition.Single)
        }
    }
}

@Composable
private fun ThemeModeChoices(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    val modes = listOf(ThemeMode.LIGHT, ThemeMode.SYSTEM, ThemeMode.DARK)
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        modes.forEach { mode ->
            val active = selected == mode
            val corner by animateDpAsState(if (active) 26.dp else 14.dp,
                spring(dampingRatio = 0.85f, stiffness = 400f), label = "theme_shape")
            val color by animateColorAsState(if (active) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceContainerLow, label = "theme_color")
            Surface(modifier = Modifier.weight(1f).clip(RoundedCornerShape(corner))
                .selectable(active, role = Role.RadioButton, onClick = { onSelect(mode) }),
                shape = RoundedCornerShape(corner), color = color,
                contentColor = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface) {
                Column(Modifier.heightIn(min = 88.dp).padding(horizontal = 4.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(when (mode) {
                        ThemeMode.LIGHT -> Icons.Default.LightMode
                        ThemeMode.DARK -> Icons.Default.DarkMode
                        ThemeMode.SYSTEM -> Icons.Default.BrightnessAuto
                    }, null)
                    Text(stringResource(when (mode) {
                        ThemeMode.LIGHT -> R.string.light
                        ThemeMode.DARK -> R.string.dark
                        ThemeMode.SYSTEM -> R.string.system
                    }), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeColorChoices(selected: AppTheme, onSelect: (AppTheme) -> Unit) {
    val colors = listOf(
        Triple(AppTheme.DEFAULT, Color(0xFF477CC4), R.string.theme_default),
        Triple(AppTheme.RED, Color(0xFFC75C68), R.string.theme_red),
        Triple(AppTheme.GREEN, Color(0xFF42856A), R.string.theme_green),
        Triple(AppTheme.ORANGE, Color(0xFFB97932), R.string.theme_orange),
        Triple(AppTheme.NAVY, Color(0xFF536493), R.string.theme_navy)
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.settings_theme_color), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer)
        FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            colors.forEach { (theme, color, label) ->
                val active = selected == theme
                val corner by animateDpAsState(if (active) 16.dp else 28.dp, label = "color_shape")
                Column(Modifier.widthIn(min = 48.dp).clip(RoundedCornerShape(16.dp))
                    .selectable(active, role = Role.RadioButton, onClick = { onSelect(theme) })
                    .padding(2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(44.dp).background(color, RoundedCornerShape(corner)),
                        contentAlignment = Alignment.Center) {
                        if (active) Icon(Icons.Default.Check, null, tint = Color.White)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(label), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
        }
    }
}
