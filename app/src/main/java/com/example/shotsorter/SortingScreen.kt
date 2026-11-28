package com.example.shotsorter

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage

/** 휴지통 이동 확인 창을 여는 함수를 돌려준다. 인자는 휴지통으로 보낼 이미지 id 목록. */
@Composable
fun rememberTrashRequester(vm: MainViewModel): (Collection<Long>) -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        vm.onTrashResult(result.resultCode == Activity.RESULT_OK)
    }
    return { ids ->
        val sender = vm.createTrashIntent(ids)
        if (sender != null) {
            launcher.launch(IntentSenderRequest.Builder(sender).build())
        } else {
            Toast.makeText(
                context,
                "삭제 요청을 만들 수 없어요. Android 11 이상에서만 지원돼요.",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SortingScreen(vm: MainViewModel) {
    val session by vm.session.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val pendingIds by vm.pendingIds.collectAsStateWithLifecycle()
    val requestTrash = rememberTrashRequester(vm)

    var showMore by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }

    BackHandler { vm.stopSorting() }

    val s = session ?: return
    val total = s.queue.size
    val position = minOf(s.index + 1, total)

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    if (!s.finished) {
                        Text(
                            "$position / $total",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    TextButton(onClick = { vm.stopSorting() }) {
                        Icon(Icons.Default.Close, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("분류 중단")
                    }
                },
                actions = {
                    if (s.canUndo) {
                        TextButton(onClick = { vm.sortUndo() }) { Text("되돌리기") }
                    }
                },
            )
        },
    ) { padding ->
        val item = s.current
        if (item == null) {
            SortingDone(
                total = total,
                pendingCount = pendingIds.size,
                onTrash = { requestTrash(pendingIds.toList()) },
                onFinish = { vm.stopSorting() },
                modifier = Modifier.padding(padding),
            )
        } else {
            Column(
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 12.dp),
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = item.uri,
                        contentDescription = item.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { vm.sortDelete() },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) { Text("삭제") }
                    OutlinedButton(
                        onClick = { vm.sortLater() },
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) { Text("나중에") }
                }

                Spacer(Modifier.height(8.dp))

                if (categories.isEmpty()) {
                    Text(
                        "카테고리가 없어요. 아래 더보기에서 추가해 주세요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }

                // 카테고리 관리의 순서 상위 4개를 2x2 버튼으로 표시
                categories.take(4).chunked(2).forEach { rowItems ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEach { c ->
                            FilledTonalButton(
                                onClick = { vm.sortAssign(c.id) },
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) { Text(c.name) }
                        }
                        if (rowItems.size == 1) Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                }

                TextButton(
                    onClick = { showMore = true },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("더보기") }
            }
        }
    }

    if (showMore) {
        ModalBottomSheet(onDismissRequest = { showMore = false }) {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                Text("다른 카테고리", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    categories.drop(4).forEach { c ->
                        AssistChip(
                            onClick = {
                                vm.sortAssign(c.id)
                                showMore = false
                            },
                            label = { Text(c.name) },
                        )
                    }
                    AssistChip(
                        onClick = { showAdd = true },
                        label = { Text("+ 새 카테고리") },
                    )
                }
            }
        }
    }

    if (showAdd) {
        CategoryNameDialog(
            title = "새 카테고리",
            initial = "",
            existingNames = categories.map { it.name },
            confirmLabel = "추가",
            onConfirm = { vm.addCategory(it) },
            onDismiss = { showAdd = false },
        )
    }
}

@Composable
private fun SortingDone(
    total: Int,
    pendingCount: Int,
    onTrash: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            if (total == 0) "정리할 캡쳐가 없어요." else "정리를 마쳤어요.",
            style = MaterialTheme.typography.titleMedium,
        )
        if (pendingCount > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                "삭제 대기 ${pendingCount}장 · 확인 후 휴지통으로 이동해요.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onTrash) { Text("삭제하기") }
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onFinish) { Text("완료") }
    }
}
