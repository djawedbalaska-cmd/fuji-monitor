package com.fujimonitor.app.session

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner

/**
 * Per-source owner for ViewModels that outlive a single composition but not a source switch.
 *
 * Clearing it runs `ViewModel.onCleared()`, which lets a monitor ViewModel cancel its own
 * `viewModelScope`. The Activity must never cancel that scope directly: it belongs to the
 * ViewModel, and a stale source must be cleaned up through its owner instead.
 */
class SourceViewModelStoreOwner : ViewModelStoreOwner {

    private val store = ViewModelStore()

    override val viewModelStore: ViewModelStore get() = store

    fun clear() = store.clear()
}
