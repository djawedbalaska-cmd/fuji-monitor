package com.fujimonitor.app.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceViewModelStoreOwnerTest {

    @Test
    fun clearing_owner_runs_view_model_on_cleared() {
        val owner = SourceViewModelStoreOwner()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = MarkerViewModel() as T
        }
        val viewModel = ViewModelProvider(owner, factory)[MarkerViewModel::class.java]
        assertFalse(viewModel.cleared)

        owner.clear()

        assertTrue(viewModel.cleared)
    }

    private class MarkerViewModel : ViewModel() {
        var cleared: Boolean = false
            private set

        override fun onCleared() {
            cleared = true
        }
    }
}
