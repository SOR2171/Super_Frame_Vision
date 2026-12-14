package io.github.sor2171.superframevision.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragData
import androidx.compose.ui.draganddrop.dragData
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sor2171.superframevision.core.entity.ProcessType
import io.github.sor2171.superframevision.core.entity.QueueFile
import io.github.sor2171.superframevision.core.utils.isDirectory
import io.github.sor2171.superframevision.core.utils.isFile
import io.github.sor2171.superframevision.core.utils.listSortedImageFiles
import io.github.sor2171.superframevision.core.utils.listSortedVideoFiles
import io.github.sor2171.superframevision.ui.component.ScrollColumn
import io.github.sor2171.superframevision.ui.component.StartStopButton
import io.github.vinceglb.filekit.dialogs.compose.PickerResultLauncher
import okio.Path
import okio.Path.Companion.toPath
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import superframevision.shared.generated.resources.Res
import superframevision.shared.generated.resources.choose_file_btn
import superframevision.shared.generated.resources.choose_folder_btn
import superframevision.shared.generated.resources.drop_zone_hint
import superframevision.shared.generated.resources.hint_before_start
import superframevision.shared.generated.resources.home_cd_delete_item
import superframevision.shared.generated.resources.home_cd_file_item
import superframevision.shared.generated.resources.home_cd_folder_item
import superframevision.shared.generated.resources.home_editing_process_type
import superframevision.shared.generated.resources.home_queue_empty
import superframevision.shared.generated.resources.kmp
import superframevision.shared.generated.resources.welcome_body
import superframevision.shared.generated.resources.welcome_title
import java.io.File
import java.net.URI

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(
    addProcessQueue: (QueueFile) -> Unit,
    removeQueueFileAt: (Int) -> Unit,
    updateQueueFileProcessType: (Int, ProcessType) -> Unit,
    changeProcessType: (ProcessType) -> Unit,
    cancelJob: () -> Unit,
    processStart: () -> Unit,
    queueFileList: List<QueueFile>,
    filePickerLauncher: @Composable ((Path) -> Unit) -> PickerResultLauncher,
    directoryPickerLauncher: @Composable ((Path) -> Unit) -> PickerResultLauncher,
    chosenProcessType: ProcessType,
    isProcessing: Boolean,
) {
    var isDragging by remember { mutableStateOf(false) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    val scrollState = rememberScrollState()

    LaunchedEffect(queueFileList.size) {
        if (editingIndex !in queueFileList.indices) {
            editingIndex = null
        }
    }

    val activeEditingIndex = editingIndex?.takeIf {
        it in queueFileList.indices && !queueFileList[it].isProcessing.value
    }

    val fileLauncher = filePickerLauncher { path ->
        addProcessQueue(
            QueueFile(
                path = path,
                processType = chosenProcessType,
                isFrameSequence = false
            )
        )
    }

    val folderLauncher = directoryPickerLauncher { dirPath ->
        addProcessQueue(
            QueueFile(
                path = dirPath,
                processType = chosenProcessType,
                isFrameSequence = true
            )
        )
    }

    val dragAndDropTarget = remember(chosenProcessType) {
        object : DragAndDropTarget {
            override fun onStarted(event: DragAndDropEvent) {
                isDragging = true
            }

            override fun onEntered(event: DragAndDropEvent) {
                isDragging = true
            }

            override fun onExited(event: DragAndDropEvent) {
                isDragging = false
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                isDragging = false
                val files = (event.dragData() as? DragData.FilesList)?.readFiles() ?: return false
                val droppedPaths = files.mapNotNull { uriStr ->
                    runCatching { File(URI(uriStr)).absolutePath.toPath() }.getOrNull()
                }
                droppedPaths.forEach { path ->
                    when {
                        path.isDirectory() -> {
                            // Dragging a folder batch-imports its media files as individual tasks
                            val batchFiles = if (chosenProcessType == ProcessType.ImageSR) {
                                listSortedImageFiles(path)
                            } else {
                                listSortedVideoFiles(path)
                            }
                            batchFiles.forEach { filePath ->
                                addProcessQueue(
                                    QueueFile(
                                        path = filePath,
                                        processType = chosenProcessType,
                                        isFrameSequence = false
                                    )
                                )
                            }
                        }

                        path.isFile() -> {
                            addProcessQueue(
                                QueueFile(
                                    path = path,
                                    processType = chosenProcessType,
                                    isFrameSequence = false
                                )
                            )
                        }
                    }
                }
                return true
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
            .padding(top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HomeHeaderRow(
            isDragging = isDragging,
            dragAndDropTarget = dragAndDropTarget,
            onDropZoneClick = { fileLauncher.launch() }
        )

        HomeToolbar(
            chosenProcessType = chosenProcessType,
            editingProcessType = activeEditingIndex?.let { queueFileList[it].processType },
            onChooseFiles = { fileLauncher.launch() },
            onChooseFolder = { folderLauncher.launch() },
            onProcessTypeClick = { clickedType ->
                if (activeEditingIndex != null) {
                    updateQueueFileProcessType(activeEditingIndex, clickedType)
                    editingIndex = null
                } else {
                    changeProcessType(clickedType)
                }
            }
        )

        OutlinedCard(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (queueFileList.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.VideoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(36.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                        Text(
                            text = stringResource(Res.string.home_queue_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                ScrollColumn(
                    scrollState = scrollState
                ) {
                    queueFileList.forEachIndexed { index, queueFile ->
                        QueueItemCard(
                            queueFile = queueFile,
                            isEditing = activeEditingIndex == index,
                            onProcessTypeClick = {
                                editingIndex = if (activeEditingIndex == index) null else index
                            },
                            onRemoveClick = {
                                editingIndex = when {
                                    editingIndex == index -> null
                                    editingIndex != null && editingIndex!! > index -> editingIndex!! - 1
                                    else -> editingIndex
                                }
                                removeQueueFileAt(index)
                            }
                        )
                    }
                }
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val hintText = if (activeEditingIndex != null) {
                    stringResource(
                        Res.string.home_editing_process_type,
                        queueFileList[activeEditingIndex].path.name
                    )
                } else {
                    stringResource(Res.string.hint_before_start)
                }

                Text(
                    text = hintText,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (activeEditingIndex != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    style = MaterialTheme.typography.bodyMedium
                )

                Spacer(modifier = Modifier.width(12.dp))

                StartStopButton(
                    isProcessing = isProcessing,
                    onStart = processStart,
                    onStop = cancelJob
                )
            }
        }
    }
}

@Composable
private fun HomeHeaderRow(
    isDragging: Boolean,
    dragAndDropTarget: DragAndDropTarget,
    onDropZoneClick: () -> Unit
) {
    val animatedElevation by animateDpAsState(
        targetValue = if (isDragging) 12.dp else 0.dp,
        animationSpec = tween(durationMillis = 300)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(132.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            modifier = Modifier
                .weight(1.3f)
                .fillMaxHeight()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                Image(
                    modifier = Modifier
                        .size(84.dp)
                        .align(Alignment.TopEnd),
                    painter = painterResource(Res.drawable.kmp),
                    contentDescription = "Logo",
                    alpha = 0.25f
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(end = 68.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        text = stringResource(Res.string.welcome_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(Res.string.welcome_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        val strokeColor = if (isDragging) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        }

        Card(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .dragAndDropTarget(
                    shouldStartDragAndDrop = { true },
                    target = dragAndDropTarget
                )
                .drawBehind {
                    drawRoundRect(
                        color = strokeColor,
                        style = Stroke(
                            width = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(
                                intervals = floatArrayOf(8.dp.toPx(), 6.dp.toPx()),
                                phase = 0f
                            )
                        ),
                        cornerRadius = CornerRadius(12.dp.toPx())
                    )
                }
                .clickable(onClick = onDropZoneClick),
            colors = CardDefaults.cardColors(
                containerColor = if (isDragging) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                }
            ),
            elevation = CardDefaults.cardElevation(animatedElevation)
        ) {
            AnimatedContent(
                targetState = isDragging,
                transitionSpec = { fadeIn().togetherWith(fadeOut()) },
                label = "DraggingCard"
            ) { dragging ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (dragging) {
                        Icon(
                            modifier = Modifier.size(40.dp),
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add Files",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                modifier = Modifier.size(28.dp),
                                imageVector = Icons.Default.CloudUpload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stringResource(Res.string.drop_zone_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeToolbar(
    chosenProcessType: ProcessType,
    editingProcessType: ProcessType?,
    onChooseFiles: () -> Unit,
    onChooseFolder: () -> Unit,
    onProcessTypeClick: (ProcessType) -> Unit
) {
    val activeType = editingProcessType ?: chosenProcessType
    val isEditingMode = editingProcessType != null

    Card(
        modifier = Modifier.fillMaxWidth(),
        border = if (isEditingMode) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = onChooseFiles,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(Res.string.choose_file_btn),
                    maxLines = 1
                )
            }

            FilledTonalButton(
                onClick = onChooseFolder,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(Res.string.choose_folder_btn),
                    maxLines = 1
                )
            }

            VerticalDivider(
                modifier = Modifier
                    .height(28.dp)
                    .padding(horizontal = 2.dp)
            )

            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.weight(1f)
            ) {
                ProcessType.entries.forEachIndexed { index, processType ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = ProcessType.entries.size
                        ),
                        onClick = { onProcessTypeClick(processType) },
                        selected = activeType == processType,
                        label = {
                            Text(
                                text = processType.label(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueItemCard(
    queueFile: QueueFile,
    isEditing: Boolean,
    onProcessTypeClick: () -> Unit,
    onRemoveClick: () -> Unit
) {
    val itemProcessing = queueFile.isProcessing.value

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = 10.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (itemProcessing) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (queueFile.isFrameSequence) {
                    Icons.Default.Folder
                } else {
                    Icons.AutoMirrored.Filled.InsertDriveFile
                },
                contentDescription = stringResource(
                    if (queueFile.isFrameSequence) Res.string.home_cd_folder_item
                    else Res.string.home_cd_file_item
                ),
                tint = if (queueFile.isFrameSequence) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(20.dp)
            )

            Text(
                text = queueFile.path.toString(),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium
            )

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isEditing) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                border = if (isEditing) {
                    BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                } else {
                    null
                },
                modifier = Modifier.clickable(
                    enabled = !itemProcessing,
                    onClick = onProcessTypeClick
                )
            ) {
                Text(
                    text = queueFile.processType.label(),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    maxLines = 1,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isEditing) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    }
                )
            }

            IconButton(
                onClick = onRemoveClick,
                enabled = !itemProcessing
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(Res.string.home_cd_delete_item)
                )
            }
        }
    }
}
