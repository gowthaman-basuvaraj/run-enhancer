package com.gowthaman.steady

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gowthaman.steady.data.DocumentStore
import com.gowthaman.steady.data.SafStore
import com.gowthaman.steady.data.SharedPrefsStore

/**
 * Holds the [AppModel] across configuration changes, and hands it the two Android things it
 * needs: a place to remember the folder, and a way to open it.
 *
 * That is the whole of this class. Everything about plans, folds, gates and paces is in
 * :core, which is why this file is twenty lines rather than two hundred.
 */
class AppViewModel(application: Application) : AndroidViewModel(application) {

    val model: AppModel = AppModel(
        prefs = SharedPrefsStore(application),
        openStore = ::openFolder,
        scope = viewModelScope,
    )

    /**
     * Opens a SAF tree URI as a document store, or returns null when it is unreachable.
     *
     * Null rather than an exception: a folder on a card that has been removed, or a grant
     * that has lapsed, is a normal thing to come back to and the app should say so rather
     * than crash.
     */
    private fun openFolder(token: String): DocumentStore? = runCatching {
        SafStore(getApplication(), Uri.parse(token))
    }.getOrNull()
}
