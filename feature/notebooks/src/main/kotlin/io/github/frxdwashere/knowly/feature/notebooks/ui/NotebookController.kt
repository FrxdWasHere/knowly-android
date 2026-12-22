package io.github.frxdwashere.knowly.feature.notebooks.ui

import io.github.frxdwashere.knowly.feature.notebooks.data.NotebookStore
import io.github.frxdwashere.knowly.feature.notebooks.model.EraserMode
import io.github.frxdwashere.knowly.feature.notebooks.model.HIGHLIGHTER_COLORS
import io.github.frxdwashere.knowly.feature.notebooks.model.InkEraser
import io.github.frxdwashere.knowly.feature.notebooks.model.InkTool
import io.github.frxdwashere.knowly.feature.notebooks.model.NOTE_COLORS
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteBounds
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteElement
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteHistory
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteHitTest
import io.github.frxdwashere.knowly.feature.notebooks.model.NotePage
import io.github.frxdwashere.knowly.feature.notebooks.model.NotePaperMode
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteTool
import io.github.frxdwashere.knowly.feature.notebooks.model.Notebook
import io.github.frxdwashere.knowly.feature.notebooks.model.NotebookSection
import io.github.frxdwashere.knowly.feature.notebooks.model.PEN_COLORS
import io.github.frxdwashere.knowly.feature.notebooks.model.PageTemplate
import io.github.frxdwashere.knowly.feature.notebooks.model.ShapeKind
import io.github.frxdwashere.knowly.feature.notebooks.model.StrokeBuilder
import io.github.frxdwashere.knowly.feature.notebooks.model.newNotebookId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class NotebookEditorState(
    val notebook: Notebook? = null,
    val currentPageIndex: Int = 0,
    val tool: NoteTool = NoteTool.PEN,
    val penColor: String = PEN_COLORS[0],
    val highlighterColor: String = HIGHLIGHTER_COLORS[0],
    val strokeWidth: Double = 3.0,
    val eraserMode: EraserMode = EraserMode.STROKE,
    val shapeKind: ShapeKind = ShapeKind.RECT,
    val selectedElementId: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
) {
    val currentPage: NotePage?
        get() = notebook?.orderedPages()?.getOrNull(currentPageIndex)

    val pageCount: Int get() = notebook?.pages?.size ?: 0

    val activeColor: String
        get() = if (tool == NoteTool.HIGHLIGHTER) highlighterColor else penColor

    val inkTool: InkTool
        get() = when (tool) {
            NoteTool.PENCIL -> InkTool.PENCIL
            NoteTool.HIGHLIGHTER -> InkTool.HIGHLIGHTER
            else -> InkTool.PEN
        }
}

/**
 * Editor state + every mutation the canvas can make. Deliberately not an
 * AndroidViewModel: it is a plain state holder the host screen owns, so
 * editing rules (history, erasing, sections, bookmarks) are JVM-tested
 * without an emulator. Saves are debounced through [store].
 */
class NotebookController(
    private val store: NotebookStore,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    private val saveDebounceMs: Long = 600L,
) {
    private val _state = MutableStateFlow(NotebookEditorState())
    val state: StateFlow<NotebookEditorState> = _state.asStateFlow()

    /** Undo history is per page: switching pages keeps each page's stack. */
    private val histories = mutableMapOf<String, NoteHistory<List<NoteElement>>>()
    private var saveJob: Job? = null

    /** Monotonic open generation: a slow load for a previous notebook
     * must never land after a newer open (#104 param-change stale). */
    private var openGeneration: Long = 0L

    private fun historyFor(pageId: String): NoteHistory<List<NoteElement>> =
        histories.getOrPut(pageId) { NoteHistory() }

    suspend fun open(notebookId: String): Boolean {
        val generation = ++openGeneration
        val notebook = store.load(notebookId) ?: run {
            if (generation == openGeneration) {
                _state.value = _state.value.copy(error = "Notebook not found")
            }
            return false
        }
        if (generation != openGeneration) return false
        val opened = notebook.copy(
            meta = notebook.meta.withDefaultSection().copy(
                lastOpenedAtMs = System.currentTimeMillis(),
            ),
        )
        histories.clear()
        _state.value = NotebookEditorState(
            notebook = opened,
            currentPageIndex = 0,
            tool = _state.value.tool,
            penColor = _state.value.penColor,
            highlighterColor = _state.value.highlighterColor,
            strokeWidth = _state.value.strokeWidth,
        )
        store.save(opened)
        return true
    }

    fun setTool(tool: NoteTool) {
        _state.value = _state.value.copy(
            tool = tool,
            selectedElementId = if (tool == NoteTool.SELECT || tool == NoteTool.MOVE) {
                _state.value.selectedElementId
            } else {
                null
            },
        )
    }

    fun setColor(color: String) {
        _state.value = if (_state.value.tool == NoteTool.HIGHLIGHTER) {
            _state.value.copy(highlighterColor = color)
        } else {
            _state.value.copy(penColor = color)
        }
    }

    fun setStrokeWidth(width: Double) {
        _state.value = _state.value.copy(strokeWidth = width.coerceIn(1.0, 24.0))
    }

    fun setEraserMode(mode: EraserMode) {
        _state.value = _state.value.copy(eraserMode = mode)
    }

    fun setShapeKind(kind: ShapeKind) {
        _state.value = _state.value.copy(shapeKind = kind)
    }

    fun selectPage(index: Int) {
        val count = _state.value.pageCount
        if (count == 0) return
        _state.value = _state.value.copy(
            currentPageIndex = index.coerceIn(0, count - 1),
            selectedElementId = null,
        )
        refreshHistoryFlags()
    }

    fun selectElement(elementId: String?) {
        _state.value = _state.value.copy(selectedElementId = elementId)
    }

    // ------------------------------------------------------------ pages

    fun addPage(
        template: PageTemplate? = null,
        paperMode: NotePaperMode = NotePaperMode.LIGHT,
        sectionId: String? = null,
    ): NotePage? {
        val notebook = _state.value.notebook ?: return null
        val page = NotePage.empty(
            notebookId = notebook.meta.id,
            template = template ?: notebook.meta.defaultTemplate,
            width = notebook.meta.width,
            height = notebook.meta.height,
            paperMode = paperMode,
            sectionId = sectionId
                ?: _state.value.currentPage?.sectionId
                ?: notebook.meta.sections.firstOrNull()?.id,
        )
        val pages = notebook.orderedPages().toMutableList()
        val insertAt = (_state.value.currentPageIndex + 1).coerceIn(0, pages.size)
        pages.add(insertAt, page)
        commitNotebook(
            notebook.copy(
                meta = notebook.meta.copy(pageIds = pages.map { it.id }),
                pages = pages,
            ),
            pageIndex = insertAt,
        )
        return page
    }

    /** Append imported pages (PDF/image annotation) after the current page. */
    fun addPages(newPages: List<NotePage>) {
        val notebook = _state.value.notebook ?: return
        if (newPages.isEmpty()) return
        val pages = notebook.orderedPages().toMutableList()
        val insertAt = (_state.value.currentPageIndex + 1).coerceIn(0, pages.size)
        pages.addAll(insertAt, newPages.map { it.copy(notebookId = notebook.meta.id) })
        commitNotebook(
            notebook.copy(
                meta = notebook.meta.copy(pageIds = pages.map { it.id }),
                pages = pages,
            ),
            pageIndex = insertAt,
        )
    }

    /** A notebook always keeps at least one page. */
    fun deleteCurrentPage() {
        val notebook = _state.value.notebook ?: return
        val pages = notebook.orderedPages().toMutableList()
        if (pages.size <= 1) return
        val removed = pages.removeAt(_state.value.currentPageIndex.coerceIn(0, pages.lastIndex))
        histories.remove(removed.id)
        commitNotebook(
            notebook.copy(
                meta = notebook.meta.copy(
                    pageIds = pages.map { it.id },
                    bookmarkedPageIds = notebook.meta.bookmarkedPageIds - removed.id,
                ),
                pages = pages,
            ),
            pageIndex = _state.value.currentPageIndex.coerceAtMost(pages.lastIndex),
        )
    }

    fun setCurrentTemplate(template: PageTemplate) {
        mutateCurrentPage(recordHistory = false) { it.copy(template = template) }
    }

    fun toggleBookmarkCurrentPage() {
        val notebook = _state.value.notebook ?: return
        val page = _state.value.currentPage ?: return
        val bookmarks = notebook.meta.bookmarkedPageIds.toMutableList()
        if (page.id in bookmarks) bookmarks.remove(page.id) else bookmarks += page.id
        commitNotebook(
            notebook.copy(meta = notebook.meta.copy(bookmarkedPageIds = bookmarks)),
            pageIndex = _state.value.currentPageIndex,
        )
    }

    val currentPageBookmarked: Boolean
        get() {
            val notebook = _state.value.notebook ?: return false
            val page = _state.value.currentPage ?: return false
            return page.id in notebook.meta.bookmarkedPageIds
        }

    // ------------------------------------------------------------ sections

    fun addSection(name: String): NotebookSection? {
        val notebook = _state.value.notebook ?: return null
        val section = NotebookSection(
            id = newNotebookId("sc"),
            name = name.ifBlank { "Section" },
            color = NOTE_COLORS[notebook.meta.sections.size % NOTE_COLORS.size],
            createdAtMs = System.currentTimeMillis(),
        )
        commitNotebook(
            notebook.copy(meta = notebook.meta.copy(sections = notebook.meta.sections + section)),
            pageIndex = _state.value.currentPageIndex,
        )
        return section
    }

    fun moveCurrentPageToSection(sectionId: String) {
        mutateCurrentPage(recordHistory = false) { it.copy(sectionId = sectionId) }
    }

    // ------------------------------------------------------------ elements

    /** Commit a finished stroke from the canvas. */
    fun addStroke(builder: StrokeBuilder) {
        val stroke = builder.build() ?: return
        mutateCurrentPage(recordHistory = true) { it.copy(elements = it.elements + stroke) }
    }

    fun addElement(element: NoteElement, select: Boolean = true) {
        mutateCurrentPage(recordHistory = true) { it.copy(elements = it.elements + element) }
        if (select) selectElement(element.id)
    }

    fun updateElement(element: NoteElement, recordHistory: Boolean = true) {
        mutateCurrentPage(recordHistory = recordHistory) { page ->
            page.copy(elements = page.elements.map { if (it.id == element.id) element else it })
        }
    }

    fun deleteElement(elementId: String) {
        mutateCurrentPage(recordHistory = true) { page ->
            page.copy(elements = page.elements.filterNot { it.id == elementId })
        }
        if (_state.value.selectedElementId == elementId) selectElement(null)
    }

    fun duplicateElement(elementId: String) {
        val page = _state.value.currentPage ?: return
        val element = page.element(elementId) ?: return
        val copy = element.withId(newNotebookId("el")).movedBy(24.0, 24.0)
        addElement(copy)
    }

    fun moveElement(elementId: String, dx: Double, dy: Double, recordHistory: Boolean = false) {
        mutateCurrentPage(recordHistory = recordHistory) { page ->
            page.copy(
                elements = page.elements.map {
                    if (it.id == elementId) it.movedBy(dx, dy) else it
                },
            )
        }
    }

    fun resizeElement(elementId: String, bounds: NoteBounds, recordHistory: Boolean = false) {
        val clamped = NoteBounds(
            bounds.x, bounds.y,
            bounds.width.coerceAtLeast(24.0), bounds.height.coerceAtLeast(24.0),
        )
        mutateCurrentPage(recordHistory = recordHistory) { page ->
            page.copy(
                elements = page.elements.map {
                    if (it.id == elementId) it.resizedTo(clamped) else it
                },
            )
        }
    }

    /** Snapshot before a drag so the whole drag is one undo step. */
    fun beginDrag() {
        val page = _state.value.currentPage ?: return
        historyFor(page.id).push(page.elements)
        refreshHistoryFlags()
    }

    fun eraseAt(x: Double, y: Double, radius: Double = 18.0, recordHistory: Boolean = true) {
        val page = _state.value.currentPage ?: return
        val erased = InkEraser.eraseAt(
            page.elements, x, y, radius, _state.value.eraserMode,
        )
        if (erased == page.elements) return
        mutateCurrentPage(recordHistory = recordHistory) { it.copy(elements = erased) }
    }

    fun toggleTape(elementId: String) {
        val page = _state.value.currentPage ?: return
        val tape = page.element(elementId) as? NoteElement.Tape ?: return
        updateElement(tape.copy(revealed = !tape.revealed), recordHistory = false)
    }

    /** Topmost element at a page point (select/move/tape taps). */
    fun elementAt(x: Double, y: Double, tolerance: Double = 10.0): NoteElement? =
        _state.value.currentPage?.let { NoteHitTest.topmostAt(it.elements, x, y, tolerance) }

    // ------------------------------------------------------------ history

    fun undo() {
        val page = _state.value.currentPage ?: return
        val restored = historyFor(page.id).undo(page.elements) ?: return
        mutateCurrentPage(recordHistory = false) { it.copy(elements = restored) }
        refreshHistoryFlags()
    }

    fun redo() {
        val page = _state.value.currentPage ?: return
        val restored = historyFor(page.id).redo(page.elements) ?: return
        mutateCurrentPage(recordHistory = false) { it.copy(elements = restored) }
        refreshHistoryFlags()
    }

    private fun refreshHistoryFlags() {
        val page = _state.value.currentPage
        val history = page?.let { histories[it.id] }
        _state.value = _state.value.copy(
            canUndo = history?.canUndo ?: false,
            canRedo = history?.canRedo ?: false,
        )
    }

    // ------------------------------------------------------------ plumbing

    private fun mutateCurrentPage(
        recordHistory: Boolean,
        change: (NotePage) -> NotePage,
    ) {
        val notebook = _state.value.notebook ?: return
        val page = _state.value.currentPage ?: return
        if (recordHistory) historyFor(page.id).push(page.elements)
        val updated = change(page).copy(updatedAtMs = System.currentTimeMillis())
        val pages = notebook.pages.map { if (it.id == page.id) updated else it }
        commitNotebook(
            notebook.copy(pages = pages),
            pageIndex = _state.value.currentPageIndex,
        )
        refreshHistoryFlags()
    }

    private fun commitNotebook(notebook: Notebook, pageIndex: Int) {
        val stamped = notebook.copy(
            meta = notebook.meta.copy(updatedAtMs = System.currentTimeMillis()),
        )
        _state.value = _state.value.copy(
            notebook = stamped,
            currentPageIndex = pageIndex.coerceIn(0, maxOf(0, stamped.pages.size - 1)),
        )
        scheduleSave(stamped)
    }

    private fun scheduleSave(notebook: Notebook) {
        saveJob?.cancel()
        _state.value = _state.value.copy(saving = true)
        saveJob = scope.launch {
            if (saveDebounceMs > 0) delay(saveDebounceMs)
            try {
                store.save(notebook)
                // A save for a notebook no longer open must not touch
                // the current notebook's saving/error state (#104).
                if (_state.value.notebook?.meta?.id == notebook.meta.id) {
                    _state.value = _state.value.copy(saving = false, error = null)
                }
            } catch (e: Exception) {
                if (_state.value.notebook?.meta?.id == notebook.meta.id) {
                    _state.value =
                        _state.value.copy(saving = false, error = e.message)
                }
            }
        }
    }

    /** Flush any pending debounced save (screen exit). */
    suspend fun flush() {
        saveJob?.cancel()
        val notebook = _state.value.notebook ?: return
        store.save(notebook)
        _state.value = _state.value.copy(saving = false)
    }
}
