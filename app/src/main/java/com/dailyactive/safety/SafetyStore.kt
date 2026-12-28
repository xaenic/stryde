package com.dailyactive.safety

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dailyactive.domain.EmergencyInfo
import com.dailyactive.domain.SafetyContact
import com.dailyactive.domain.decodeSafetyContacts
import com.dailyactive.domain.encodeSafetyContacts
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.safetyStore by preferencesDataStore("safety")

/**
 * Safety contacts, emergency info and the armed check-in, in their own DataStore file. Every key
 * is optional, so people updating from older versions simply start with nothing set.
 */
class SafetyStore(context: Context) {
    private val store = context.applicationContext.safetyStore

    private val data: Flow<Preferences> = store.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }

    val contacts: Flow<List<SafetyContact>> = data.map { decodeSafetyContacts(it[CONTACTS]) }

    val emergency: Flow<EmergencyInfo> = data.map {
        EmergencyInfo(it[ICE_NAME].orEmpty(), it[ICE_BLOOD].orEmpty(), it[ICE_ALLERGIES].orEmpty(), it[ICE_NOTES].orEmpty())
    }

    /** When the armed check-in should ask "Are you OK?"; 0 when none is armed. */
    val checkInAt: Flow<Long> = data.map { it[CHECK_IN_AT] ?: 0L }

    suspend fun saveContacts(contacts: List<SafetyContact>) {
        store.edit { it[CONTACTS] = encodeSafetyContacts(contacts) }
    }

    suspend fun saveEmergency(info: EmergencyInfo) {
        store.edit {
            it[ICE_NAME] = info.name
            it[ICE_BLOOD] = info.bloodType
            it[ICE_ALLERGIES] = info.allergies
            it[ICE_NOTES] = info.notes
        }
    }

    suspend fun saveCheckIn(alertAt: Long) {
        store.edit { it[CHECK_IN_AT] = alertAt }
    }

    suspend fun currentContacts() = contacts.first()

    private companion object {
        val CONTACTS = stringPreferencesKey("contacts")
        val ICE_NAME = stringPreferencesKey("ice_name")
        val ICE_BLOOD = stringPreferencesKey("ice_blood_type")
        val ICE_ALLERGIES = stringPreferencesKey("ice_allergies")
        val ICE_NOTES = stringPreferencesKey("ice_notes")
        val CHECK_IN_AT = longPreferencesKey("check_in_at")
    }
}
