package com.example.voicejournal.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import com.example.voicejournal.R
import com.example.voicejournal.data.Category
import com.example.voicejournal.data.EntryWithCategories
import com.example.voicejournal.data.GlossaryIndex
import com.example.voicejournal.data.JournalConstants
import com.example.voicejournal.data.localDate
import com.example.voicejournal.ui.components.FastScroller
import com.example.voicejournal.ui.components.JournalEntryItem
import com.example.voicejournal.util.DateFormatters
import com.example.voicejournal.util.GlossaryReferenceMatch
import java.time.LocalDate
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    pagedEntries: LazyPagingItems<EntryWithCategories>,
    categories: List<Category> = emptyList(),
    selectedCategory: Category? = null,
    truncationLength: Int,
    showCategoryTags: Boolean,
    selectedEntryIds: Set<UUID> = emptySet(),
    onToggleEntrySelection: (UUID) -> Unit = {},
    onCategoryChange: (Category) -> Unit = {},
    selectedEntry: EntryWithCategories? = null,
    selectedDate: LocalDate? = null,
    onDateSelected: (LocalDate) -> Unit = {},
    onEntrySelected: (EntryWithCategories) -> Unit = {},
    onEntryTimeLongClicked: ((EntryWithCategories) -> Unit)? = null,
    onDateLongClicked: (LocalDate) -> Unit = {},
    onPhotoIconClicked: (EntryWithCategories) -> Unit = {},
    scrollToEntryId: UUID?,
    onScrolledToEntry: () -> Unit,
    onCheckedChange: (EntryWithCategories) -> Unit,
    onDeleteLineInEntry: (EntryWithCategories, Int) -> Unit = { _, _ -> },
    glossaryIndex: GlossaryIndex = GlossaryIndex.EMPTY,
    onGlossaryTermClick: ((GlossaryReferenceMatch, String) -> Unit)? = null,
    pendingSpeechCount: Int = 0,
    isRetryingPendingSpeech: Boolean = false,
    onRetryPendingSpeechClicked: () -> Unit = {}
) {
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Top,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        var expanded by remember { mutableStateOf(false) }

        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth()
        ) {
            TextField(
                modifier = Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth(),
                value = selectedCategory?.category.orEmpty(),
                onValueChange = {},
                readOnly = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) }
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                categories.forEach { categoryOption ->
                    DropdownMenuItem(
                        text = { Text(categoryOption.category) },
                        onClick = {
                            onCategoryChange(categoryOption)
                            expanded = false
                        }
                    )
                }
            }
        }

        if (pendingSpeechCount > 0) {
            PendingSpeechQueueBanner(
                pendingCount = pendingSpeechCount,
                isRetrying = isRetryingPendingSpeech,
                onRetryClicked = onRetryPendingSpeechClicked
            )
        }

        val lazyListState = rememberLazyListState()
        val itemSnapshotList = pagedEntries.itemSnapshotList
        val targetScrollIndex = if (scrollToEntryId != null) {
            itemSnapshotList.indexOfFirst { it?.entry?.id == scrollToEntryId }.takeIf { it >= 0 }
        } else {
            null
        }

        if (targetScrollIndex != null) {
            SideEffect {
                lazyListState.requestScrollToItem(targetScrollIndex)
            }
        }

        LaunchedEffect(itemSnapshotList, scrollToEntryId) {
            if (targetScrollIndex != null) {
                lazyListState.scrollToItem(targetScrollIndex)
                onScrolledToEntry()
            }
        }

        Box {
            LazyColumn(
                state = lazyListState,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                items(
                    count = pagedEntries.itemCount,
                    key = { index -> pagedEntries.peek(index)?.entry?.id ?: "placeholder_$index" }
                ) { index ->
                    val entryWithCategories = pagedEntries[index]
                    if (entryWithCategories != null) {

                        val currentDate = entryWithCategories.entry.localDate()
                        val prevDate = if (index > 0) {
                            pagedEntries.peek(index - 1)?.entry?.localDate()
                        } else {
                            null
                        }

                        if (index == 0 || (prevDate != null && currentDate != prevDate)) {
                            val isDateSelected = selectedDate == currentDate
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = { onDateSelected(currentDate) },
                                        onLongClick = { onDateLongClicked(currentDate) }
                                    ),
                                color = if (isDateSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                            ) {
                                Text(
                                    text = currentDate.format(DateFormatters.DAY_HEADER_GERMAN),
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }


                        val isSelected = selectedEntry == entryWithCategories
                        val isMultiSelected = selectedEntryIds.contains(entryWithCategories.entry.id)
                        val isSelectionMode = selectedEntryIds.isNotEmpty()
                        val isRecycleBin = selectedCategory?.id == JournalConstants.CATEGORY_DELETED_ID

                        JournalEntryItem(
                            entryWithCategories = entryWithCategories,
                            isSelected = isSelected,
                            isMultiSelected = isMultiSelected,
                            isSelectionMode = isSelectionMode,
                            showCategoryTags = showCategoryTags,
                            truncationLength = truncationLength,
                            glossaryIndex = glossaryIndex,
                            onGlossaryTermClick = onGlossaryTermClick,
                            onEntrySelected = onEntrySelected,
                            onTimeLongClick = onEntryTimeLongClicked,
                            onToggleSelection = onToggleEntrySelection,
                            onPhotoIconClicked = onPhotoIconClicked,
                            onCheckedChange = { onCheckedChange(entryWithCategories) },
                            onDeleteLineAt = if (!isRecycleBin) {
                                { lineIndex -> onDeleteLineInEntry(entryWithCategories, lineIndex) }
                            } else {
                                null
                            }
                        )
                    }
                }
            }
            FastScroller(
                listState = lazyListState,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
    }
}

@Composable
private fun PendingSpeechQueueBanner(
    pendingCount: Int,
    isRetrying: Boolean,
    onRetryClicked: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.secondaryContainer,
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.CloudOff,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (pendingCount == 1) {
                    stringResource(R.string.speech_queue_banner_one)
                } else {
                    stringResource(R.string.speech_queue_banner_many, pendingCount)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f)
            )
            if (isRetrying) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            } else {
                TextButton(onClick = onRetryClicked) {
                    Text(text = stringResource(R.string.speech_queue_retry_now))
                }
            }
        }
    }
}