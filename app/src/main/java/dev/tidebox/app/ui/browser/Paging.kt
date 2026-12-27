package dev.tidebox.app.ui.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.tidebox.app.AppGraph
import dev.tidebox.app.ItemChange
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.data.api.FileItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One page of a cursor-paged list. */
data class Page<T>(val items: List<T>, val nextCursor: String?)

/**
 * A cursor-paged list (folders, recent, starred, search, trash, links) with
 * refresh, load-more and selection. Pages are de-duplicated by key, as the
 * contract asks (pages are not a snapshot).
 */
abstract class PagedViewModel<T>(protected val graph: AppGraph) : ViewModel() {
    var items by mutableStateOf<List<T>>(emptyList())
        protected set
    var cursor by mutableStateOf<String?>(null)
        private set
    /** First load, nothing to show yet. */
    var loading by mutableStateOf(false)
        private set
    /** Pull-to-refresh in progress. */
    var refreshing by mutableStateOf(false)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    /** Error of the first load (shown instead of the list). */
    var error by mutableStateOf<Throwable?>(null)
        private set
    /** Error of a load-more (shown in the footer with a retry). */
    var moreError by mutableStateOf<Throwable?>(null)
        private set
    /** One-shot error to show as a snackbar (refresh failing while items are shown). */
    var errorEvent by mutableStateOf<Throwable?>(null)
    var loaded by mutableStateOf(false)
        private set

    var selected by mutableStateOf<Set<String>>(emptySet())
    val selectionMode: Boolean get() = selected.isNotEmpty()

    private var job: Job? = null
    private var generation = 0

    protected abstract fun keyOf(item: T): String
    protected abstract suspend fun fetch(cursor: String?): Page<T>

    /**
     * Reloads from the first page. With [keepPlace] (a quiet refresh, e.g. on
     * returning from a viewer) it reloads as many items as were loaded, so a
     * long list keeps its position instead of shrinking to the first page.
     */
    fun refresh(pull: Boolean = false, keepPlace: Boolean = false) {
        job?.cancel()
        val gen = ++generation
        if (items.isEmpty() && !pull) loading = true
        if (pull) refreshing = true
        moreError = null
        val wanted = if (keepPlace) items.size else 0
        job = viewModelScope.launch {
            try {
                var page = fetch(null)
                if (gen != generation) return@launch
                val all = page.items.toMutableList()
                while (page.nextCursor != null && all.size < wanted) {
                    page = fetch(page.nextCursor)
                    if (gen != generation) return@launch
                    all += page.items
                }
                items = all.distinctBy { keyOf(it) }
                cursor = page.nextCursor
                error = null
                loaded = true
                val ids = items.map { keyOf(it) }.toSet()
                selected = selected.filterTo(mutableSetOf()) { it in ids }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen != generation) return@launch
                if (items.isEmpty()) error = e else errorEvent = e
                loaded = true
            } finally {
                if (gen == generation) {
                    loading = false
                    refreshing = false
                }
            }
        }
    }

    fun loadMore() {
        val c = cursor ?: return
        if (loadingMore || job?.isActive == true) return
        loadingMore = true
        moreError = null
        val gen = generation
        viewModelScope.launch {
            try {
                val page = fetch(c)
                if (gen != generation) return@launch
                val seen = items.map { keyOf(it) }.toHashSet()
                items = items + page.items.filter { seen.add(keyOf(it)) }
                cursor = page.nextCursor
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.code == "invalid_cursor") refresh() else moreError = e
            } catch (e: Exception) {
                moreError = e
            } finally {
                loadingMore = false
            }
        }
    }

    fun toggle(key: String) {
        selected = if (key in selected) selected - key else selected + key
    }

    fun selectAll() {
        selected = items.map { keyOf(it) }.toSet()
    }

    fun clearSelection() {
        selected = emptySet()
    }

    /** Local update after an action (rename, star) without a reload. */
    fun replaceItem(key: String, transform: (T) -> T) {
        items = items.map { if (keyOf(it) == key) transform(it) else it }
    }

    fun removeItems(keys: Set<String>) {
        items = items.filter { keyOf(it) !in keys }
        selected = selected - keys
    }
}

/** Paged list of [FileItem]s. */
abstract class FileListViewModel(graph: AppGraph) : PagedViewModel<FileItem>(graph) {
    override fun keyOf(item: FileItem): String = item.id

    /** Applies the viewer's trash and star changes to this list while it is in the back stack. */
    protected fun followViewerChanges() {
        viewModelScope.launch {
            graph.itemChanges.collect { change ->
                when (change) {
                    is ItemChange.Trashed -> removeItems(change.ids)
                    is ItemChange.Starred -> replaceItem(change.id) { it.copy(isStarred = change.starred) }
                }
            }
        }
    }

    val selectedItems: List<FileItem> get() = items.filter { it.id in selected }
}
