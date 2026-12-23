package com.example.rawfilm.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLSurfaceView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.rawfilm.pipeline.PhotoEditRenderer
import com.example.rawfilm.recipes.FilmRecipe
import com.example.rawfilm.recipes.PipelineStageFlags
import com.example.rawfilm.storage.CapturedShot
import com.example.rawfilm.storage.MediaStoreSaver
import com.example.rawfilm.ui.components.EDITOR_ORIGINAL_ID
import com.example.rawfilm.ui.components.RecipeIntensitySlider
import com.example.rawfilm.ui.components.RecipeLogoOrb
import com.example.rawfilm.ui.components.RecipeTweakControlsBody
import com.example.rawfilm.ui.components.computeRecipeOrbPalette
import com.example.rawfilm.ui.theme.RawFilmColors
import com.example.rawfilm.ui.theme.RawFilmMonoStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

val EDITOR_CLEAN_RAW_RECIPE = FilmRecipe(
    id = EDITOR_ORIGINAL_ID,
    name = "Clean RAW",
    description = "neutral ungraded",
    colorProfile = FilmRecipe.COLOR_PROFILE_NEUTRAL,
)

private enum class EditorTab(val label: String) {
    RECIPES("Recipes"),
    ADJUST("Adjust"),
}

@Composable
fun PhotoEditorScreen(
    shot: CapturedShot,
    recipes: List<FilmRecipe>,
    isSavingEdit: Boolean,
    onCancel: () -> Unit,
    onSave: (editRecipe: FilmRecipe, stageFlags: PipelineStageFlags, noiseReductionLevel: Int, recipeStrength: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current

    var editRecipe by remember(shot.id, shot.editRevision) { mutableStateOf(shot.recipe) }
    var stageFlags by remember(shot.id, shot.editRevision) { mutableStateOf(PipelineStageFlags()) }
    var noiseReductionLevel by remember(shot.id, shot.editRevision) { mutableIntStateOf(shot.noiseReductionLevel) }
    var recipeStrength by remember(shot.id, shot.editRevision) { mutableFloatStateOf(shot.recipeStrength.coerceIn(0f, 1f)) }
    var isComparingRaw by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf(EditorTab.RECIPES) }

    var previewBitmap by remember(shot.id, shot.editRevision) { mutableStateOf<Bitmap?>(null) }
    var isLoadingPreview by remember(shot.id, shot.editRevision) { mutableStateOf(true) }

    val renderer = remember(shot.id, shot.editRevision) { PhotoEditRenderer(context.assets) }
    val glViewRef = remember(shot.id, shot.editRevision) { mutableStateOf<GLSurfaceView?>(null) }

    val isDirty = editRecipe != shot.recipe ||
        noiseReductionLevel != shot.noiseReductionLevel ||
        stageFlags != PipelineStageFlags() ||
        abs(recipeStrength - shot.recipeStrength) > 0.005f

    // Decode ungraded RAW master (or DNG fallback) off the main thread for non-destructive editing.
    LaunchedEffect(shot.id, shot.editRevision) {
        isLoadingPreview = true
        val decoded = withContext(Dispatchers.IO) {
            val rawPath = shot.rawCompareFilePath
            val fromMaster = if (rawPath != null && File(rawPath).exists()) {
                decodeFileDownsampled(rawPath, maxDim = 1600)
            } else {
                null
            }
            fromMaster ?: MediaStoreSaver.decodeOrientedBitmap(
                resolver = context.contentResolver,
                uri = shot.dngUri ?: shot.displayUri,
                maxDim = 1600,
            )
        }
        previewBitmap = decoded
        if (decoded != null) {
            renderer.setSourceBitmap(decoded)
            glViewRef.value?.requestRender()
        }
        isLoadingPreview = false
    }

    // Push live parameter changes directly to the OpenGL ES 3.2 preview renderer.
    LaunchedEffect(editRecipe, stageFlags, noiseReductionLevel, isComparingRaw, recipeStrength) {
        renderer.setRecipe(editRecipe)
        renderer.setStageFlags(stageFlags)
        renderer.setNoiseReductionLevel(noiseReductionLevel)
        renderer.setBypassOriginal(isComparingRaw)
        renderer.setRecipeStrength(recipeStrength)
        glViewRef.value?.requestRender()
    }

    DisposableEffect(glViewRef.value) {
        val view = glViewRef.value
        view?.onResume()
        onDispose {
            view?.onPause()
            view?.queueEvent { renderer.release() }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(RawFilmColors.TrueBlack)
            .safeDrawingPadding(),
    ) {
        // Top bar: Close | Glow Orb + Name | Hold RAW | Reset | 1-tap Save
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(RawFilmColors.SurfacePill)
                    .border(0.75.dp, RawFilmColors.BorderSubtle, CircleShape)
                    .clickable(enabled = !isSavingEdit, onClick = onCancel),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Cancel Edit",
                    tint = RawFilmColors.TextPrimary,
                    modifier = Modifier.size(19.dp),
                )
            }

            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                RecipeLogoOrb(recipe = editRecipe, size = 24.dp, glowAlpha = 0.72f)
                AnimatedContent(
                    targetState = editRecipe.name,
                    transitionSpec = {
                        (slideInVertically(tween(180)) { it / 2 } + fadeIn(tween(160))) togetherWith
                            (slideOutVertically(tween(140)) { -it / 2 } + fadeOut(tween(120)))
                    },
                    label = "editorRecipeName",
                ) { name ->
                    Text(
                        text = name,
                        style = RawFilmMonoStyle.copy(
                            color = RawFilmColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Hold-to-Compare RAW pill
            val rawScale by animateFloatAsState(
                targetValue = if (isComparingRaw) 0.90f else 1f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
                label = "rawCompareScale",
            )
            val rawBg by animateColorAsState(
                targetValue = if (isComparingRaw) RawFilmColors.AmberAccent else RawFilmColors.SurfacePill,
                animationSpec = tween(140),
                label = "rawCompareBg",
            )
            Box(
                modifier = Modifier
                    .scale(rawScale)
                    .clip(RoundedCornerShape(50))
                    .background(rawBg)
                    .border(
                        0.75.dp,
                        if (isComparingRaw) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                        RoundedCornerShape(50),
                    )
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                isComparingRaw = true
                                try {
                                    tryAwaitRelease()
                                } finally {
                                    isComparingRaw = false
                                }
                            },
                        )
                    }
                    .padding(horizontal = 11.dp, vertical = 7.dp),
            ) {
                Text(
                    text = "RAW",
                    style = RawFilmMonoStyle.copy(
                        color = if (isComparingRaw) RawFilmColors.TrueBlack else RawFilmColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                    ),
                )
            }

            // Reset button back to the shot's original recipe & NR
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .alpha(if (isDirty && !isSavingEdit) 1f else 0.35f)
                    .clip(CircleShape)
                    .background(RawFilmColors.SurfacePill)
                    .border(0.75.dp, RawFilmColors.BorderSubtle, CircleShape)
                    .clickable(enabled = isDirty && !isSavingEdit) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        editRecipe = shot.recipe
                        stageFlags = PipelineStageFlags()
                        noiseReductionLevel = shot.noiseReductionLevel
                        recipeStrength = shot.recipeStrength.coerceIn(0f, 1f)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = "Reset Edits",
                    tint = RawFilmColors.TextPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }

            // 1-tap Save pill updates the paired JPEG in DCIM/Camera directly
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isDirty) RawFilmColors.AmberAccent else RawFilmColors.SurfacePill)
                    .border(
                        0.75.dp,
                        if (isDirty) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                        RoundedCornerShape(50),
                    )
                    .alpha(if (isDirty || isSavingEdit) 1f else 0.45f)
                    .clickable(enabled = isDirty && !isSavingEdit) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSave(editRecipe, stageFlags, noiseReductionLevel, recipeStrength)
                    }
                    .padding(horizontal = 13.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (isSavingEdit) {
                    CircularProgressIndicator(
                        color = RawFilmColors.TrueBlack,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Save,
                        contentDescription = "Save Edit",
                        tint = if (isDirty) RawFilmColors.TrueBlack else RawFilmColors.TextSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Text(
                    text = if (isSavingEdit) "Saving" else "Save",
                    style = RawFilmMonoStyle.copy(
                        color = if (isDirty) RawFilmColors.TrueBlack else RawFilmColors.TextSecondary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp,
                    ),
                )
            }
        }

        // Center live GPU-rendered preview
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(RawFilmColors.TrueBlack),
            contentAlignment = Alignment.Center,
        ) {
            if (previewBitmap != null) {
                AndroidView(
                    factory = { ctx ->
                        GLSurfaceView(ctx).apply {
                            setEGLContextClientVersion(3)
                            preserveEGLContextOnPause = true
                            setRenderer(renderer)
                            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                            glViewRef.value = this
                            previewBitmap?.let { bmp ->
                                renderer.setSourceBitmap(bmp)
                                requestRender()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (isLoadingPreview) {
                CircularProgressIndicator(
                    color = RawFilmColors.AmberAccent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(28.dp),
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = isComparingRaw,
                enter = fadeIn(tween(120)),
                exit = fadeOut(tween(120)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(RawFilmColors.AmberAccent)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "UNPROCESSED RAW",
                        style = RawFilmMonoStyle.copy(
                            color = RawFilmColors.TrueBlack,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.5.sp,
                        ),
                    )
                }
            }
        }

        // Bottom editor drawer: animated Recipes | Adjust tabs + strength slider
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (activeTab == EditorTab.RECIPES) 208.dp else 352.dp)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(Color(0xF0101014))
                .border(0.75.dp, RawFilmColors.BorderSubtle, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EditorTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    val bg by animateColorAsState(
                        targetValue = if (selected) RawFilmColors.AmberAccent else Color(0xFF232329),
                        animationSpec = tween(160),
                        label = "editorTabBg",
                    )
                    val borderCol by animateColorAsState(
                        targetValue = if (selected) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                        animationSpec = tween(160),
                        label = "editorTabBorder",
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(bg)
                            .border(0.75.dp, borderCol, RoundedCornerShape(50))
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                activeTab = tab
                            }
                            .padding(horizontal = 20.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = tab.label,
                            style = RawFilmMonoStyle.copy(
                                color = if (selected) RawFilmColors.TrueBlack else RawFilmColors.TextPrimary,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 11.5.sp,
                            ),
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = RawFilmColors.BorderSubtle)

            RecipeIntensitySlider(
                strength = recipeStrength,
                accentColor = computeRecipeOrbPalette(editRecipe).glow,
                onStrengthChanged = { recipeStrength = it },
                compact = true,
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
            )

            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    (fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 6 }) togetherWith
                        (fadeOut(tween(120)))
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                label = "editorTabBody",
            ) { tab ->
                when (tab) {
                    EditorTab.RECIPES -> {
                        val presets = remember(recipes, shot.recipe.id) {
                            val hasShotRecipe = shot.recipe.id == EDITOR_ORIGINAL_ID ||
                                recipes.any { it.id == shot.recipe.id }
                            buildList {
                                add(EDITOR_CLEAN_RAW_RECIPE)
                                if (!hasShotRecipe) add(shot.recipe)
                                addAll(recipes)
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            presets.forEach { preset ->
                                val selected = editRecipe.id == preset.id
                                EditorRecipePresetCard(
                                    recipe = preset,
                                    selected = selected,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        editRecipe = preset
                                    },
                                )
                            }
                        }
                    }

                    EditorTab.ADJUST -> {
                        RecipeTweakControlsBody(
                            recipe = editRecipe,
                            stageFlags = stageFlags,
                            noiseReductionLevel = noiseReductionLevel,
                            onNoiseReductionChanged = { noiseReductionLevel = it },
                            onUpdateRecipe = { transform -> editRecipe = transform(editRecipe) },
                            onToggleStage = { transform -> stageFlags = transform(stageFlags) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorRecipePresetCard(
    recipe: FilmRecipe,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.04f else 0.96f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "editorPresetScale",
    )
    val bg by animateColorAsState(
        targetValue = if (selected) Color(0xE8241B10) else Color(0xFF1A1A20),
        animationSpec = tween(160),
        label = "editorPresetBg",
    )
    val border by animateColorAsState(
        targetValue = if (selected) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
        animationSpec = tween(160),
        label = "editorPresetBorder",
    )

    Column(
        modifier = Modifier
            .scale(scale)
            .widthIn(min = 118.dp, max = 156.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(0.75.dp, border, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        RecipeLogoOrb(
            recipe = recipe,
            size = 34.dp,
            glowAlpha = if (selected) 0.82f else 0.50f,
        )
        Text(
            text = recipe.name,
            style = RawFilmMonoStyle.copy(
                color = if (selected) RawFilmColors.AmberAccent else RawFilmColors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (recipe.description.isNotBlank()) {
            Text(
                text = recipe.description,
                style = RawFilmMonoStyle.copy(
                    color = if (selected) Color(0xCCFFE0A8) else RawFilmColors.TextSecondary,
                    fontSize = 9.sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun decodeFileDownsampled(path: String, maxDim: Int): Bitmap? = try {
    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, boundsOpts)
    var sample = 1
    while (boundsOpts.outWidth / sample > maxDim || boundsOpts.outHeight / sample > maxDim) {
        sample *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
    BitmapFactory.decodeFile(path, decodeOpts)
} catch (_: Exception) {
    null
}
