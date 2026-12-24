package dev.codacom.ui.components

import android.annotation.SuppressLint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.codacom.R
import dev.codacom.api.Message
import dev.codacom.api.Part
import dev.codacom.ui.decodeBase64Image
import dev.codacom.ui.isAlignedDiagram
import dev.codacom.ui.splitTextBlocks
import dev.codacom.ui.timeAgo
import dev.codacom.ui.toolImages
import dev.codacom.ui.toolOutput
import dev.codacom.ui.toolSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

private val prettyJson = Json { prettyPrint = true }

/**
 * Bundled terminal font: JetBrains Mono has the whole box-drawing and block
 * ranges, so ASCII diagrams and tables keep their alignment. Letter spacing is
 * forced to zero, otherwise the Material styles add tracking and break columns.
 */
private val Mono = FontFamily(Font(R.font.jetbrains_mono))

private fun mono(style: TextStyle): TextStyle = style.copy(fontFamily = Mono, letterSpacing = 0.sp)

@Composable
fun MessageList(
    messages: List<Message>,
    running: Boolean,
    sessionId: String,
    activity: String? = null,
    hasOlder: Boolean = false,
    onLoadOlder: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var initialScrollDone by remember(sessionId) { mutableStateOf(false) }
    var hasUnread by remember(sessionId) { mutableStateOf(false) }
    // "follow" means: stay glued to the bottom as the agent writes. It is only
    // changed by a real scroll gesture, never by content growth, otherwise the
    // list would detach itself as soon as a message arrives.
    var follow by remember(sessionId) { mutableStateOf(true) }
    var fullscreen by remember(sessionId) { mutableStateOf<Viewer?>(null) }

    val atBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            info.totalItemsCount == 0 || last == null || last.index >= info.totalItemsCount - 2
        }
    }

    val stamp = messages.lastOrNull()?.let { last ->
        "${last.id}:${last.content.size}:${last.content.sumOf { it.text?.length ?: 0 }}"
    } ?: ""
    val olderOffset = if (hasOlder) 1 else 0
    val lastRow = olderOffset + if (running) messages.size else messages.lastIndex

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) {
                follow = !listState.canScrollForward
                if (follow) hasUnread = false
            }
        }
    }

    LaunchedEffect(stamp, messages.size, running) {
        if (messages.isEmpty()) return@LaunchedEffect
        when {
            !initialScrollDone -> {
                // A huge offset is clamped to the maximum: the last row is pinned
                // to the bottom even while it grows (streaming text, new parts).
                listState.scrollToItem(lastRow, Int.MAX_VALUE)
                initialScrollDone = true
                hasUnread = false
            }

            follow -> {
                listState.scrollToItem(lastRow, Int.MAX_VALUE)
                hasUnread = false
            }

            else -> hasUnread = true
        }
    }

    LaunchedEffect(atBottom) {
        if (atBottom) hasUnread = false
    }

    Box(modifier.fillMaxWidth()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (hasOlder) {
                item(key = "older") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        TextButton(onClick = onLoadOlder) {
                            Text(stringResource(R.string.load_older))
                        }
                    }
                }
            }
            items(messages, key = { it.id }) { message ->
                MessageItem(
                    message,
                    onImageClick = { fullscreen = Viewer.Photo(it) },
                    onDiagramClick = { fullscreen = Viewer.Diagram(it) },
                )
            }
            if (running) {
                item(key = "running") {
                    Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            activity ?: stringResource(R.string.agent_working),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        fullscreen?.let { target ->
            when (target) {
                is Viewer.Photo -> ImageViewer(target.data) { fullscreen = null }
                is Viewer.Diagram -> DiagramViewer(target.text) { fullscreen = null }
            }
        }

        if (!atBottom && messages.isNotEmpty()) {
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.End,
            ) {
                if (hasUnread) {
                    Text(
                        stringResource(R.string.new_message),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                BadgedBox(badge = { if (hasUnread) Badge() }) {
                    SmallFloatingActionButton(
                        onClick = {
                            follow = true
                            scope.launch {
                                listState.animateScrollToItem(lastRow)
                                hasUnread = false
                            }
                        },
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Icon(Icons.Default.ArrowDownward, contentDescription = stringResource(R.string.jump_to_latest))
                    }
                }
            }
        }
    }
}

/** What the full-screen zoomable viewer is showing. */
private sealed interface Viewer {
    data class Photo(val data: String) : Viewer
    data class Diagram(val text: String) : Viewer
}

@Composable
private fun MessageItem(
    message: Message,
    onImageClick: (String) -> Unit,
    onDiagramClick: (String) -> Unit,
) {
    when (message.type) {
        "user" -> UserMessage(message, onImageClick)
        "assistant" -> AssistantMessage(message, onImageClick, onDiagramClick)
        "shell" -> ShellMessage(message, onDiagramClick)
        "idle" -> IdleMessage(message)
        "system", "compaction", "skill", "synthetic", "agent-switched", "model-switched", "location-switched" ->
            MetaMessage(message)
        else -> MetaMessage(message)
    }
}

@Composable
private fun UserMessage(message: Message, onImageClick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp),
            modifier = Modifier.fillMaxWidth(0.9f),
        ) {
            Column(Modifier.padding(12.dp)) {
                if (message.files.isNotEmpty()) {
                    message.files.forEach { attachment ->
                        val data = attachment.data
                        if (attachment.mime?.startsWith("image/") == true && !data.isNullOrBlank()) {
                            AttachmentThumb(
                                data = data,
                                key = message.id + ":" + (attachment.name ?: ""),
                                onClick = { onImageClick(data) },
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                }
                if (message.text.orEmpty().isNotBlank()) {
                    SelectionContainer {
                        Text(message.text.orEmpty(), style = mono(MaterialTheme.typography.bodyMedium))
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    timeAgo(LocalContext.current, message.time.created),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.align(Alignment.End),
                )
            }
        }
    }
}

@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
private fun AttachmentThumb(
    data: String,
    key: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, key) {
        value = withContext(Dispatchers.Default) { dev.codacom.ui.decodeBase64Image(data, 900) }
    }
    bitmap?.let {
        Image(
            bitmap = it.asImageBitmap(),
            contentDescription = null,
            modifier = modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp)
                .clip(RoundedCornerShape(10.dp))
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
private fun AssistantMessage(
    message: Message,
    onImageClick: (String) -> Unit,
    onDiagramClick: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        message.content.forEachIndexed { index, part ->
            when (part.type) {
                "text" -> RichText(part.text.orEmpty(), onDiagramClick)
                "reasoning" -> ReasoningBlock(part, "reasoning-$index")
                "tool" -> ToolCard(part, onImageClick, onDiagramClick)
                else -> part.text?.let { RichText(it, onDiagramClick) }
            }
        }
    }
}

@SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
private fun ImageViewer(data: String, onDismiss: () -> Unit) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, data) {
        value = withContext(Dispatchers.Default) { decodeBase64Image(data, 2048) }
    }
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 5f)
        offset = if (scale > 1f) offset + panChange else Offset.Zero
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) { detectTapGestures(onTap = { onDismiss() }) }
                .transformable(transform),
            contentAlignment = Alignment.Center,
        ) {
            bitmap?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        ),
                    contentScale = ContentScale.Fit,
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
            ) {
                Icon(Icons.Default.Close, contentDescription = null, tint = Color.White)
            }
        }
    }
}

/**
 * Full-screen viewer for a table or ASCII diagram: fitted to the screen width
 * at scale 1 and pinch-zoomable up to 6x, drawn straight from the text layout
 * so zooming stays crisp.
 */
@Composable
private fun DiagramViewer(text: String, onDismiss: () -> Unit) {
    val style = mono(MaterialTheme.typography.bodyMedium).copy(color = Color.White)
    val measurer = rememberTextMeasurer()
    val trimmed = remember(text) { text.trimEnd().trim('\n') }
    val layout = remember(trimmed) {
        measurer.measure(
            AnnotatedString(trimmed),
            style = style,
            softWrap = false,
            maxLines = Int.MAX_VALUE,
            constraints = Constraints(),
        )
    }
    var zoom by remember(text) { mutableStateOf(1f) }
    var offset by remember(text) { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { zoomChange, panChange, _ ->
        zoom = (zoom * zoomChange).coerceIn(1f, 6f)
        offset = if (zoom > 1f) offset + panChange else Offset.Zero
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) { detectTapGestures(onTap = { onDismiss() }) }
                .transformable(transform),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val fit = minOf(
                    size.width / layout.size.width.toFloat(),
                    size.height / layout.size.height.toFloat(),
                ).coerceAtMost(1f)
                val scaleNow = fit * zoom
                val left = (size.width - layout.size.width * scaleNow) / 2f + offset.x
                val top = (size.height - layout.size.height * scaleNow) / 2f + offset.y
                withTransform({
                    translate(left = left, top = top)
                    scale(scaleX = scaleNow, scaleY = scaleNow, pivot = Offset.Zero)
                }) {
                    drawText(layout)
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
            ) {
                Icon(Icons.Default.Close, contentDescription = null, tint = Color.White)
            }
        }
    }
}

@Composable
private fun ReasoningBlock(part: Part, key: String) {
    var expanded by rememberSaveable(key) { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.reasoning),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                SelectionContainer {
                    Text(
                        part.text.orEmpty(),
                        style = mono(MaterialTheme.typography.bodySmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolCard(
    part: Part,
    onImageClick: (String) -> Unit,
    onDiagramClick: (String) -> Unit,
) {
    var expanded by rememberSaveable(part.id ?: part.name) { mutableStateOf(false) }
    val status = part.state?.status.orEmpty()
    val tone = when (status) {
        "error" -> MaterialTheme.colorScheme.error
        "completed" -> MaterialTheme.colorScheme.primary
        "running", "streaming" -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.outline
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Terminal, contentDescription = null, tint = tone, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    part.name ?: stringResource(R.string.tool_fallback),
                    style = mono(MaterialTheme.typography.labelLarge),
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    toolSummary(part),
                    style = mono(MaterialTheme.typography.bodySmall),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (status.isNotBlank()) {
                    StatusDot(tone)
                    Text(
                        statusLabel(status),
                        style = MaterialTheme.typography.labelSmall,
                        color = tone,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            val images = remember(part.id, part.state?.content) { toolImages(part) }
            images.forEachIndexed { index, data ->
                Spacer(Modifier.height(8.dp))
                AttachmentThumb(
                    data = data,
                    key = (part.id ?: "") + index + data.length,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onImageClick(data) },
                )
            }
            if (expanded) {
                part.state?.input?.let { input ->
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.tool_input), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    MonoBlock(pretty(input), onDiagramClick)
                }
                val output = toolOutput(part)
                if (output.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.tool_output), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    MonoBlock(output.take(4000), onDiagramClick)
                }
            }
        }
    }
}

@Composable
private fun StatusDot(color: Color) {
    androidx.compose.foundation.layout.Box(
        Modifier.size(7.dp).clip(CircleShape).background(color),
    )
}

@Composable
private fun statusLabel(status: String): String = when (status) {
    "completed" -> stringResource(R.string.status_ok)
    "running" -> stringResource(R.string.status_running)
    "streaming" -> "…"
    "error" -> stringResource(R.string.status_error)
    else -> status
}

private fun pretty(element: JsonElement): String = runCatching {
    prettyJson.encodeToString(JsonElement.serializer(), element)
}.getOrDefault(element.toString()).take(4000)

@Composable
private fun ShellMessage(message: Message, onDiagramClick: (String) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "$ ${message.command.orEmpty()}",
                    style = mono(MaterialTheme.typography.bodySmall),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    message.status.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val output = message.output?.output.orEmpty()
            if (output.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                MonoBlock(output.takeLast(3000), onDiagramClick)
            }
        }
    }
}

@Composable
private fun IdleMessage(message: Message) {
    val label = when (message.outcome) {
        "failed" -> stringResource(R.string.idle_failed)
        "interrupted" -> stringResource(R.string.idle_interrupted)
        else -> stringResource(R.string.idle_completed)
    }
    Text(
        "— $label —",
        style = mono(MaterialTheme.typography.labelSmall),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

@Composable
private fun MetaMessage(message: Message) {
    val text = when (message.type) {
        "system" -> message.text.orEmpty()
        "compaction" -> stringResource(R.string.meta_compacted)
        "skill" -> stringResource(R.string.meta_skill, message.text.orEmpty())
        "agent-switched" -> stringResource(R.string.meta_agent, message.agent.orEmpty())
        "model-switched" -> stringResource(R.string.meta_model, message.model?.label.orEmpty())
        "location-switched" -> stringResource(R.string.meta_directory, message.text.orEmpty())
        "synthetic" -> message.text.orEmpty()
        else -> message.text.orEmpty()
    }
    if (text.isBlank()) return
    Text(
        text.take(400),
        style = mono(MaterialTheme.typography.labelSmall),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun MonoBlock(text: String, onDiagramClick: ((String) -> Unit)? = null) {
    if (onDiagramClick != null && isAlignedDiagram(text)) {
        DiagramBlock(text) { onDiagramClick(text) }
        return
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text.trimEnd(),
            style = mono(MaterialTheme.typography.bodySmall),
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(8.dp),
        )
    }
}

/**
 * Draws an aligned text block (table, tree, ASCII diagram) as a picture whose
 * width fits the screen: the text layout is measured once and scaled down
 * uniformly, so columns stay aligned whatever the screen width. Tapping it
 * opens the zoomable [DiagramViewer].
 */
@Composable
private fun DiagramBlock(text: String, onClick: () -> Unit) {
    val style = mono(MaterialTheme.typography.bodySmall).copy(
        color = MaterialTheme.colorScheme.onSurface,
    )
    val measurer = rememberTextMeasurer()
    val trimmed = remember(text) { text.trimEnd().trim('\n') }
    val layout = remember(trimmed, style) {
        measurer.measure(
            AnnotatedString(trimmed),
            style = style,
            softWrap = false,
            maxLines = Int.MAX_VALUE,
            constraints = Constraints(),
        )
    }
    val density = LocalDensity.current
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(8.dp)) {
            val widthPx = layout.size.width.toFloat().coerceAtLeast(1f)
            val heightPx = layout.size.height.toFloat()
            val scale = (constraints.maxWidth / widthPx).coerceAtMost(1f)
            val shownHeight = with(density) { (heightPx * scale).toDp() }
            Canvas(Modifier.fillMaxWidth().height(shownHeight)) {
                if (scale >= 1f) {
                    drawText(layout)
                } else {
                    withTransform({
                        scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
                    }) {
                        drawText(layout)
                    }
                }
            }
        }
    }
}

private enum class SegmentKind { TEXT, CODE, DIAGRAM }

private data class Segment(val text: String, val kind: SegmentKind)

private fun splitCode(text: String): List<Segment> {
    if (!text.contains("```")) return plainSegments(text)
    val segments = mutableListOf<Segment>()
    text.split("```").forEachIndexed { index, part ->
        when {
            part.isEmpty() -> Unit
            // Odd indices are the inside of a fenced code block.
            index % 2 == 1 -> segments += Segment(part.substringAfter('\n', part), SegmentKind.CODE)
            else -> segments += plainSegments(part)
        }
    }
    return segments
}

private fun plainSegments(text: String): List<Segment> =
    splitTextBlocks(text).map { block ->
        Segment(block.text, if (block.diagram) SegmentKind.DIAGRAM else SegmentKind.TEXT)
    }

@Composable
fun RichText(text: String, onDiagramClick: (String) -> Unit = {}) {
    val segments = remember(text) { splitCode(text) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        segments.forEach { segment ->
            when (segment.kind) {
                SegmentKind.CODE -> MonoBlock(segment.text, onDiagramClick)
                SegmentKind.DIAGRAM -> DiagramBlock(segment.text) { onDiagramClick(segment.text) }
                SegmentKind.TEXT -> if (segment.text.isNotBlank()) {
                    SelectionContainer {
                        Text(segment.text.trimEnd('\n'), style = mono(MaterialTheme.typography.bodyMedium))
                    }
                }
            }
        }
    }
}
