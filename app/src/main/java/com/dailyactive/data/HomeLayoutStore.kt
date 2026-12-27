package com.dailyactive.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dailyactive.domain.HomeLayout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.homeLayoutStore by preferencesDataStore("home_layout")

/**
 * The Today screen's card order and hidden cards. Its own DataStore file, so it never touches the
 * settings people already have; with nothing stored every card shows in the default order.
 */
class HomeLayoutStore(context: Context) {
    private val store = context.applicationContext.homeLayoutStore
    private val orderKey = stringPreferencesKey("order")
    private val hiddenKey = stringPreferencesKey("hidden")
    // Set once a layout is saved after the minimal redesign (1.2.1). Layouts saved before it, when
    // Today showed every card, start over from the minimal default once.
    private val minimalKey = androidx.datastore.preferences.core.booleanPreferencesKey("minimal_v1")

    val layout: Flow<HomeLayout> = store.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { HomeLayout.decode(it[orderKey], if (it[minimalKey] == true) it[hiddenKey] else null) }

    suspend fun save(layout: HomeLayout) {
        store.edit {
            it[orderKey] = layout.encodeOrder()
            it[hiddenKey] = layout.encodeHidden()
            it[minimalKey] = true
        }
    }

    suspend fun reset() {
        store.edit {
            it.remove(orderKey)
            it.remove(hiddenKey)
        }
    }
}
