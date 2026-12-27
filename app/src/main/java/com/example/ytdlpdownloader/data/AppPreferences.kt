package com.example.ytdlpdownloader.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ytdlpdownloader.model.AppSettings
import com.example.ytdlpdownloader.model.DownloadHistoryItem
import com.example.ytdlpdownloader.model.UpdateChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "ytdlp_prefs")

class AppPreferences(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val historySerializer = ListSerializer(DownloadHistoryItem.serializer())

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val channelName = prefs[KEY_UPDATE_CHANNEL]
        val channel = UpdateChannel.entries.firstOrNull { it.name == channelName }
            ?: UpdateChannel.STABLE
        AppSettings(
            updateChannel = channel,
            customSafTreeUri = prefs[KEY_SAF_TREE_URI],
            customSafLabel = prefs[KEY_SAF_LABEL],
            allowPlaylistDefault = prefs[KEY_ALLOW_PLAYLIST] ?: false
        )
    }

    val historyFlow: Flow<List<DownloadHistoryItem>> = context.dataStore.data.map { prefs ->
        val raw = prefs[KEY_HISTORY_JSON].orEmpty()
        if (raw.isBlank()) {
            emptyList()
        } else {
            runCatching { json.decodeFromString(historySerializer, raw) }
                .getOrDefault(emptyList())
        }
    }

    suspend fun setUpdateChannel(channel: UpdateChannel) {
        context.dataStore.edit { it[KEY_UPDATE_CHANNEL] = channel.name }
    }

    suspend fun setCustomSafFolder(uriString: String?, label: String?) {
        context.dataStore.edit { prefs ->
            if (uriString == null) {
                prefs.remove(KEY_SAF_TREE_URI)
                prefs.remove(KEY_SAF_LABEL)
            } else {
                prefs[KEY_SAF_TREE_URI] = uriString
                prefs[KEY_SAF_LABEL] = label ?: uriString
            }
        }
    }

    suspend fun setAllowPlaylistDefault(allow: Boolean) {
        context.dataStore.edit { it[KEY_ALLOW_PLAYLIST] = allow }
    }

    suspend fun addHistoryItem(item: DownloadHistoryItem) {
        context.dataStore.edit { prefs ->
            val current = prefs[KEY_HISTORY_JSON]
                ?.takeIf { it.isNotBlank() }
                ?.let { raw ->
                    runCatching { json.decodeFromString(historySerializer, raw) }
                        .getOrDefault(emptyList())
                }
                ?: emptyList()
            val updated = (listOf(item) + current).take(MAX_HISTORY_ITEMS)
            prefs[KEY_HISTORY_JSON] = json.encodeToString(historySerializer, updated)
        }
    }

    suspend fun removeHistoryItem(id: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[KEY_HISTORY_JSON]
                ?.takeIf { it.isNotBlank() }
                ?.let { raw ->
                    runCatching { json.decodeFromString(historySerializer, raw) }
                        .getOrDefault(emptyList())
                }
                ?: emptyList()
            val updated = current.filterNot { it.id == id }
            prefs[KEY_HISTORY_JSON] = json.encodeToString(historySerializer, updated)
        }
    }

    suspend fun clearHistory() {
        context.dataStore.edit { it.remove(KEY_HISTORY_JSON) }
    }

    private companion object {
        val KEY_UPDATE_CHANNEL = stringPreferencesKey("update_channel")
        val KEY_SAF_TREE_URI = stringPreferencesKey("saf_tree_uri")
        val KEY_SAF_LABEL = stringPreferencesKey("saf_label")
        val KEY_ALLOW_PLAYLIST = booleanPreferencesKey("allow_playlist_default")
        val KEY_HISTORY_JSON = stringPreferencesKey("history_json")
        const val MAX_HISTORY_ITEMS = 300
    }
}
