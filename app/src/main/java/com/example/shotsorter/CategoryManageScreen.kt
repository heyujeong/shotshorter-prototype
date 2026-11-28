package com.example.shotsorter

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryManageScreen(vm: MainViewModel) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    val counts by vm.categoryCounts.collectAsStateWithLifecycle()

    // 드래그 중에는 화면용 복사본만 바꾸고, 손을 떼면 DB에 저장한다.
    var list by remember { mutableStateOf(categories) }
    LaunchedEffect(categories) { list = categories }

    val lazyListState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(lazyListState) { from, to ->
        list = list.toMutableList().apply { add(to.index, removeAt(from.index)) }
    }

    var showAdd by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<CategoryEntity?>(null) }
    var deleting by remember { mutableStateOf<CategoryEntity?>(null) }

    BackHandler { vm.closeManage() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("카테고리 관리") },
                navigationIcon = {
                    IconButton(onClick = vm::closeManage) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Button(
                    onClick = { showAdd = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(16.dp),
                ) { Text("카테고리 추가") }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text(
                "길게 눌러 끌어서 순서를 바꿀 수 있어요. 위쪽 4개는 정리 화면에 버튼으로 표시돼요.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            LazyColumn(state = lazyListState, modifier = Modifier.weight(1f)) {
                itemsIndexed(list, key = { _, c -> c.id }) { index, c ->
                    ReorderableItem(reorderState, key = c.id) { isDragging ->
                        val background = if (isDragging) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                        Column(Modifier.background(background)) {
                            if (index == 4) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    HorizontalDivider(Modifier.weight(1f))
                                    Text(
                                        "여기까지 정리 화면에 표시",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 8.dp),
                                    )
                                    HorizontalDivider(Modifier.weight(1f))
                                }
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .longPressDraggableHandle(
                                        onDragStopped = {
                                            vm.reorderCategories(list.map { it.id })
                                        },
                                    )
                                    .padding(start = 16.dp, end = 4.dp)
                                    .height(56.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Default.Menu,
                                    contentDescription = "길게 눌러 순서 변경",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(16.dp))
                                Text(
                                    c.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "${counts[c.id] ?: 0}장",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                IconButton(onClick = { renaming = c }) {
                                    Icon(Icons.Default.Edit, contentDescription = "이름 수정")
                                }
                                IconButton(onClick = { deleting = c }) {
                                    Icon(Icons.Default.Delete, contentDescription = "삭제")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        CategoryNameDialog(
            title = "새 카테고리",
            initial = "",
            existingNames = list.map { it.name },
            confirmLabel = "추가",
            onConfirm = { vm.addCategory(it) },
            onDismiss = { showAdd = false },
        )
    }

    renaming?.let { c ->
        CategoryNameDialog(
            title = "이름 수정",
            initial = c.name,
            existingNames = list.filter { it.id != c.id }.map { it.name },
            confirmLabel = "저장",
            onConfirm = { vm.renameCategory(c.id, it) },
            onDismiss = { renaming = null },
        )
    }

    deleting?.let { c ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("‘${c.name}’ 삭제") },
            text = {
                Text("이 카테고리의 ${counts[c.id] ?: 0}장은 미분류로 돌아가요. 사진은 삭제되지 않아요.")
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteCategory(c.id)
                    deleting = null
                }) { Text("삭제") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("취소") }
            },
        )
    }
}
