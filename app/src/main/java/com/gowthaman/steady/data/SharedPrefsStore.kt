package com.gowthaman.steady.data

import android.content.Context

/**
 * [KeyValueStore] over SharedPreferences.
 *
 * Two methods, because one value is kept here: where the data folder is. That is a
 * device-specific content:// URI and means nothing on another machine, so it must not live
 * in a synced file -- which is the whole reason this port exists.
 *
 * apply() rather than commit(): the write goes to memory immediately and to disk on a
 * background thread. Losing the last write to a kill -9 is a fair trade for never blocking
 * the UI thread.
 */
class SharedPrefsStore(context: Context) : KeyValueStore {

    private val sp = context.applicationContext
        .getSharedPreferences("steady.settings", Context.MODE_PRIVATE)

    override fun getString(key: String): String? = sp.getString(key, null)

    override fun putString(key: String, value: String?) {
        sp.edit().putString(key, value).apply()
    }
}
