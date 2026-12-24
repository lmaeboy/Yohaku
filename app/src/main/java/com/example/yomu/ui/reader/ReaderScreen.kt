package com.example.yomu.ui.reader

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import com.example.yomu.data.database.ChapterEntity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    imageUrl: String?,
    viewModel: ReaderViewModel,
    onPreviousPage: (Boolean) -> Unit,
    onNextPage: () -> Unit,
    onBackClick: () -> Unit,
    currentPage: Int = 1,
    totalPages: Int = 1,
    chapters: List<ChapterEntity> = emptyList(),
    currentChapterIndex: Int = -1,
    onSelectChapter: ((Int) -> Unit)? = null
) {
    val panels by viewModel.panels.collectAsState()
    val currentPanelIndex by viewModel.currentPanelIndex.collectAsState()
    val isProcessing by viewModel.isProcessing.collectAsState()
    val loadError by viewModel.loadError.collectAsState()
    val debugBitmap by viewModel.debugBitmap.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    
    val confidence by viewModel.confidenceThreshold.collectAsState()
    val minArea by viewModel.minAreaPercentage.collectAsState()
    val padding by viewModel.paddingPercentage.collectAsState()
    val isDebugMode by viewModel.isDebugMode.collectAsState()
    val isTextDetectionEnabled by viewModel.isTextDetectionEnabled.collectAsState()

    var showOverlay by remember { mutableStateOf(false) }
    var showSettingsOverlay by remember { mutableStateOf(false) }
    var showChapterMenu by remember { mutableStateOf(false) }

    // Manual Zoom & Pan
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    // Reset manual zoom when panel index changes
    LaunchedEffect(currentPanelIndex) {
        scale = 1f
        offsetX = 0f
        offsetY = 0f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable { showOverlay = !showOverlay }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 5f)
                    offsetX += pan.x * scale
                    offsetY += pan.y * scale
                }
            }
    ) {
        if (imageUrl != null) {
            val contentScale = ContentScale.Fit
            val imageW by viewModel.imageWidth.collectAsState()
            val imageH by viewModel.imageHeight.collectAsState()

            val animLeft = remember { Animatable(0f) }
            val animTop = remember { Animatable(0f) }
            val animRight = remember { Animatable(1f) }
            val animBottom = remember { Animatable(1f) }
            
            var lastPage by remember { mutableIntStateOf(currentPage) }

            LaunchedEffect(currentPage, currentPanelIndex, panels) {
                val targetRect = if (currentPanelIndex >= 0 && panels.isNotEmpty() && currentPanelIndex < panels.size) {
                    panels[currentPanelIndex].rect
                } else {
                    android.graphics.RectF(0f, 0f, 1f, 1f)
                }
                
                if (lastPage != currentPage) {
                    // Page changed, snap immediately!
                    animLeft.snapTo(targetRect.left)
                    animTop.snapTo(targetRect.top)
                    animRight.snapTo(targetRect.right)
                    animBottom.snapTo(targetRect.bottom)
                    lastPage = currentPage
                } else {
                    // Same page, animate smoothly!
                    launch { animLeft.animateTo(targetRect.left, tween(400, easing = FastOutSlowInEasing)) }
                    launch { animTop.animateTo(targetRect.top, tween(400, easing = FastOutSlowInEasing)) }
                    launch { animRight.animateTo(targetRect.right, tween(400, easing = FastOutSlowInEasing)) }
                    launch { animBottom.animateTo(targetRect.bottom, tween(400, easing = FastOutSlowInEasing)) }
                }
            }

            val transformModifier = Modifier.graphicsLayer {
                val w = size.width
                val h = size.height
                
                val fitScale = minOf(w / imageW, h / imageH)
                val drawW = imageW * fitScale
                val drawH = imageH * fitScale
                
                val panelCenterX = (animLeft.value + animRight.value) / 2f
                val panelCenterY = (animTop.value + animBottom.value) / 2f
                val panelWidthFrac = animRight.value - animLeft.value
                val panelHeightFrac = animBottom.value - animTop.value
                
                val panelW = panelWidthFrac * drawW
                val panelH = panelHeightFrac * drawH
                
                val safePanelW = if (panelW > 0) panelW else 1f
                val safePanelH = if (panelH > 0) panelH else 1f
                
                val zoomScale = minOf(w / safePanelW, h / safePanelH).coerceAtMost(5f) * scale
                
                scaleX = zoomScale
                scaleY = zoomScale
                
                translationX = drawW * (0.5f - panelCenterX) * zoomScale + offsetX
                translationY = drawH * (0.5f - panelCenterY) * zoomScale + offsetY
            }

            if (isDebugMode && debugBitmap != null && currentPanelIndex == -1) {
                Image(
                    bitmap = debugBitmap!!.asImageBitmap(),
                    contentDescription = "Debug Page",
                    modifier = Modifier.fillMaxSize().then(transformModifier),
                    contentScale = contentScale
                )
            } else {
                val currentBitmap by viewModel.currentBitmap.collectAsState()
                if (currentBitmap != null) {
                    Image(
                        bitmap = currentBitmap!!.asImageBitmap(),
                        contentDescription = "Manga Page",
                        modifier = Modifier.fillMaxSize().then(transformModifier),
                        contentScale = contentScale
                    )
                }
            }
        }

        if (isProcessing) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
        }

        // Invisible tap zones for navigation
        Row(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(1f)
                    .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {
                        if (currentPanelIndex > -1) {
                            viewModel.previousPanel()
                        } else {
                            onPreviousPage(true)
                        }
                    }
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(1f)
                    .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {
                        showOverlay = !showOverlay
                    }
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(1f)
                    .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) {
                        if (currentPanelIndex < panels.size - 1) {
                            viewModel.nextPanel()
                        } else {
                            onNextPage()
                        }
                    }
            )
        }

        if (loadError && !isProcessing) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Couldn't load this page",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(onClick = { viewModel.retryCurrentPage(context) }) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Retry")
                }
            }
        }

        // Tachiyomi-style Overlay
        if (showOverlay) {
            // Top Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(8.dp)
                    .align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    IconButton(onClick = { showSettingsOverlay = !showSettingsOverlay }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Color.White)
                    }
                }
            }

            // Chapter Selection Menu (translucent, see-thru, ~50% screen height)
            if (showChapterMenu && chapters.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.5f)
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 90.dp, start = 12.dp, end = 12.dp)
                        .background(
                            Color.Black.copy(alpha = 0.85f),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
                        )
                        .padding(12.dp)
                ) {
                    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

                    LaunchedEffect(showChapterMenu, currentChapterIndex) {
                        if (currentChapterIndex in chapters.indices) {
                            listState.scrollToItem(maxOf(0, currentChapterIndex - 2))
                        }
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Select Chapter (${currentChapterIndex + 1} / ${chapters.size})",
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                            )
                            IconButton(onClick = { showChapterMenu = false }) {
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Collapse Menu", tint = Color.White)
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        HorizontalDivider(color = Color.White.copy(alpha = 0.3f))
                        Spacer(modifier = Modifier.height(4.dp))

                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxWidth().weight(1f)
                        ) {
                            itemsIndexed(chapters) { index, chapter ->
                                val isSelected = index == currentChapterIndex
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                            else Color.Transparent,
                                            shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
                                        )
                                        .clickable {
                                            onSelectChapter?.invoke(index)
                                            showChapterMenu = false
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = chapter.name,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal
                                    )
                                    if (chapter.isRead) {
                                        Text(
                                            text = "Read",
                                            color = Color.Gray,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(16.dp)
                    .align(Alignment.BottomCenter)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { onPreviousPage(false) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous Page", tint = Color.White)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(onClick = { showChapterMenu = !showChapterMenu }) {
                            Icon(
                                imageVector = if (showChapterMenu) Icons.Default.KeyboardArrowDown else androidx.compose.material.icons.Icons.Default.KeyboardArrowUp,
                                contentDescription = "Chapter Browser",
                                tint = Color.White
                            )
                        }
                        Text(
                            text = "$currentPage / $totalPages",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    IconButton(onClick = onNextPage) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next Page", tint = Color.White)
                    }
                }
            }
        }

        // Reader settings use a Material 3 bottom sheet. Values are applied once
        // when the user confirms, avoiding expensive AI reprocessing on every tick.
        if (showSettingsOverlay) {
            ReaderSettingsSheet(
                confidence = confidence,
                minArea = minArea,
                padding = padding,
                isDebugMode = isDebugMode,
                isTextDetectionEnabled = isTextDetectionEnabled,
                onDismiss = { showSettingsOverlay = false },
                onApply = { updatedConfidence, updatedMinArea, updatedPadding, updatedDebug, updatedTextDetection ->
                    viewModel.applySettings(
                        updatedConfidence,
                        updatedMinArea,
                        updatedPadding,
                        updatedDebug,
                        updatedTextDetection
                    )
                    showSettingsOverlay = false
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSettingsSheet(
    confidence: Float,
    minArea: Float,
    padding: Float,
    isDebugMode: Boolean,
    isTextDetectionEnabled: Boolean,
    onDismiss: () -> Unit,
    onApply: (Float, Float, Float, Boolean, Boolean) -> Unit
) {
    var draftConfidence by remember(confidence) { mutableFloatStateOf(confidence) }
    var draftMinArea by remember(minArea) { mutableFloatStateOf(minArea) }
    var draftPadding by remember(padding) { mutableFloatStateOf(padding) }
    var draftDebug by remember(isDebugMode) { mutableStateOf(isDebugMode) }
    var draftTextDetection by remember(isTextDetectionEnabled) { mutableStateOf(isTextDetectionEnabled) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Guided view",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
            )
            Text(
                text = "Fine-tune panel detection for this manga.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(20.dp))

            ReaderSettingSlider(
                icon = { Icon(Icons.Default.CropFree, contentDescription = null) },
                title = "Detection confidence",
                supportingText = "Higher values ignore uncertain panel boundaries.",
                value = draftConfidence,
                valueLabel = "${(draftConfidence * 100).toInt()}%",
                valueRange = 0.05f..0.95f,
                onValueChange = { draftConfidence = it }
            )

            ReaderSettingSlider(
                icon = { Icon(Icons.Default.CropFree, contentDescription = null) },
                title = "Minimum panel size",
                supportingText = "Filters out small shapes that are unlikely to be panels.",
                value = draftMinArea,
                valueLabel = "${"%.1f".format(draftMinArea * 100)}%",
                valueRange = 0.005f..0.1f,
                onValueChange = { draftMinArea = it }
            )

            ReaderSettingSlider(
                icon = { Icon(Icons.Default.CropFree, contentDescription = null) },
                title = "Frame padding",
                supportingText = "Controls how much artwork remains visible around a panel.",
                value = draftPadding,
                valueLabel = "${(draftPadding * 100).toInt()}%",
                valueRange = -0.3f..0.5f,
                onValueChange = { draftPadding = it }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            ReaderSettingSwitch(
                icon = { Icon(Icons.Default.TextFields, contentDescription = null) },
                title = "Use text recognition helper",
                supportingText = "Helps recover missed panel context without treating every text box as a separate step.",
                checked = draftTextDetection,
                onCheckedChange = { draftTextDetection = it }
            )

            ReaderSettingSwitch(
                icon = { Icon(Icons.Default.BugReport, contentDescription = null) },
                title = "Show detection boxes",
                supportingText = "Developer overlay for checking panel and text detection.",
                checked = draftDebug,
                onCheckedChange = { draftDebug = it }
            )

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        draftConfidence = 0.25f
                        draftMinArea = 0.025f
                        draftPadding = 0.10f
                        draftDebug = false
                        draftTextDetection = false
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Reset")
                }
                Button(
                    onClick = {
                        onApply(draftConfidence, draftMinArea, draftPadding, draftDebug, draftTextDetection)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Apply")
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ReaderSettingSlider(
    icon: @Composable () -> Unit,
    title: String,
    supportingText: String,
    value: Float,
    valueLabel: String,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) { icon() }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
                Text(
                    supportingText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(valueLabel, style = MaterialTheme.typography.labelLarge)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = valueRange)
    }
}

@Composable
private fun ReaderSettingSwitch(
    icon: @Composable () -> Unit,
    title: String,
    supportingText: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) { icon() }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
            Text(
                supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
