package com.example.shotsorter

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage

/** 앱의 최상위 화면: 정리하기 > 카테고리 관리 > 홈 순으로 우선 표시 */
@Composable
fun ShotSorterScreen(vm: MainViewModel = viewModel()) {
    val session by vm.session.collectAsStateWithLifecycle()
    val viewer by vm.viewer.collectAsStateWithLifecycle()
    val showManage by vm.showManage.collectAsStateWithLifecycle()
    when {
        session != null -> SortingScreen(vm)
        viewer != null -> ViewerScreen(vm)
        showManage -> CategoryManageScreen(vm)
        else -> ShotListScreen(vm)
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
private fun ShotListScreen(vm: MainViewModel) {
    val context = LocalContext.current

    var hasAccess by remember { mutableStateOf(hasMediaAccess(context)) }
    var partialOnly by remember { mutableStateOf(hasOnlyPartialAccess(context)) }

    fun updateAccess() {
        hasAccess = hasMediaAccess(context)
        partialOnly = hasOnlyPartialAccess(context)
        if (hasAccess) vm.refresh()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { updateAccess() }

    LaunchedEffect(Unit) {
        if (!hasAccess) permissionLauncher.launch(requiredPermissions())
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { updateAccess() }

    val shots by vm.visibleShots.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val tab by vm.tab.collectAsStateWithLifecycle()
    val selected by vm.selectedIds.collectAsStateWithLifecycle()
    val pendingIds by vm.pendingIds.collectAsStateWithLifecycle()
    val unsortedCount by vm.unsortedCount.collectAsStateWithLifecycle()
    val deferredCount by vm.deferredCount.collectAsStateWithLifecycle()
    val requestTrash = rememberTrashRequester(vm)

    var sheetTargets by remember { mutableStateOf<List<Long>?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = selected.isNotEmpty()) { vm.clearSelection() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(if (selected.isEmpty()) "캡쳐 정리" else "${selected.size}개 선택됨")
                },
                navigationIcon = {
                    if (selected.isNotEmpty()) {
                        IconButton(onClick = vm::clearSelection) {
                            Icon(Icons.Default.Close, contentDescription = "선택 취소")
                        }
                    }
                },
                actions = {
                    if (selected.isEmpty() && hasAccess) {
                        if (pendingIds.isNotEmpty()) {
                            TextButton(onClick = { requestTrash(pendingIds.toList()) }) {
                                Text("삭제 대기 ${pendingIds.size}")
                            }
                        }
                        val canSort = tab is HomeTab.Unsorted || tab is HomeTab.Deferred
                        if (canSort && shots.isNotEmpty()) {
                            TextButton(onClick = vm::startSorting) { Text("정리하기") }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (selected.isNotEmpty()) {
                SelectionBar(
                    tab = tab,
                    onCategorize = { sheetTargets = selected.toList() },
                    onDefer = { vm.markDeferred(selected.toList()) },
                    onSort = vm::startSortingSelected,
                    onDelete = { requestTrash(selected.toList()) },
                )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (!hasAccess) {
                PermissionPrompt(
                    onRequest = { permissionLauncher.launch(requiredPermissions()) },
                    onOpenSettings = { openAppSettings(context) },
                )
                return@Column
            }

            if (partialOnly) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "일부 사진만 허용된 상태예요. 모든 캡쳐를 보려면 전체 허용이 필요해요.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { openAppSettings(context) }) { Text("설정") }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(
                            selected = tab == HomeTab.Unsorted,
                            onClick = { vm.selectTab(HomeTab.Unsorted) },
                            label = { Text("미분류 $unsortedCount") },
                        )
                    }
                    item {
                        FilterChip(
                            selected = tab == HomeTab.Deferred,
                            onClick = { vm.selectTab(HomeTab.Deferred) },
                            label = { Text("나중에 $deferredCount") },
                        )
                    }
                    items(categories, key = { it.id }) { c ->
                        FilterChip(
                            selected = tab == HomeTab.Category(c.id),
                            onClick = { vm.selectTab(HomeTab.Category(c.id)) },
                            label = { Text(c.name) },
                        )
                    }
                }
                IconButton(onClick = vm::openManage) {
                    Icon(Icons.Default.Settings, contentDescription = "카테고리 관리")
                }
            }

            if (shots.isEmpty()) {
                val emptyText = when (tab) {
                    HomeTab.Unsorted -> "정리할 캡쳐가 없어요."
                    HomeTab.Deferred -> "나중에 둔 캡쳐가 없어요."
                    is HomeTab.Category -> "이 카테고리에 캡쳐가 없어요."
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(emptyText)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(110.dp),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(shots, key = { it.id }) { shot ->
                        ShotCell(
                            shot = shot,
                            selected = shot.id in selected,
                            onClick = {
                                when {
                                    selected.isNotEmpty() -> vm.toggleSelect(shot.id)
                                    // 미분류: 바로 분류하는 시트, 그 외 탭: 갤러리처럼 보기
                                    tab is HomeTab.Unsorted -> sheetTargets = listOf(shot.id)
                                    else -> vm.openViewer(shot.id)
                                }
                            },
                            onLongClick = { vm.toggleSelect(shot.id) },
                        )
                    }
                }
            }
        }
    }

    sheetTargets?.let { targets ->
        val isUnsortedTab = tab is HomeTab.Unsorted
        ModalBottomSheet(onDismissRequest = { sheetTargets = null }) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                Text(
                    if (isUnsortedTab) "${targets.size}장 분류" else "${targets.size}장 카테고리 수정",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    categories.forEach { c ->
                        AssistChip(
                            onClick = {
                                vm.assign(targets, c.id)
                                sheetTargets = null
                            },
                            label = { Text(c.name) },
                        )
                    }
                    AssistChip(
                        onClick = { showAddDialog = true },
                        label = { Text("+ 새 카테고리") },
                    )
                }
                Spacer(Modifier.height(8.dp))
                // 오른쪽 끝에 탭에 맞는 보조 동작 하나만 표시
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (isUnsortedTab) {
                        if (targets.size == 1) {
                            TextButton(onClick = {
                                vm.startSortingFrom(targets[0])
                                sheetTargets = null
                            }) { Text("여기서부터 정리") }
                        }
                    } else {
                        TextButton(onClick = {
                            vm.markUnsorted(targets)
                            sheetTargets = null
                        }) { Text("미분류로") }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        CategoryNameDialog(
            title = "새 카테고리",
            initial = "",
            existingNames = categories.map { it.name },
            confirmLabel = "추가",
            onConfirm = { vm.addCategory(it) },
            onDismiss = { showAddDialog = false },
        )
    }
}

@Composable
private fun SelectionBar(
    tab: HomeTab,
    onCategorize: () -> Unit,
    onDefer: () -> Unit,
    onSort: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(tonalElevation = 3.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            TextButton(onClick = onCategorize) {
                Text(if (tab is HomeTab.Category) "카테고리 수정" else "분류")
            }
            if (tab is HomeTab.Unsorted) {
                TextButton(onClick = onDefer) { Text("나중에") }
                TextButton(onClick = onSort) { Text("정리하기") }
            }
            TextButton(
                onClick = onDelete,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) { Text("삭제") }
        }
    }
}

@Composable
private fun PermissionPrompt(onRequest: () -> Unit, onOpenSettings: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("캡쳐 이미지를 불러오려면 사진 접근 권한이 필요해요.")
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRequest) { Text("권한 허용") }
        TextButton(onClick = onOpenSettings) { Text("설정에서 직접 허용") }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShotCell(
    shot: ScreenshotItem,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Box(
        Modifier
            .aspectRatio(0.55f)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        AsyncImage(
            model = shot.uri,
            contentDescription = shot.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (selected) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            )
            Icon(
                Icons.Default.Check,
                contentDescription = "선택됨",
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                    .padding(2.dp),
            )
        }
    }
}
