package com.varispeed.player.ui

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme

/**
 * The "Material You (flat)" theme takes its colours from the system: on Android 12 and newer from the wallpaper
 * (dynamic colour), otherwise from Material's standard purple palette. Light and dark follow the Mode setting.
 */
fun materialScheme(ctx: Context?, dark: Boolean): ColorScheme =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && ctx != null) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else {
        if (dark) darkColorScheme() else lightColorScheme()
    }

/** Maps Material roles onto the app's 17 tokens so every custom-drawn control can use them. */
fun materialPalette(cs: ColorScheme): Palette = Palette(
    face = cs.surface,
    window = cs.surfaceContainerLow,
    text = cs.onSurface,
    light = cs.surfaceContainerHigh,
    shadow = cs.outlineVariant,
    dark = cs.outline,
    edge = cs.outlineVariant,
    border = cs.outline,
    selection = cs.primaryContainer,
    selectionText = cs.onPrimaryContainer,
    title1 = cs.surfaceContainer,
    title2 = cs.surfaceContainer,
    titleText = cs.onSurface,
    wave = cs.primary,
    buttonTop = cs.secondaryContainer,
    buttonBottom = cs.secondaryContainer,
    hover = cs.primary,
)
