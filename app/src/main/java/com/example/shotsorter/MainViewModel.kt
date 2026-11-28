package com.example.shotsorter

import android.app.Application
import android.content.ContentUris
import android.content.IntentSender
import android.os.Build
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 홈 화면의 탭: 미분류 / 나중에 / 사용자 카테고리 */
sealed interface HomeTab {
    data object Unsorted : HomeTab
    data object Deferred : HomeTab
    data class Category(val id: Long) : HomeTab
}

/** 정리하기에서 한 장을 처리하기 직전의 상태 (되돌리기용) */
data class SortAction(
    val mediaId: Long,
    val prevCategoryId: Long?,
    val prevDeferred: Boolean,
)

/** 정리하기 한 번의 진행 상태: 시작 시점의 대기열, 현재 위치, 처리 기록 */
data class SortSession(
    val queue: List<ScreenshotItem>,
    val index: Int = 0,
    val history: List<SortAction> = emptyList(),
) {
    val current: ScreenshotItem? get() = queue.getOrNull(index)
    val finished: Boolean get() = index >= queue.size
    val canUndo: Boolean get() = history.isNotEmpty()
}

/** 갤러리처럼 넘겨 보기: 열 때의 목록과 시작 위치 */
data class ViewerState(
    val items: List<ScreenshotItem>,
    val startIndex: Int,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val dao = AppDatabase.get(app).dao()
    private val source = MediaStoreSource(app)

    private val allShots = MutableStateFlow<List<ScreenshotItem>>(emptyList())

    val tab = MutableStateFlow<HomeTab>(HomeTab.Unsorted)
    val selectedIds = MutableStateFlow<Set<Long>>(emptySet())

    /** null이면 정리하기 모드가 아님 */
    val session = MutableStateFlow<SortSession?>(null)
    val showManage = MutableStateFlow(false)

    /** null이면 사진 보기 화면이 아님 */
    val viewer = MutableStateFlow<ViewerState?>(null)

    val categories: StateFlow<List<CategoryEntity>> = dao.observeCategories()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** mediaId -> categoryId */
    val tags: StateFlow<Map<Long, Long>> = dao.observeTags()
        .map { list -> list.associate { it.mediaId to it.categoryId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val deferredIds: StateFlow<Set<Long>> = dao.observeDeferred()
        .map { list -> list.map { it.mediaId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val pendingIds: StateFlow<Set<Long>> = dao.observePendingDeletes()
        .map { list -> list.map { it.mediaId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** 현재 탭에 보여줄 캡쳐 (삭제 대기 중인 것은 제외) */
    val visibleShots: StateFlow<List<ScreenshotItem>> =
        combine(allShots, tags, deferredIds, pendingIds, tab) { shots, tagMap, deferred, pending, t ->
            val base = shots.filter { it.id !in pending }
            when (t) {
                HomeTab.Unsorted -> base.filter { it.id !in tagMap && it.id !in deferred }
                HomeTab.Deferred -> base.filter { it.id in deferred }
                is HomeTab.Category -> base.filter { tagMap[it.id] == t.id }
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val unsortedCount: StateFlow<Int> =
        combine(allShots, tags, deferredIds, pendingIds) { shots, tagMap, deferred, pending ->
            shots.count { it.id !in pending && it.id !in tagMap && it.id !in deferred }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val deferredCount: StateFlow<Int> =
        combine(allShots, deferredIds, pendingIds) { shots, deferred, pending ->
            shots.count { it.id !in pending && it.id in deferred }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /** categoryId -> 장수 */
    val categoryCounts: StateFlow<Map<Long, Int>> =
        combine(allShots, tags, pendingIds) { shots, tagMap, pending ->
            shots.asSequence()
                .filter { it.id !in pending }
                .mapNotNull { tagMap[it.id] }
                .groupingBy { it }
                .eachCount()
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun refresh() {
        viewModelScope.launch { allShots.value = source.loadScreenshots() }
    }

    // ---- 화면 이동 ----

    fun openManage() {
        showManage.value = true
    }

    fun closeManage() {
        showManage.value = false
    }

    /** 현재 탭의 목록을 열고, 누른 사진부터 옆으로 넘겨 볼 수 있게 한다. */
    fun openViewer(mediaId: Long) {
        val items = visibleShots.value
        val index = items.indexOfFirst { it.id == mediaId }
        if (index < 0) return
        viewer.value = ViewerState(items, index)
    }

    fun closeViewer() {
        viewer.value = null
    }

    fun selectTab(value: HomeTab) {
        tab.value = value
        clearSelection()
    }

    // ---- 홈: 선택 / 분류 ----

    fun toggleSelect(id: Long) {
        selectedIds.update { if (id in it) it - id else it + id }
    }

    fun clearSelection() {
        selectedIds.value = emptySet()
    }

    fun assign(ids: List<Long>, categoryId: Long) {
        viewModelScope.launch { dao.assignCategory(ids, categoryId) }
        clearSelection()
    }

    fun markDeferred(ids: List<Long>) {
        viewModelScope.launch { dao.markDeferred(ids) }
        clearSelection()
    }

    fun markUnsorted(ids: List<Long>) {
        viewModelScope.launch { dao.markUnsorted(ids) }
        clearSelection()
    }

    // ---- 카테고리 관리 ----

    private fun nameTaken(name: String, exceptId: Long? = null): Boolean =
        categories.value.any { it.name == name && it.id != exceptId }

    fun addCategory(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || nameTaken(trimmed)) return
        viewModelScope.launch { dao.addCategory(trimmed) }
    }

    fun renameCategory(id: Long, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || nameTaken(trimmed, exceptId = id)) return
        viewModelScope.launch { dao.renameCategory(id, trimmed) }
    }

    /** 카테고리만 삭제하고, 속해 있던 캡쳐는 미분류로 돌아간다. */
    fun deleteCategory(id: Long) {
        if ((tab.value as? HomeTab.Category)?.id == id) tab.value = HomeTab.Unsorted
        viewModelScope.launch { dao.deleteCategoryAndUnassign(id) }
    }

    fun reorderCategories(orderedIds: List<Long>) {
        viewModelScope.launch { dao.reorderCategories(orderedIds) }
    }

    // ---- 정리하기 ----

    /** 현재 탭의 목록을 처음부터 */
    fun startSorting() {
        session.value = SortSession(visibleShots.value)
    }

    /** 현재 탭의 목록에서 선택한 사진부터 */
    fun startSortingFrom(mediaId: Long) {
        val queue = visibleShots.value
        val index = queue.indexOfFirst { it.id == mediaId }.coerceAtLeast(0)
        session.value = SortSession(queue, index)
    }

    /** 선택한 사진만 */
    fun startSortingSelected() {
        val ids = selectedIds.value
        val queue = visibleShots.value.filter { it.id in ids }
        clearSelection()
        session.value = SortSession(queue)
    }

    fun stopSorting() {
        session.value = null
        refresh()
    }

    private fun snapshot(item: ScreenshotItem) = SortAction(
        mediaId = item.id,
        prevCategoryId = tags.value[item.id],
        prevDeferred = item.id in deferredIds.value,
    )

    private fun advance(action: SortAction) {
        session.update { s -> s?.copy(index = s.index + 1, history = s.history + action) }
    }

    fun sortAssign(categoryId: Long) {
        val item = session.value?.current ?: return
        val action = snapshot(item)
        viewModelScope.launch { dao.assignCategory(listOf(item.id), categoryId) }
        advance(action)
    }

    /** 나중에: 카테고리를 줄 만하지 않은 파일로 따로 보관 */
    fun sortLater() {
        val item = session.value?.current ?: return
        val action = snapshot(item)
        viewModelScope.launch { dao.markDeferred(listOf(item.id)) }
        advance(action)
    }

    /** 삭제: 바로 지우지 않고 삭제 대기 목록에 넣는다. */
    fun sortDelete() {
        val item = session.value?.current ?: return
        val action = snapshot(item)
        viewModelScope.launch { dao.markPendingDelete(listOf(item.id)) }
        advance(action)
    }

    /** 방금 처리한 한 장을 이전 상태로 되돌리고 그 사진으로 돌아간다. */
    fun sortUndo() {
        val s = session.value ?: return
        val last = s.history.lastOrNull() ?: return
        val categoryId = last.prevCategoryId
        viewModelScope.launch {
            dao.removePendingDeletes(listOf(last.mediaId))
            when {
                categoryId != null && categories.value.any { it.id == categoryId } ->
                    dao.assignCategory(listOf(last.mediaId), categoryId)
                last.prevDeferred -> dao.markDeferred(listOf(last.mediaId))
                else -> dao.markUnsorted(listOf(last.mediaId))
            }
        }
        session.value = s.copy(index = s.index - 1, history = s.history.dropLast(1))
    }

    // ---- 휴지통 이동 (Android 11+) ----

    private var trashTargets: List<Long> = emptyList()

    /** 시스템 확인 창을 띄울 IntentSender를 만든다. 지원하지 않거나 대상이 없으면 null */
    fun createTrashIntent(ids: Collection<Long>): IntentSender? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        if (ids.isEmpty()) return null
        val uris = ids.map {
            ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, it)
        }
        return try {
            trashTargets = ids.toList()
            MediaStore.createTrashRequest(
                getApplication<Application>().contentResolver,
                uris,
                true,
            ).intentSender
        } catch (e: Exception) {
            trashTargets = emptyList()
            null
        }
    }

    fun onTrashResult(ok: Boolean) {
        val ids = trashTargets
        trashTargets = emptyList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            if (ok) {
                dao.clearAfterTrash(ids)
                clearSelection()
                refresh()
            } else {
                // 거부하거나 창을 닫으면, 삭제 대기였던 사진은 미분류로 돌아간다.
                // (선택해서 바로 삭제하려던 사진은 원래 있던 곳에 그대로 둔다.)
                val pending = pendingIds.value
                val restore = ids.filter { it in pending }
                if (restore.isNotEmpty()) dao.restoreToUnsorted(restore)
            }
        }
    }
}
