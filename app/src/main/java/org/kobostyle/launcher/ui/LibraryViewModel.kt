package org.kobostyle.launcher.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.kobostyle.launcher.R
import org.kobostyle.launcher.data.books.*
import org.kobostyle.launcher.data.db.*
import org.kobostyle.launcher.spirits.PagedCatalog

class LibraryViewModel @JvmOverloads constructor(
    application: Application,
    val repository: LibraryRepository = LibraryRepository(application, LibraryDatabase.get(application).library()),
    scalable: Boolean = application.getSharedPreferences("spirits_v4", 0).getBoolean("feature.meow_spirits_v4", false),
    val sleepCover: org.kobostyle.launcher.data.cover.SleepCover = org.kobostyle.launcher.data.cover.SleepCover(application)
) : AndroidViewModel(application) {
    val books = (if (scalable) flowOf(emptyList<Book>()) else repository.dao.observeBooks()).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val catalog = books.map { withContext(Dispatchers.Default) { BookCatalog(it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BookCatalog(emptyList()))
    val sources = repository.dao.observeSources().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val progress = MutableStateFlow(ScanProgress())
    val message = MutableStateFlow<Int?>(null)
    private var work: Job? = null
    fun refresh() { viewModelScope.launch { repository.refreshAccess() } }
    private suspend fun scanAndSync(folderUri: String?, index: PagedCatalog?) {
        // A scan is not complete for the user until the search projection has caught up.
        repository.scan(folderUri) { progress.value = it.copy(running = true, indexing = !it.running && index != null) }
        if (index != null) {
            try { withContext(Dispatchers.IO) { index.sync() } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { message.value = R.string.index_update_error }
        }
    }
    fun add(uris: List<Uri>, tree: Boolean, flags: Int, index: PagedCatalog? = null) {
        if (work?.isActive == true) return
        work = viewModelScope.launch {
            progress.value = ScanProgress(running = true)
            message.value = null
            try {
                uris.distinct().take(100).forEach { uri ->
                    try { repository.addSource(uri, tree, flags) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { message.value = R.string.temporary_grant }
                }
                scanAndSync(null,index)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message.value = R.string.source_error }
            finally { progress.value = progress.value.copy(running = false, indexing = false) }
        }
    }
    fun scan(folderUri: String? = null, index: PagedCatalog? = null) {
        if (work?.isActive == true) return
        work = viewModelScope.launch {
            message.value = null
            progress.value = ScanProgress(running = true)
            try { scanAndSync(folderUri,index) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { message.value = R.string.source_error }
            finally { progress.value = progress.value.copy(running = false, indexing = false) }
        }
    }
    fun cancel() { work?.cancel(); message.value = R.string.scan_cancelled }
    private var coverJob: Job? = null
    private fun updateSleepCover(book: Book) {
        coverJob?.cancel()
        coverJob = viewModelScope.launch { sleepCover.update(book) }
    }
    fun opened(book: Book) {
        viewModelScope.launch {
            repository.dao.opened(book.identity, System.currentTimeMillis())
            if (sleepCover.enabled) updateSleepCover(book)
        }
    }
    override fun onCleared() { work?.cancel(); /* Room lives for this app process; do not close under an IO query. */ }
}
