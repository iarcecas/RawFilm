package com.example.rawfilm.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.rawfilm.camera.ManualControlUtils
import com.example.rawfilm.recipes.FilmRecipe
import com.example.rawfilm.recipes.PipelineStageFlags
import com.example.rawfilm.recipes.colorProfileLabel
import com.example.rawfilm.storage.CapturedShot
import com.example.rawfilm.storage.MediaStoreSaver
import com.example.rawfilm.ui.components.RecipeLogoOrb
import com.example.rawfilm.ui.theme.RawFilmColors
import com.example.rawfilm.ui.theme.RawFilmMonoStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class GalleryViewMode {
    VIEWER,
    GRID,
}

@Composable
fun ShotReviewScreen(
    shots: List<CapturedShot>,
    recipes: List<FilmRecipe>,
    isLoadingGallery: Boolean,
    isSavingEdit: Boolean,
    onRefreshGallery: () -> Unit,
    onBack: () -> Unit,
    onDeleteShot: (CapturedShot) -> Unit,
    onSaveEditedShot: (
        sourceShot: CapturedShot,
        editRecipe: FilmRecipe,
        stageFlags: PipelineStageFlags,
        noiseReductionLevel: Int,
        recipeStrength: Float,
        onComplete: (Boolean, CapturedShot?) -> Unit,
    ) -> Unit,
    modifier: Modifier = Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { shots.size })
    val safeIndex = pagerState.currentPage.coerceIn(0, (shots.size - 1).coerceAtLeast(0))
    val currentShot = shots.getOrNull(safeIndex)

    var viewMode by remember { mutableStateOf(GalleryViewMode.VIEWER) }
    var editingShot by remember { mutableStateOf<CapturedShot?>(null) }
    var showRawCompare by remember(currentShot?.id, currentShot?.editRevision) { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var shotPendingDelete by remember { mutableStateOf<CapturedShot?>(null) }
    var currentScale by remember { mutableFloatStateOf(1f) }
    val thumbCache = remember { mutableStateMapOf<String, Bitmap>() }

    // Always sync DNG-backed gallery from MediaStore on open.
    LaunchedEffect(Unit) {
        onRefreshGallery()
    }

    LaunchedEffect(pagerState.currentPage) {
        currentScale = 1f
    }

    // Intercept back navigation cleanly: Editor -> Details -> Delete -> Grid -> Viewer -> Camera
    BackHandler {
        when {
            editingShot != null -> editingShot = null
            shotPendingDelete != null -> shotPendingDelete = null
            showInfo -> showInfo = false
            viewMode == GalleryViewMode.GRID -> viewMode = GalleryViewMode.VIEWER
            else -> onBack()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(RawFilmColors.TrueBlack),
    ) {
        if (shots.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .safeDrawingPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ReviewCircleButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Camera",
                        onClick = onBack,
                    )
                    Text(
                        text = "RawFilm Gallery",
                        style = RawFilmMonoStyle.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
                    )
                    ReviewCircleButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "Refresh Gallery",
                        onClick = onRefreshGallery,
                    )
                }

                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (isLoadingGallery) {
                        CircularProgressIndicator(
                            color = RawFilmColors.AmberAccent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(28.dp),
                        )
                        Text(
                            text = "Loading ${MediaStoreSaver.DNG_RELATIVE_PATH}…",
                            style = RawFilmMonoStyle.copy(color = RawFilmColors.TextSecondary, fontSize = 11.5.sp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            tint = RawFilmColors.TextSecondary,
                            modifier = Modifier.size(34.dp),
                        )
                        Text(
                            text = "No DNG shots in RawFilm yet.",
                            style = RawFilmMonoStyle.copy(color = RawFilmColors.TextSecondary, fontSize = 12.5.sp),
                        )
                    }
                }
            }
        } else {
            AnimatedContent(
                targetState = viewMode,
                transitionSpec = {
                    (fadeIn(tween(200)) + scaleIn(initialScale = 0.96f, animationSpec = tween(200))) togetherWith
                        (fadeOut(tween(150)) + scaleOut(targetScale = 0.96f, animationSpec = tween(150)))
                },
                label = "galleryViewMode",
            ) { mode ->
                when (mode) {
                    GalleryViewMode.VIEWER -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            HorizontalPager(
                                state = pagerState,
                                key = { page ->
                                    val s = shots.getOrNull(page)
                                    if (s != null) "${s.id}_${s.editRevision}" else page
                                },
                                userScrollEnabled = currentScale <= 1.02f && !showInfo,
                                modifier = Modifier.fillMaxSize(),
                            ) { page ->
                                val pageShot = shots.getOrNull(page) ?: return@HorizontalPager
                                val isCurrentPage = page == safeIndex
                                ShotReviewPage(
                                    shot = pageShot,
                                    isCurrentPage = isCurrentPage,
                                    showRawCompare = isCurrentPage && showRawCompare && pageShot.rawCompareFilePath != null,
                                    isInfoOpen = showInfo,
                                    onScaleChanged = { newScale ->
                                        if (isCurrentPage) currentScale = newScale
                                    },
                                    onSwipeUpInfo = {
                                        if (isCurrentPage) showInfo = true
                                    },
                                    onSwipeDownInfo = {
                                        if (isCurrentPage) showInfo = false
                                    },
                                )
                            }

                            if (shots.size > 1 && currentScale <= 1.05f && !showInfo) {
                                if (safeIndex > 0) {
                                    ReviewCircleButton(
                                        icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                        contentDescription = "Newer Shot",
                                        onClick = {
                                            coroutineScope.launch {
                                                pagerState.animateScrollToPage(safeIndex - 1)
                                            }
                                        },
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .padding(start = 12.dp),
                                    )
                                }
                                if (safeIndex < shots.lastIndex) {
                                    ReviewCircleButton(
                                        icon = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = "Older Shot",
                                        onClick = {
                                            coroutineScope.launch {
                                                pagerState.animateScrollToPage(safeIndex + 1)
                                            }
                                        },
                                        modifier = Modifier
                                            .align(Alignment.CenterEnd)
                                            .padding(end = 12.dp),
                                    )
                                }
                            }

                            // Viewer Top Bar: Back + Grid | Recipe Only (weighted) | Info + Delete
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .safeDrawingPadding()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ReviewCircleButton(
                                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = "Back to Camera",
                                        onClick = onBack,
                                    )
                                    ReviewCircleButton(
                                        icon = Icons.Rounded.GridView,
                                        contentDescription = "Album Grid",
                                        onClick = {
                                            showInfo = false
                                            viewMode = GalleryViewMode.GRID
                                        },
                                    )
                                }

                                if (currentShot != null) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 8.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RecipeLogoOrb(
                                            recipe = currentShot.recipe,
                                            size = 22.dp,
                                            glowAlpha = 0.75f,
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = currentShot.recipe.name,
                                            style = RawFilmMonoStyle.copy(
                                                color = RawFilmColors.TextPrimary,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ReviewCircleButton(
                                            icon = Icons.Rounded.Info,
                                            contentDescription = "Photo Details",
                                            active = showInfo,
                                            onClick = { showInfo = !showInfo },
                                        )
                                        ReviewCircleButton(
                                            icon = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete Photo",
                                            iconTint = Color(0xFFFF7A7A),
                                            onClick = { shotPendingDelete = currentShot },
                                        )
                                    }
                                }
                            }

                            // Viewer Bottom Bar: Centered Edit pill + optional RECIPE/RAW toggle (hidden when details open)
                            if (currentShot != null) {
                                androidx.compose.animation.AnimatedVisibility(
                                    visible = !showInfo,
                                    enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 },
                                    exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { it / 2 },
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .safeDrawingPadding()
                                        .padding(horizontal = 14.dp, vertical = 14.dp),
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(RawFilmColors.AmberAccent)
                                                    .clickable { editingShot = currentShot }
                                                    .padding(horizontal = 18.dp, vertical = 10.dp),
                                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Tune,
                                                    contentDescription = "Edit Photo",
                                                    tint = RawFilmColors.TrueBlack,
                                                    modifier = Modifier.size(17.dp),
                                                )
                                                Text(
                                                    text = "Edit",
                                                    style = RawFilmMonoStyle.copy(
                                                        color = RawFilmColors.TrueBlack,
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 13.sp,
                                                    ),
                                                )
                                            }

                                            if (currentShot.rawCompareFilePath != null) {
                                                Row(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(50))
                                                        .background(RawFilmColors.SurfacePill)
                                                        .border(0.75.dp, RawFilmColors.BorderSubtle, RoundedCornerShape(50))
                                                        .padding(3.dp),
                                                ) {
                                                    ToggleChip(
                                                        label = "RECIPE",
                                                        selected = !showRawCompare,
                                                        onClick = { showRawCompare = false },
                                                    )
                                                    ToggleChip(
                                                        label = "RAW",
                                                        selected = showRawCompare,
                                                        onClick = { showRawCompare = true },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Tap backdrop to dismiss Details sheet
                            if (showInfo) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(Unit) {
                                            detectTapGestures(onTap = { showInfo = false })
                                        },
                                )
                            }

                            // Smooth Swipe-Up Details Sheet
                            androidx.compose.animation.AnimatedVisibility(
                                visible = showInfo && currentShot != null,
                                enter = slideInVertically(tween(240)) { it } + fadeIn(tween(180)),
                                exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(140)),
                                modifier = Modifier.align(Alignment.BottomCenter),
                            ) {
                                if (currentShot != null) {
                                    ShotDetailsSheet(
                                        shot = currentShot,
                                        onDismiss = { showInfo = false },
                                    )
                                }
                            }
                        }
                    }

                    GalleryViewMode.GRID -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .safeDrawingPadding(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ReviewCircleButton(
                                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back to Viewer",
                                    onClick = { viewMode = GalleryViewMode.VIEWER },
                                )
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "RawFilm DNGs",
                                        style = RawFilmMonoStyle.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
                                    )
                                    Text(
                                        text = "${shots.size} shots · ${MediaStoreSaver.DNG_RELATIVE_PATH}",
                                        style = RawFilmMonoStyle.copy(
                                            color = RawFilmColors.TextSecondary,
                                            fontSize = 10.sp,
                                        ),
                                    )
                                }
                                ReviewCircleButton(
                                    icon = Icons.Rounded.Refresh,
                                    contentDescription = "Refresh Album",
                                    onClick = onRefreshGallery,
                                )
                            }

                            LazyVerticalGrid(
                                columns = GridCells.Fixed(3),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                itemsIndexed(
                                    items = shots,
                                    key = { _, s -> "${s.id}_${s.editRevision}" },
                                ) { idx, shot ->
                                    GalleryGridTile(
                                        shot = shot,
                                        thumbCache = thumbCache,
                                        onClick = {
                                            coroutineScope.launch {
                                                pagerState.scrollToPage(idx)
                                                viewMode = GalleryViewMode.VIEWER
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Animated GPU Photo Editor overlay
        AnimatedVisibility(
            visible = editingShot != null,
            enter = slideInVertically(tween(260)) { it / 4 } + fadeIn(tween(220)),
            exit = slideOutVertically(tween(200)) { it / 4 } + fadeOut(tween(180)),
            modifier = Modifier.fillMaxSize(),
        ) {
            val target = editingShot
            if (target != null) {
                PhotoEditorScreen(
                    shot = target,
                    recipes = recipes,
                    isSavingEdit = isSavingEdit,
                    onCancel = { editingShot = null },
                    onSave = { editRecipe, stageFlags, nrLevel, strength ->
                        onSaveEditedShot(
                            target,
                            editRecipe,
                            stageFlags,
                            nrLevel,
                            strength,
                        ) { ok, _ ->
                            if (ok) {
                                editingShot = null
                                viewMode = GalleryViewMode.VIEWER
                            }
                        }
                    },
                )
            }
        }

        shotPendingDelete?.let { target ->
            AlertDialog(
                onDismissRequest = { shotPendingDelete = null },
                containerColor = RawFilmColors.SurfacePanel,
                titleContentColor = RawFilmColors.TextPrimary,
                textContentColor = RawFilmColors.TextSecondary,
                title = {
                    Text(
                        text = "Delete photo?",
                        style = RawFilmMonoStyle.copy(
                            color = RawFilmColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                        ),
                    )
                },
                text = {
                    Text(
                        text = buildString {
                            append("Removes ")
                            append(target.dngDisplayName ?: "${target.id}.dng")
                            append(" from ${MediaStoreSaver.DNG_RELATIVE_PATH}")
                            if (target.jpegUri != null) {
                                append(" and its paired ${target.jpegDisplayName} from ${MediaStoreSaver.JPEG_RELATIVE_PATH}")
                            }
                            append(".")
                        },
                        style = RawFilmMonoStyle.copy(
                            color = RawFilmColors.TextSecondary,
                            fontSize = 11.5.sp,
                        ),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            shotPendingDelete = null
                            showInfo = false
                            onDeleteShot(target)
                        },
                    ) {
                        Text(
                            text = "Delete",
                            style = RawFilmMonoStyle.copy(
                                color = RawFilmColors.ErrorRed,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                            ),
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { shotPendingDelete = null }) {
                        Text(
                            text = "Cancel",
                            style = RawFilmMonoStyle.copy(
                                color = RawFilmColors.TextPrimary,
                                fontSize = 12.sp,
                            ),
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun GalleryGridTile(
    shot: CapturedShot,
    thumbCache: MutableMap<String, Bitmap>,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val cacheKey = "${shot.id}_${shot.editRevision}"
    val cached = thumbCache[cacheKey]

    LaunchedEffect(cacheKey) {
        if (cached == null) {
            val loaded = withContext(Dispatchers.IO) {
                MediaStoreSaver.loadCenterSquareThumbnail(context, shot.displayUri, sizePx = 320)
            }
            if (loaded != null) {
                thumbCache[cacheKey] = loaded
            }
        }
    }

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF1A1A20))
            .clickable(onClick = onClick),
    ) {
        if (cached != null) {
            Image(
                bitmap = cached.asImageBitmap(),
                contentDescription = shot.recipe.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(34.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0x88000000)),
                    ),
                ),
        )

        RecipeLogoOrb(
            recipe = shot.recipe,
            size = 22.dp,
            glowAlpha = 0.72f,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(5.dp),
        )
    }
}

@Composable
private fun ShotReviewPage(
    shot: CapturedShot,
    isCurrentPage: Boolean,
    showRawCompare: Boolean,
    isInfoOpen: Boolean,
    onScaleChanged: (Float) -> Unit,
    onSwipeUpInfo: () -> Unit,
    onSwipeDownInfo: () -> Unit,
) {
    val context = LocalContext.current
    var scale by remember(shot.id, shot.editRevision) { mutableFloatStateOf(1f) }
    var offsetX by remember(shot.id, shot.editRevision) { mutableFloatStateOf(0f) }
    var offsetY by remember(shot.id, shot.editRevision) { mutableFloatStateOf(0f) }
    var loadedBitmap by remember(shot.id, shot.editRevision, showRawCompare) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(shot.id, shot.editRevision, showRawCompare) { mutableStateOf(true) }

    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage) {
            scale = 1f
            offsetX = 0f
            offsetY = 0f
        } else {
            onScaleChanged(scale)
        }
    }

    LaunchedEffect(shot.id, shot.editRevision, showRawCompare) {
        isLoading = true
        val bitmap = withContext(Dispatchers.IO) {
            if (showRawCompare && shot.rawCompareFilePath != null) {
                decodeFileSafely(shot.rawCompareFilePath, maxDim = 2560)
            } else {
                MediaStoreSaver.decodeOrientedBitmap(context.contentResolver, shot.displayUri, maxDim = 2560)
            }
        }
        loadedBitmap = bitmap
        isLoading = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(shot.id, shot.editRevision) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            scale = 2.5f
                        }
                        onScaleChanged(scale)
                    },
                )
            }
            .pointerInput(shot.id, shot.editRevision, isInfoOpen) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var totalDx = 0f
                    var totalDy = 0f
                    var infoTriggered = false
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2 || scale > 1.02f) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val nextScale = (scale * zoomChange).coerceIn(1f, 6f)
                            scale = nextScale
                            onScaleChanged(nextScale)
                            if (nextScale > 1f) {
                                val maxPanX = (nextScale - 1f) * size.width * 0.5f
                                val maxPanY = (nextScale - 1f) * size.height * 0.5f
                                offsetX = (offsetX + panChange.x).coerceIn(-maxPanX, maxPanX)
                                offsetY = (offsetY + panChange.y).coerceIn(-maxPanY, maxPanY)
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                            event.changes.forEach { change ->
                                if (change.positionChanged()) change.consume()
                            }
                        } else if (!infoTriggered && pressedCount == 1) {
                            val change = event.changes.first()
                            val delta = change.position - change.previousPosition
                            totalDx += delta.x
                            totalDy += delta.y
                            // Only intercept clear vertical swipes so HorizontalPager remains smooth.
                            if (totalDy < -72f && abs(totalDy) > abs(totalDx) * 1.4f) {
                                infoTriggered = true
                                change.consume()
                                onSwipeUpInfo()
                            } else if (isInfoOpen && totalDy > 72f && abs(totalDy) > abs(totalDx) * 1.4f) {
                                infoTriggered = true
                                change.consume()
                                onSwipeDownInfo()
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val bmp = loadedBitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = shot.recipe.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY,
                    ),
            )
        } else if (isLoading) {
            CircularProgressIndicator(
                color = RawFilmColors.AmberAccent,
                strokeWidth = 2.dp,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
private fun ShotDetailsSheet(
    shot: CapturedShot,
    onDismiss: () -> Unit,
) {
    val r = shot.recipe
    var dragAccum by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .background(Color(0xF5121216))
            .border(0.75.dp, RawFilmColors.BorderSubtle, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { dragAccum = 0f },
                    onDragEnd = {
                        if (dragAccum > 72f) onDismiss()
                        dragAccum = 0f
                    },
                    onDragCancel = { dragAccum = 0f },
                    onVerticalDrag = { change, dragAmount ->
                        if (dragAmount > 0f) {
                            dragAccum += dragAmount
                            change.consume()
                        }
                    },
                )
            }
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Drag handle
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .width(40.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0x55F5F5F7))
                .clickable(onClick = onDismiss),
        )

        // Recipe header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RecipeLogoOrb(recipe = r, size = 28.dp, glowAlpha = 0.72f)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = r.name,
                    style = RawFilmMonoStyle.copy(
                        color = RawFilmColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                val wbLockStr = if (r.wbKelvin > 0) "${r.wbKelvin}K" else "AWB"
                val strengthSuffix = if (shot.recipeStrength < 0.995f) {
                    " · ${(shot.recipeStrength * 100f).roundToInt()}%"
                } else {
                    ""
                }
                Text(
                    text = "${r.colorProfileLabel()} · $wbLockStr · DR${r.dynamicRange} · " +
                        String.format(Locale.US, "%+.1f EV", r.exposureBiasEv) + strengthSuffix,
                    style = RawFilmMonoStyle.copy(
                        color = RawFilmColors.AmberAccent,
                        fontSize = 11.sp,
                    ),
                )
            }
        }

        Text(
            text = "R${String.format(Locale.US, "%+d", r.wbTempShift)}/B${String.format(Locale.US, "%+d", r.wbTintShift)}" +
                (if (r.greenTint != 0f) " G${String.format(Locale.US, "%+.2f", r.greenTint)}" else "") +
                " · H${String.format(Locale.US, "%+.1f", r.highlightTone)} S${String.format(Locale.US, "%+.1f", r.shadowTone)}" +
                " · Sat ${String.format(Locale.US, "%+.2f", r.saturation)} · Clr ${String.format(Locale.US, "%+.1f", r.clarity)}",
            style = RawFilmMonoStyle.copy(color = RawFilmColors.TextSecondary, fontSize = 10.5.sp),
        )

        HorizontalDivider(thickness = 0.5.dp, color = RawFilmColors.BorderSubtle)

        // Camera specs grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            DetailStat("SHUTTER", ManualControlUtils.formatShutterSpeed(shot.exposureTimeNs))
            DetailStat("ISO", if (shot.iso > 0) shot.iso.toString() else "--")
            DetailStat("APERTURE", if (shot.aperture > 0f) String.format(Locale.US, "f/%.1f", shot.aperture) else "--")
            DetailStat("FOCAL", if (shot.focalLengthMm > 0f) String.format(Locale.US, "%.1fmm", shot.focalLengthMm) else "--")
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            DetailStat("LENS", shot.lensLabel)
            DetailStat("RES", if (shot.width > 0 && shot.height > 0) "${shot.width}×${shot.height}" else "--")
            DetailStat("STACK", if (shot.stackedFrames > 1) "${shot.stackedFrames}×" else "1×")
            DetailStat("NR", if (shot.noiseReductionLevel > 0) "${shot.noiseReductionLevel}" else "OFF")
        }

        HorizontalDivider(thickness = 0.5.dp, color = RawFilmColors.BorderSubtle)

        // Storage paths
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = "DNG: ${MediaStoreSaver.DNG_RELATIVE_PATH}/${shot.dngDisplayName ?: "${shot.id}.dng"}",
                style = RawFilmMonoStyle.copy(color = RawFilmColors.TextSecondary, fontSize = 10.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (shot.jpegUri != null) {
                    "JPG: ${MediaStoreSaver.JPEG_RELATIVE_PATH}/${shot.jpegDisplayName}"
                } else {
                    "JPG: Not yet rendered (save in Edit to create)"
                },
                style = RawFilmMonoStyle.copy(color = RawFilmColors.TextSecondary, fontSize = 10.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DetailStat(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = RawFilmMonoStyle.copy(
                color = RawFilmColors.TextSecondary,
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
        Text(
            text = value,
            style = RawFilmMonoStyle.copy(
                color = RawFilmColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}

@Composable
private fun ToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) RawFilmColors.AmberAccent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            style = RawFilmMonoStyle.copy(
                color = if (selected) RawFilmColors.TrueBlack else RawFilmColors.TextPrimary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 11.sp,
            ),
        )
    }
}

@Composable
private fun ReviewCircleButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean = false,
    iconTint: Color? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(if (active) RawFilmColors.AmberAccent else RawFilmColors.SurfacePill)
            .border(
                0.75.dp,
                if (active) RawFilmColors.AmberAccent else RawFilmColors.BorderSubtle,
                CircleShape,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = when {
                active -> RawFilmColors.TrueBlack
                iconTint != null -> iconTint
                else -> RawFilmColors.TextPrimary
            },
            modifier = Modifier.size(19.dp),
        )
    }
}

private fun decodeFileSafely(path: String, maxDim: Int): Bitmap? = try {
    val file = File(path)
    if (!file.exists()) return null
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
