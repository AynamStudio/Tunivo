package com.tunivo.app.core

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.tunivo.app.library.LibrarySongFilter
import com.tunivo.app.library.LibrarySongSort
import com.tunivo.app.models.SavedSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode { SYSTEM, DARK, LIGHT }

/** Small typed wrapper over SharedPreferences. Avoids pulling in DataStore for a handful of values. */
class Prefs(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(ThemeMode.entries.getOrElse(sp.getInt(K_THEME, 1)) { ThemeMode.DARK })
    val themeMode: StateFlow<ThemeMode> = _themeMode

    private val _pureBlack = MutableStateFlow(sp.getBoolean(K_PURE_BLACK, false))
    val pureBlack: StateFlow<Boolean> = _pureBlack

    private val _pauseWhenNoisy = MutableStateFlow(sp.getBoolean(K_NOISY, true))
    val pauseWhenNoisy: StateFlow<Boolean> = _pauseWhenNoisy

    private val _folders = MutableStateFlow(sp.getStringSet(K_FOLDERS, emptySet()).orEmpty().toSortedSet().toList())
    val folders: StateFlow<List<String>> = _folders

    fun setThemeMode(mode: ThemeMode) {
        sp.edit { putInt(K_THEME, mode.ordinal) }
        _themeMode.value = mode
    }

    fun setPureBlack(value: Boolean) {
        sp.edit { putBoolean(K_PURE_BLACK, value) }
        _pureBlack.value = value
    }

    fun setPauseWhenNoisy(value: Boolean) {
        sp.edit { putBoolean(K_NOISY, value) }
        _pauseWhenNoisy.value = value
    }

    /** Random, stable id that identifies this phone to hosts so a dropped connection can resume without asking again. */
    val roomDeviceId: String
        get() = sp.getString(K_DEVICE_ID, null) ?: java.util.UUID.randomUUID().toString().replace("-", "").also { id ->
            sp.edit { putString(K_DEVICE_ID, id) }
        }

    private val _roomName = MutableStateFlow(sp.getString(K_ROOM_NAME, null) ?: android.os.Build.MODEL.orEmpty().ifBlank { "Phone" })
    val roomDisplayName: StateFlow<String> = _roomName

    fun setRoomDisplayName(name: String) {
        val clean = name.trim().take(24).ifBlank { android.os.Build.MODEL.orEmpty().ifBlank { "Phone" } }
        sp.edit { putString(K_ROOM_NAME, clean) }
        _roomName.value = clean
    }

    private val _syncOffsetMs = MutableStateFlow(sp.getInt(K_SYNC_OFFSET, 0))
    /** Per-phone delay compensation for slow outputs such as Bluetooth headphones. Positive plays this phone earlier. */
    val syncOffsetMs: StateFlow<Int> = _syncOffsetMs

    fun setSyncOffsetMs(value: Int) {
        val v = value.coerceIn(-1000, 1000)
        sp.edit { putInt(K_SYNC_OFFSET, v) }
        _syncOffsetMs.value = v
    }

    fun addFolder(uri: String) = updateFolders { it + uri }

    fun removeFolder(uri: String) = updateFolders { it - uri }

    private fun updateFolders(change: (Set<String>) -> Set<String>) {
        val next = change(_folders.value.toSet())
        sp.edit { putStringSet(K_FOLDERS, next) }
        _folders.value = next.toSortedSet().toList()
    }

    var scanGeneration: Long
        get() = sp.getLong(K_GENERATION, 0L)
        set(value) = sp.edit { putLong(K_GENERATION, value) }

    var notificationPermissionAsked: Boolean
        get() = sp.getBoolean(K_NOTIF_ASKED, false)
        set(value) = sp.edit { putBoolean(K_NOTIF_ASKED, value) }

    /** Epoch millis at which the developer-support card may next appear. 0 means it has never been handled. */
    var supportPromptDueAt: Long
        get() = sp.getLong(K_SUPPORT_DUE, 0L)
        set(value) = sp.edit { putLong(K_SUPPORT_DUE, value) }

    private val _librarySort = MutableStateFlow(LibrarySongSort.fromName(sp.getString(K_LIBRARY_SORT, null)))
    val librarySort: StateFlow<LibrarySongSort> = _librarySort

    fun setLibrarySort(sort: LibrarySongSort) {
        sp.edit { putString(K_LIBRARY_SORT, sort.name) }
        _librarySort.value = sort
    }

    private val _libraryFilter = MutableStateFlow(LibrarySongFilter.fromName(sp.getString(K_LIBRARY_FILTER, null)))
    val libraryFilter: StateFlow<LibrarySongFilter> = _libraryFilter

    fun setLibraryFilter(filter: LibrarySongFilter) {
        sp.edit { putString(K_LIBRARY_FILTER, filter.name) }
        _libraryFilter.value = filter
    }

    /** Last queue, kept so playback can resume after the process was killed. */
    fun saveSession(session: SavedSession) = sp.edit {
        putString(K_SESSION_IDS, session.songIds.joinToString(","))
        putInt(K_SESSION_INDEX, session.index)
        putLong(K_SESSION_POS, session.positionMs)
    }

    fun loadSession(): SavedSession? {
        val ids = sp.getString(K_SESSION_IDS, null)?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty()
        if (ids.isEmpty()) return null
        return SavedSession(ids, sp.getInt(K_SESSION_INDEX, 0).coerceIn(0, ids.lastIndex), sp.getLong(K_SESSION_POS, 0L))
    }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.registerOnSharedPreferenceChangeListener(listener)

    companion object {
        const val NAME = "tunivo_prefs"
        const val K_NOISY = "pause_when_noisy"
        private const val K_DEVICE_ID = "room_device_id"
        private const val K_ROOM_NAME = "room_display_name"
        private const val K_SYNC_OFFSET = "room_sync_offset_ms"
        private const val K_THEME = "theme"
        private const val K_PURE_BLACK = "pure_black"
        private const val K_FOLDERS = "folders"
        private const val K_GENERATION = "scan_generation"
        private const val K_NOTIF_ASKED = "notif_asked"
        private const val K_SUPPORT_DUE = "support_prompt_due_at"
        private const val K_SESSION_IDS = "session_ids"
        private const val K_SESSION_INDEX = "session_index"
        private const val K_SESSION_POS = "session_pos"
        private const val K_LIBRARY_SORT = "library_song_sort"
        private const val K_LIBRARY_FILTER = "library_song_filter"
    }
}
