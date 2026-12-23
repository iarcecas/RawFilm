package com.example.rawfilm.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.rawfilm.camera.ManualControlState
import com.example.rawfilm.camera.ManualDialTab
import com.example.rawfilm.camera.RawFrameMetadata
import com.example.rawfilm.camera.RawLensInfo
import com.example.rawfilm.recipes.FilmRecipe
import com.example.rawfilm.ui.theme.RawFilmColors
import com.example.rawfilm.ui.theme.RawFilmMonoStyle
import kotlin.math.roundToInt

private val TRAY_OFFSET_SPRING = spring<IntOffset>(dampingRatio = 0.72f, stiffness = 420f)
private val TRAY_FLOAT_SPRING = spring<Float>(dampingRatio = 0.72f, stiffness = 420f)

private val TRAY_ENTER = slideInVertically(animationSpec = TRAY_OFFSET_SPRING) { it / 2 } +
    fadeIn(tween(150)) +
    scaleIn(initialScale = 0.94f, animationSpec = TRAY_FLOAT_SPRING)

private val TRAY_EXIT = slideOutVertically(animationSpec = tween(150)) { it / 3 } +
    fadeOut(tween(130)) +
    scaleOut(targetScale = 0.94f, animationSpec = tween(150))

/**
 * Floating viewfinder-bottom controls hosting mutually-exclusive bouncy pop-up trays
 * (on-demand manual slider, film recipe carousel, lens picker fan) above a compact
 * frosted footer pill bar (Lens | Recipe | Hold RAW).
 */
@Composable
fun ViewfinderBottomControls(
    lenses: List<RawLensInfo>,
    activeLens: RawLensInfo?,
    recipes: List<FilmRecipe>,
    activeRecipe: FilmRecipe,
    isRecipeModified: Boolean,
    showLensPicker: Boolean,
    showRecipeStrip: Boolean,
    activeDialTab: ManualDialTab?,
    metadata: RawFrameMetadata?,
    controls: ManualControlState,
    isBypassingRaw: Boolean,
    onToggleLensPicker: () -> Unit,
    onSelectLens: (RawLensInfo) -> Unit,
    onToggleRecipeStrip: () -> Unit,
    onSelectRecipe: (FilmRecipe) -> Unit,
    onStepRecipe: (Int) -> Unit,
    onCloseDial: () -> Unit,
    onEvStepsChanged: (Int) -> Unit,
    onIsoChanged: (Int) -> Unit,
    onShutterChanged: (Long) -> Unit,
    onFocusDioptersChanged: (Float) -> Unit,
    onResetAutoExposure: () -> Unit,
    onResetAutoFocus: () -> Unit,
    onBypassChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var stepDirection by remember { mutableIntStateOf(1) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Tray 1: On-Demand Manual Ruler Slider (only shown when a pill is tapped)
        androidx.compose.animation.AnimatedVisibility(
            visible = activeDialTab != null,
            enter = TRAY_ENTER,
            exit = TRAY_EXIT,
        ) {
            if (activeDialTab != null) {
                ManualDialFloatingCard(
                    activeTab = activeDialTab,
                    lens = activeLens,
                    metadata = metadata,
                    controls = controls,
                    onEvStepsChanged = onEvStepsChanged,
                    onIsoChanged = onIsoChanged,
                    onShutterChanged = onShutterChanged,
                    onFocusDioptersChanged = onFocusDioptersChanged,
                    onResetAutoExposure = onResetAutoExposure,
                    onResetAutoFocus = onResetAutoFocus,
                    onClose = onCloseDial,
                )
            }
        }

        // Tray 2: Bouncy Film Recipe Carousel with concise vibe tags
        androidx.compose.animation.AnimatedVisibility(
            visible = showRecipeStrip && activeDialTab == null,
            enter = TRAY_ENTER,
            exit = TRAY_EXIT,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                recipes.forEach { recipe ->
                    val selected = recipe.id == activeRecipe.id
                    RecipeCarouselCard(
                        recipe = recipe,
                        selected = selected,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectRecipe(recipe)
                        },
                    )
                }
            }
        }

        // Tray 3: Bouncy Lens Picker Fan
        androidx.compose.animation.AnimatedVisibility(
            visible = showLensPicker && activeDialTab == null && !showRecipeStrip && lenses.isNotEmpty(),
            enter = TRAY_ENTER,
            exit = TRAY_EXIT,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xE8121216))
                    .border(0.75.dp, Color(0x55E5A952), RoundedCornerShape(50))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                lenses.forEach { lens ->
                    val selected = lens.id == activeLens?.id
                    LensFanChip(
                        lens = lens,
                        selected = selected,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectLens(lens)
                        },
                    )
                }
            }
        }

        // Compact Floating Footer Pill Bar: [ Lens ^ ] [ • Recipe ^ ] [ RAW ]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left: Lens Pill
            val lensChevronRot by animateFloatAsState(
                targetValue = if (showLensPicker) 180f else 0f,
                animationSpec = spring(dampingRatio = 0.65f, stiffness = 400f),
                label = "lensChevronRot",
            )
            val lensBorder by animateColorAsState(
                targetValue = if (showLensPicker) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                animationSpec = tween(180),
                label = "lensPillBorder",
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xD8141418))
                    .border(0.75.dp, lensBorder, RoundedCornerShape(50))
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleLensPicker()
                    }
                    .padding(horizontal = 13.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                AnimatedContent(
                    targetState = activeLens?.displayLabel ?: "1x",
                    transitionSpec = {
                        (slideInVertically(tween(180)) { it / 2 } + fadeIn(tween(160))) togetherWith
                            (slideOutVertically(tween(140)) { -it / 2 } + fadeOut(tween(120)))
                    },
                    label = "lensLabelSwap",
                ) { label ->
                    Text(
                        text = label,
                        style = RawFilmMonoStyle.copy(
                            color = if (showLensPicker) RawFilmColors.AmberAccent else RawFilmColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        ),
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "Choose Lens",
                    tint = if (showLensPicker) RawFilmColors.AmberAccent else RawFilmColors.TextSecondary,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(lensChevronRot),
                )
            }

            // Center: Unified Recipe Switcher Capsule [ < | Orb + Recipe | > ]
            val recipeBorder by animateColorAsState(
                targetValue = if (showRecipeStrip || isRecipeModified) {
                    RawFilmColors.AmberAccent
                } else {
                    RawFilmColors.BorderSubtle
                },
                animationSpec = tween(180),
                label = "recipePillBorder",
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xD8141418))
                    .border(0.75.dp, recipeBorder, RoundedCornerShape(50))
                    .padding(horizontal = 3.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable {
                            stepDirection = -1
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onStepRecipe(-1)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = "Previous Recipe",
                        tint = RawFilmColors.TextPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleRecipeStrip()
                        }
                        .padding(horizontal = 4.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                ) {
                    RecipeLogoOrb(
                        recipe = activeRecipe,
                        size = 24.dp,
                        glowAlpha = 0.72f,
                    )
                    AnimatedContent(
                        targetState = if (isRecipeModified) "${activeRecipe.name} *" else activeRecipe.name,
                        transitionSpec = {
                            (slideInHorizontally(tween(200)) { stepDirection * it / 2 } + fadeIn(tween(180))) togetherWith
                                (slideOutHorizontally(tween(160)) { -stepDirection * it / 2 } + fadeOut(tween(140)))
                        },
                        modifier = Modifier.weight(1f, fill = false),
                        label = "recipeLabelSwap",
                    ) { name ->
                        Text(
                            text = name,
                            style = RawFilmMonoStyle.copy(
                                color = RawFilmColors.TextPrimary,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.5.sp,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable {
                            stepDirection = 1
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onStepRecipe(1)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Next Recipe",
                        tint = RawFilmColors.TextPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            // Right: Hold-to-Bypass [RAW] Pill with tactile spring squeeze
            var rawPressed by remember { mutableStateOf(false) }
            val rawScale by animateFloatAsState(
                targetValue = if (rawPressed || isBypassingRaw) 0.90f else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                label = "rawPressScale",
            )
            val rawBg by animateColorAsState(
                targetValue = if (isBypassingRaw) RawFilmColors.AmberAccent else Color(0xD8141418),
                animationSpec = tween(140),
                label = "rawBg",
            )
            val rawBorder by animateColorAsState(
                targetValue = if (isBypassingRaw) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                animationSpec = tween(140),
                label = "rawBorder",
            )
            Box(
                modifier = Modifier
                    .scale(rawScale)
                    .clip(RoundedCornerShape(50))
                    .background(rawBg)
                    .border(0.75.dp, rawBorder, RoundedCornerShape(50))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                rawPressed = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onBypassChanged(true)
                                try {
                                    tryAwaitRelease()
                                } finally {
                                    rawPressed = false
                                    onBypassChanged(false)
                                }
                            },
                        )
                    }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "RAW",
                    style = RawFilmMonoStyle.copy(
                        color = if (isBypassingRaw) RawFilmColors.TrueBlack else RawFilmColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                    ),
                )
            }
        }
    }
}

@Composable
private fun RecipeCarouselCard(
    recipe: FilmRecipe,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.03f else 0.97f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "recipeCardScale",
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) Color(0xE8241B10) else Color(0xE8141418),
        animationSpec = tween(180),
        label = "recipeCardBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
        animationSpec = tween(180),
        label = "recipeCardBorder",
    )

    Row(
        modifier = Modifier
            .scale(scale)
            .widthIn(min = 152.dp, max = 210.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(0.75.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RecipeLogoOrb(
            recipe = recipe,
            size = 32.dp,
            glowAlpha = if (selected) 0.80f else 0.56f,
        )
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = recipe.name,
                style = RawFilmMonoStyle.copy(
                    color = if (selected) RawFilmColors.AmberAccent else RawFilmColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (recipe.description.isNotBlank()) {
                Text(
                    text = recipe.description,
                    style = RawFilmMonoStyle.copy(
                        color = if (selected) Color(0xCCFFE0A8) else RawFilmColors.TextSecondary,
                        fontSize = 10.5.sp,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LensFanChip(
    lens: RawLensInfo,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.06f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "lensChipScale",
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) RawFilmColors.AmberAccent else Color.Transparent,
        animationSpec = tween(160),
        label = "lensChipBg",
    )

    Column(
        modifier = Modifier
            .scale(scale)
            .clip(RoundedCornerShape(50))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = lens.displayLabel,
            style = RawFilmMonoStyle.copy(
                color = if (selected) RawFilmColors.TrueBlack else RawFilmColors.TextPrimary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                fontSize = 13.sp,
            ),
        )
        Text(
            text = "${lens.equiv35mmFocalLength.roundToInt()}mm",
            style = RawFilmMonoStyle.copy(
                color = if (selected) Color(0xCC0D0D0F) else RawFilmColors.TextSecondary,
                fontSize = 10.sp,
            ),
        )
    }
}
