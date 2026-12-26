package com.aditya.universallivecapsule.ui.capsule

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aditya.universallivecapsule.engine.DownloadTelemetryParser
import com.aditya.universallivecapsule.model.DownloadStatus
import com.aditya.universallivecapsule.model.LiveCapsuleActivity
import com.aditya.universallivecapsule.model.LiveCapsuleUiState
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun FloatingCapsuleHost(
    uiState: LiveCapsuleUiState,
    isExpanded: Boolean,
    isDeviceLocked: Boolean,
    onToggleExpand: (Boolean) -> Unit,
    onSelectActivity: (String) -> Unit,
    onOpenApp: (LiveCapsuleActivity) -> Unit,
    onOpenDownload: (Long) -> Unit,
    onCancelDownload: (Long) -> Unit,
    onDismissActivity: (String) -> Unit
) {
    val activities = uiState.activeActivities
    if (activities.isEmpty()) return

    val active = activities.firstOrNull { it.stableKey == uiState.selectedActivityKey }
        ?: activities.first()

    val hideSensitive = isDeviceLocked && uiState.settings.hideSensitiveWhenLocked && active.isSensitiveContent
    var dragOffsetX by remember(active.stableKey) { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .offset { IntOffset(dragOffsetX.roundToInt(), 0) }
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
            .pointerInput(active.stableKey, active.isClearable) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (abs(dragOffsetX) > 150f && active.isClearable) {
                            onDismissActivity(active.stableKey)
                        }
                        dragOffsetX = 0f
                    },
                    onDragCancel = { dragOffsetX = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        if (active.isClearable) {
                            dragOffsetX += dragAmount
                        }
                    }
                )
            }
    ) {
        AnimatedContent(
            targetState = isExpanded,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "capsuleExpandTransition"
        ) { expanded ->
            if (!expanded) {
                CollapsedCapsulePill(
                    activity = active,
                    totalActiveCount = activities.size,
                    hideSensitive = hideSensitive,
                    blurRadiusDp = uiState.settings.blurRadiusDp,
                    surfaceOpacity = uiState.settings.surfaceOpacity,
                    onClick = { onToggleExpand(true) }
                )
            } else {
                ExpandedCapsuleCard(
                    activity = active,
                    allActivities = activities,
                    allDownloads = uiState.activeDownloads,
                    hideSensitive = hideSensitive,
                    blurRadiusDp = uiState.settings.blurRadiusDp,
                    surfaceOpacity = uiState.settings.surfaceOpacity,
                    onCollapse = { onToggleExpand(false) },
                    onSelectActivity = onSelectActivity,
                    onOpenApp = { onOpenApp(active) },
                    onOpenDownload = onOpenDownload,
                    onCancelDownload = onCancelDownload,
                    onDismiss = { onDismissActivity(active.stableKey) }
                )
            }
        }
    }
}

@Composable
private fun CollapsedCapsulePill(
    activity: LiveCapsuleActivity,
    totalActiveCount: Int,
    hideSensitive: Boolean,
    blurRadiusDp: Float,
    surfaceOpacity: Float,
    onClick: () -> Unit
) {
    val visual = activity.visualIdentity
    val accent = Color(visual.accentColorArgb)
    val contentColor = Color(visual.onBackdropColorArgb)
    val dl = activity.downloadTelemetry

    DynamicArtworkCapsuleSurface(
        visual = visual,
        cornerRadius = 26.dp,
        blurRadiusDp = blurRadiusDp * 0.7f,
        surfaceOpacity = surfaceOpacity,
        modifier = Modifier
            .widthIn(min = 168.dp, max = 312.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            AppBadgeWithProgressRing(
                activity = activity,
                sizeDp = 28
            )

            Spacer(Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f, fill = false)) {
                val primaryText = when {
                    hideSensitive -> visual.appName
                    dl != null -> "${dl.formattedSlotNumber} ${dl.fileName}"
                    else -> activity.title
                }
                Text(
                    text = primaryText,
                    color = contentColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                val secondaryText = when {
                    hideSensitive -> "Sensitive content hidden"
                    dl != null -> buildList {
                        dl.progressPercent?.let { add("$it%") }
                        dl.speedBytesPerSec?.let { add(DownloadTelemetryParser.formatSpeed(it)) }
                        if (isEmpty()) add(dl.status.label)
                    }.joinToString(" • ")
                    else -> activity.subtitle
                }
                if (secondaryText.isNotBlank()) {
                    Text(
                        text = secondaryText,
                        color = contentColor.copy(alpha = 0.78f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (dl?.progressPercent != null) {
                Spacer(Modifier.width(8.dp))
                Surface(
                    color = accent.copy(alpha = 0.24f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = "${dl.progressPercent}%",
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            if (totalActiveCount > 1) {
                Spacer(Modifier.width(6.dp))
                Surface(
                    color = Color.White.copy(alpha = 0.16f),
                    shape = CircleShape
                ) {
                    Text(
                        text = "+${totalActiveCount - 1}",
                        color = contentColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpandedCapsuleCard(
    activity: LiveCapsuleActivity,
    allActivities: List<LiveCapsuleActivity>,
    allDownloads: List<LiveCapsuleActivity>,
    hideSensitive: Boolean,
    blurRadiusDp: Float,
    surfaceOpacity: Float,
    onCollapse: (() -> Unit)?,
    onSelectActivity: (String) -> Unit,
    onOpenApp: () -> Unit,
    onOpenDownload: (Long) -> Unit,
    onCancelDownload: (Long) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visual = activity.visualIdentity
    val contentColor = Color(visual.onBackdropColorArgb)
    val accent = Color(visual.accentColorArgb)
    val dl = activity.downloadTelemetry

    DynamicArtworkCapsuleSurface(
        visual = visual,
        cornerRadius = 28.dp,
        blurRadiusDp = blurRadiusDp,
        surfaceOpacity = surfaceOpacity,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                AppBadgeWithProgressRing(activity = activity, sizeDp = 42)
                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = visual.appName,
                            color = contentColor,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            color = accent.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = dl?.let { "${it.formattedSlotNumber} • ${it.status.label}" }
                                    ?: activity.type.displayLabel,
                                color = accent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Text(
                        text = if (hideSensitive) "Unlock device to view details" else activity.title,
                        color = contentColor.copy(alpha = 0.92f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (onCollapse != null) {
                    IconButton(onClick = onCollapse, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.ExpandLess,
                            contentDescription = "Collapse",
                            tint = contentColor.copy(alpha = 0.85f)
                        )
                    }
                }
                if (activity.isClearable) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss",
                            tint = contentColor.copy(alpha = 0.85f)
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            if (hideSensitive) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = contentColor.copy(alpha = 0.7f),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Private notification content protected on lock screen",
                        color = contentColor.copy(alpha = 0.75f),
                        fontSize = 12.sp
                    )
                }
            } else if (dl != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    visual.primaryArtwork?.takeIf { !it.isRecycled }?.let { thumb ->
                        val img = remember(visual.artworkFingerprint, thumb) { thumb.asImageBitmap() }
                        Image(
                            bitmap = img,
                            contentDescription = "File preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Spacer(Modifier.width(12.dp))
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = dl.status.label,
                                color = contentColor.copy(alpha = 0.8f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = dl.progressPercent?.let { "$it%" }
                                    ?: if (dl.isIndeterminate) "In progress" else "",
                                color = accent,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Spacer(Modifier.height(6.dp))

                        val animatedProgress by animateFloatAsState(
                            targetValue = (dl.progressPercent ?: 0) / 100f,
                            animationSpec = spring(stiffness = Spring.StiffnessLow),
                            label = "downloadLinearBar"
                        )

                        if (dl.isIndeterminate && dl.progressPercent == null) {
                            LinearProgressIndicator(
                                color = accent,
                                trackColor = Color.White.copy(alpha = 0.16f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { animatedProgress },
                                color = accent,
                                trackColor = Color.White.copy(alpha = 0.16f),
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }

                        Spacer(Modifier.height(8.dp))

                        // Responsive FlowRow prevents clipping on narrow screens while showing all real telemetry
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val transferLabel = if (dl.status == DownloadStatus.UPLOADING || dl.status == DownloadStatus.UPLOAD_COMPLETED) {
                                "Uploaded"
                            } else {
                                "Downloaded"
                            }

                            if (dl.downloadedBytes != null && dl.totalBytes != null) {
                                MetricChip(
                                    label = transferLabel,
                                    value = "${DownloadTelemetryParser.formatBytes(dl.downloadedBytes)} / ${DownloadTelemetryParser.formatBytes(dl.totalBytes)}",
                                    contentColor = contentColor
                                )
                            } else if (dl.downloadedBytes != null && dl.downloadedBytes > 0L) {
                                MetricChip(
                                    label = transferLabel,
                                    value = DownloadTelemetryParser.formatBytes(dl.downloadedBytes),
                                    contentColor = contentColor
                                )
                            }

                            dl.remainingBytes?.takeIf { it > 0L && !dl.status.isTerminal }?.let { remBytes ->
                                MetricChip(
                                    label = "Remaining Size",
                                    value = DownloadTelemetryParser.formatBytes(remBytes),
                                    contentColor = contentColor
                                )
                            }

                            dl.speedBytesPerSec?.let { speed ->
                                MetricChip(
                                    label = "Speed",
                                    value = DownloadTelemetryParser.formatSpeed(speed),
                                    contentColor = contentColor
                                )
                            }

                            dl.etaSeconds?.let { eta ->
                                MetricChip(
                                    label = "ETA",
                                    value = DownloadTelemetryParser.formatDuration(eta),
                                    contentColor = contentColor
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    visual.primaryArtwork?.takeIf { !it.isRecycled }?.let { art ->
                        val img = remember(visual.artworkFingerprint, art) { art.asImageBitmap() }
                        Image(
                            bitmap = img,
                            contentDescription = "Notification artwork",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(58.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Text(
                        text = activity.expandedText.ifBlank { activity.subtitle },
                        color = contentColor.copy(alpha = 0.86f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            AnimatedVisibility(visible = allDownloads.size > 1) {
                Column {
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(allDownloads, key = { "slot_${it.stableKey}" }) { dlItem ->
                            val t = dlItem.downloadTelemetry ?: return@items
                            val isSelected = dlItem.stableKey == activity.stableKey
                            Surface(
                                color = if (isSelected) accent.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.10f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.clickable { onSelectActivity(dlItem.stableKey) }
                            ) {
                                Text(
                                    text = "${t.formattedSlotNumber} ${dlItem.visualIdentity.appName} • ${t.progressPercent?.let { "$it%" } ?: t.status.label}",
                                    color = contentColor,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = allActivities.size > 1 && allDownloads.size <= 1) {
                Column {
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(allActivities.take(6), key = { "tab_${it.stableKey}" }) { item ->
                            val isSelected = item.stableKey == activity.stableKey
                            Surface(
                                color = if (isSelected) accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.10f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.clickable { onSelectActivity(item.stableKey) }
                            ) {
                                Text(
                                    text = item.visualIdentity.appName,
                                    color = contentColor,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = 4.dp)
            ) {
                item(key = "open_app") {
                    FilledTonalButton(
                        onClick = onOpenApp,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = accent.copy(alpha = 0.24f),
                            contentColor = contentColor
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Open App", fontSize = 12.sp)
                    }
                }

                if (dl?.downloadManagerId != null && dl.status == DownloadStatus.COMPLETED) {
                    item(key = "open_download") {
                        FilledTonalButton(
                            onClick = { onOpenDownload(dl.downloadManagerId) },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color(0xFF10B981).copy(alpha = 0.28f),
                                contentColor = contentColor
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileOpen,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Open Download", fontSize = 12.sp)
                        }
                    }
                }

                if (dl?.downloadManagerId != null && !dl.status.isTerminal) {
                    item(key = "cancel_download") {
                        FilledTonalButton(
                            onClick = { onCancelDownload(dl.downloadManagerId) },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color(0xFFEF4444).copy(alpha = 0.26f),
                                contentColor = contentColor
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("Cancel", fontSize = 12.sp)
                        }
                    }
                }

                items(activity.actions.take(3), key = { it.id }) { action ->
                    FilledTonalButton(
                        onClick = {
                            runCatching { action.pendingIntent?.send() }
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (action.isDestructive) {
                                Color(0xFFEF4444).copy(alpha = 0.24f)
                            } else {
                                Color.White.copy(alpha = 0.14f)
                            },
                            contentColor = contentColor
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text(action.title, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppBadgeWithProgressRing(
    activity: LiveCapsuleActivity,
    sizeDp: Int
) {
    val visual = activity.visualIdentity
    val accent = Color(visual.accentColorArgb)
    val pct = activity.downloadTelemetry?.progressPercent ?: activity.progressPercent
    val sweepAngle by animateFloatAsState(
        targetValue = if (pct != null) (pct / 100f) * 360f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "ringProgress"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size((sizeDp + 6).dp)
    ) {
        if (pct != null) {
            Canvas(modifier = Modifier.size((sizeDp + 6).dp)) {
                drawArc(
                    color = Color.White.copy(alpha = 0.16f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    color = accent,
                    startAngle = -90f,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        val iconBitmap = visual.appIcon ?: visual.primaryArtwork
        if (iconBitmap != null && !iconBitmap.isRecycled) {
            val img = remember(visual.packageName, iconBitmap) { iconBitmap.asImageBitmap() }
            Image(
                bitmap = img,
                contentDescription = visual.appName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(sizeDp.dp)
                    .clip(CircleShape)
            )
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(sizeDp.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.35f))
            ) {
                Icon(
                    imageVector = Icons.Rounded.DownloadDone,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size((sizeDp * 0.55f).dp)
                )
            }
        }
    }
}

@Composable
private fun MetricChip(
    label: String,
    value: String,
    contentColor: Color
) {
    Column {
        Text(
            text = label,
            color = contentColor.copy(alpha = 0.62f),
            fontSize = 10.sp
        )
        Text(
            text = value,
            color = contentColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
