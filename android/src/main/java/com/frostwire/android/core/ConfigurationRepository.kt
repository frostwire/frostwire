package com.frostwire.android.core

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.preference.PreferenceManager
import com.andrew.apollo.MusicPlaybackService
import com.frostwire.android.BuildConfig
import com.frostwire.util.Hex
import com.frostwire.util.JsonUtils
import com.frostwire.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object ConfigurationRepository {

    private val LOG = Logger.getLogger(ConfigurationRepository::class.java)

    private lateinit var dataStore: DataStore<Preferences>

    private lateinit var icebaseConsent: File
    private val icebaseWrites = Mutex()

    private val cache = ConcurrentHashMap<String, Any?>()

    private val listeners = CopyOnWriteArrayList<OnPreferenceChangeListener>()

    @Volatile
    private var initialized = false

    private val initLatch = CountDownLatch(1)

    private val defaults: Map<String, Any> by lazy { buildDefaults() }

    private val volatileKeys: Set<String> by lazy { buildVolatileKeys() }

    interface OnPreferenceChangeListener {
        fun onPreferenceChanged(key: String)
    }

    @JvmStatic
    fun initialize(context: Context) {
        if (initialized) return
        FrostwirePreferences.initialize(context)
        dataStore = FrostwirePreferences.dataStore
        migrateFromSharedPreferences(context)
        loadFromDataStore()
        loadIcebaseConsent(context)
        migrateIceBridgeRudpPortToAuto()
        migrateDistributedParticipationPreference()
        seedDefaults()
        migrateIceBridgeRoleToBoth()
        resetVolatileKeys()
        applyBuildPolicy()
        initialized = true
        initLatch.countDown()
    }

    @JvmStatic
    fun awaitInitialization(timeoutSeconds: Long = 4) {
        if (initialized) return
        try {
            initLatch.await(timeoutSeconds, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            LOG.warn("ConfigurationRepository initialization interrupted", e)
        }
    }

    @JvmStatic
    fun getString(key: String, defValue: String? = null): String? {
        val cached = cache[key]
        return when {
            cached != null -> cached as String
            defValue != null -> defValue
            else -> defaults[key] as? String
        }
    }

    @JvmStatic
    fun getString(key: String): String? = getString(key, null)

    @JvmStatic
    fun setString(key: String, value: String) {
        cache[key] = value
        persistAsync(key, value)
        notifyListeners(key)
    }

    @JvmStatic
    fun getInt(key: String, defValue: Int = 0): Int {
        val cached = cache[key]
        return when {
            cached != null -> {
                when (cached) {
                    is Int -> cached
                    is Long -> cached.toInt()
                    is String -> cached.toIntOrNull() ?: defValue
                    else -> defValue
                }
            }
            key in defaults -> (defaults[key] as? Number)?.toInt() ?: defValue
            else -> defValue
        }
    }

    @JvmStatic
    fun getInt(key: String): Int = getInt(key, 0)

    @JvmStatic
    fun setInt(key: String, value: Int) {
        cache[key] = value
        persistAsync(key, value)
        notifyListeners(key)
    }

    @JvmStatic
    fun getLong(key: String, defValue: Long = 0L): Long {
        val cached = cache[key]
        return when {
            cached != null -> {
                when (cached) {
                    is Long -> cached
                    is Int -> cached.toLong()
                    is String -> cached.toLongOrNull() ?: defValue
                    else -> defValue
                }
            }
            key in defaults -> (defaults[key] as? Number)?.toLong() ?: defValue
            else -> defValue
        }
    }

    @JvmStatic
    fun getLong(key: String): Long = getLong(key, 0L)

    @JvmStatic
    fun setLong(key: String, value: Long) {
        cache[key] = value
        persistAsync(key, value)
        notifyListeners(key)
    }

    /**
     * Stores several longs in one DataStore edit, so they reach the disk together or not at all,
     * then notifies the listeners of each key.
     */
    @JvmStatic
    fun setLongs(values: Map<String, Long>) {
        cache.putAll(values)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                dataStore.edit { prefs ->
                    for ((key, value) in values) {
                        prefs[longPreferencesKey(key)] = value
                    }
                }
            } catch (e: Throwable) {
                LOG.warn("setLongs(keys=${values.keys}) failed", e)
            }
        }
        for (key in values.keys) {
            notifyListeners(key)
        }
    }

    @JvmStatic
    fun getBoolean(key: String, defValue: Boolean = false): Boolean {
        val cached = cache[key]
        return when {
            cached != null -> cached as Boolean
            key in defaults -> defaults[key] as? Boolean ?: defValue
            else -> defValue
        }
    }

    @JvmStatic
    fun getBoolean(key: String): Boolean = getBoolean(key, false)

    @JvmStatic
    fun setBoolean(key: String, value: Boolean) {
        cache[key] = value
        persistAsync(key, value)
        notifyListeners(key)
    }

    @JvmStatic
    fun getStringArray(key: String): Array<String>? {
        val s = getString(key) ?: return null
        return try {
            JsonUtils.toObject(s, Array<String>::class.java)
        } catch (e: Throwable) {
            LOG.warn("getStringArray(key=$key) failed", e)
            null
        }
    }

    @JvmStatic
    fun setStringArray(key: String, values: Array<String>) {
        setString(key, JsonUtils.toJson(values))
    }

    @JvmStatic
    fun containsKey(key: String): Boolean = cache.containsKey(key) || defaults.containsKey(key)

    @JvmStatic
    fun addListener(listener: OnPreferenceChangeListener) {
        listeners.add(listener)
    }

    @JvmStatic
    fun removeListener(listener: OnPreferenceChangeListener) {
        listeners.remove(listener)
    }

    @JvmStatic
    fun resetToDefaults() {
        for ((key, value) in defaults) {
            // Resetting unrelated settings must not undo an explicit opt-out.
            if (key != Constants.PREF_KEY_GUI_ICEBASE_ENABLED) setDefault(key, value)
        }
    }

    @JvmStatic
    fun getDefaultValues(): Map<String, Any> = defaults

    private fun notifyListeners(key: String) {
        for (listener in listeners) {
            try {
                listener.onPreferenceChanged(key)
            } catch (e: Throwable) {
                LOG.warn("Listener error for key=$key", e)
            }
        }
    }

    // Reserve a byte while enabled. Turning reporting off only needs to truncate an
    // existing file, even when there is no room for DataStore's replacement file.
    private fun loadIcebaseConsent(context: Context) {
        val key = Constants.PREF_KEY_GUI_ICEBASE_ENABLED
        icebaseConsent = File(context.filesDir, "icebase-consent")
        try {
            if (!icebaseConsent.exists() && getBoolean(key)) {
                writeIcebaseConsent(true)
            }
            if (icebaseConsent.length() != 1L) cache[key] = false
        } catch (e: IOException) {
            cache[key] = false
            LOG.warn("Could not initialize Icebase consent", e)
        }
    }

    private fun writeIcebaseConsent(enabled: Boolean) {
        icebaseConsent.outputStream().use {
            if (enabled) it.write(1)
            it.fd.sync()
        }
    }

    private suspend fun persistIcebaseConsent(key: String, enabled: Boolean) {
        icebaseWrites.withLock {
            if (cache[key] != enabled) return
            if (!enabled) {
                try {
                    writeIcebaseConsent(false)
                } catch (e: IOException) {
                    LOG.warn("Could not save Icebase opt-out marker", e)
                }
            }
            dataStore.edit { it[booleanPreferencesKey(key)] = enabled }
            // Only clear an opt-out after the main store has accepted an explicit opt-in.
            if (enabled && cache[key] == true && icebaseConsent.length() != 1L) {
                writeIcebaseConsent(true)
            }
        }
    }

    private fun persistAsync(key: String, value: Any?) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (key == Constants.PREF_KEY_GUI_ICEBASE_ENABLED) {
                    persistIcebaseConsent(key, value as Boolean)
                } else {
                    dataStore.edit { put(it, key, value) }
                }
            } catch (e: Throwable) {
                LOG.warn("persistAsync(key=$key) failed", e)
            }
        }
    }

    private fun put(prefs: MutablePreferences, key: String, value: Any?) {
        when (value) {
            is String -> prefs[stringPreferencesKey(key)] = value
            is Int -> prefs[intPreferencesKey(key)] = value
            is Long -> prefs[longPreferencesKey(key)] = value
            is Boolean -> prefs[booleanPreferencesKey(key)] = value
            is Set<*> -> {
                @Suppress("UNCHECKED_CAST")
                prefs[stringSetPreferencesKey(key)] = value as Set<String>
            }
            null -> prefs.remove(stringPreferencesKey(key))
        }
    }

    private fun loadFromDataStore() {
        try {
            val prefs = runBlocking { dataStore.data.first() }
            for ((key, value) in prefs.asMap()) {
                cache[key.name] = value
            }
        } catch (e: Throwable) {
            // An unreadable store may contain an opt-out. Never seed "on" over it.
            cache[Constants.PREF_KEY_GUI_ICEBASE_ENABLED] = false
            LOG.warn("loadFromDataStore failed, starting with empty cache", e)
        }
    }

    private fun seedDefaults() {
        for ((key, value) in defaults) {
            if (!cache.containsKey(key)) {
                setDefault(key, value)
            }
        }
    }

    private fun migrateDistributedParticipationPreference() {
        if (!cache.containsKey(Constants.PREF_KEY_ICEBRIDGE_ENABLED)
            && cache.containsKey(Constants.PREF_KEY_SEARCH_USE_DISTRIBUTED)) {
            setDefault(
                Constants.PREF_KEY_ICEBRIDGE_ENABLED,
                getBoolean(Constants.PREF_KEY_SEARCH_USE_DISTRIBUTED),
            )
        }
    }

    /**
     * Older builds defaulted the IceBridge role to CLIENT and seeded that value, so existing
     * installs keep a leaf-only phone even after the default changed to BOTH. Upgrade a stored
     * CLIENT once; a deliberate later choice by the user is preserved via the migration flag.
     */
    private fun migrateIceBridgeRoleToBoth() {
        val flag = "_migrated_icebridge_role_both"
        if (cache[flag] == true) return
        val current = cache[Constants.PREF_KEY_ICEBRIDGE_ROLE] as? String
        if (current == null || current.equals("CLIENT", ignoreCase = true)) {
            setDefault(Constants.PREF_KEY_ICEBRIDGE_ROLE, "BOTH")
        }
        setDefault(flag, true)
    }

    private fun resetVolatileKeys() {
        for (key in volatileKeys) {
            val value = defaults[key] ?: continue
            setDefault(key, value)
        }
    }

    private fun migrateIceBridgeRudpPortToAuto() {
        val flag = "_migrated_icebridge_rudp_port_auto"
        if (cache[flag] == true) return
        val key = Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT
        val current = cache[key] as? String
        val upgraded = IceBridgePortPreferences.migrateLegacyRudpPort(current, false)
        val migrate = upgraded != current
        try {
            // Persist port and marker together before startup or a later manual edit.
            runBlocking {
                dataStore.edit { prefs ->
                    if (migrate) prefs[stringPreferencesKey(key)] = upgraded
                    prefs[booleanPreferencesKey(flag)] = true
                }
            }
            if (migrate) cache[key] = upgraded
            cache[flag] = true
        } catch (e: Throwable) {
            LOG.warn("migrateIceBridgeRudpPortToAuto failed", e)
        }
    }

    private fun setDefault(key: String, value: Any) {
        cache[key] = value
        persistAsync(key, value)
    }

    /**
     * Moves the settings of versions before 3.0.17 to DataStore, all in one write. The old ones are
     * removed only when it worked; otherwise this start uses them from memory and the next one
     * tries again (#1757).
     */
    @Suppress("DEPRECATION")
    private fun migrateFromSharedPreferences(context: Context) {
        val oldPrefs = try {
            PreferenceManager.getDefaultSharedPreferences(context)
        } catch (e: Throwable) {
            LOG.warn("Could not access SharedPreferences for migration", e)
            return
        }

        if (oldPrefs.contains("_migrated_to_datastore")) return

        val moved = HashMap<String, Any>()
        val editor = oldPrefs.edit()
        for ((key, defaultValue) in defaults) {
            if (!oldPrefs.contains(key)) continue
            try {
                val value: Any = when (defaultValue) {
                    is String -> oldPrefs.getString(key, null) ?: continue
                    is Int -> {
                        try {
                            oldPrefs.getInt(key, 0)
                        } catch (e: ClassCastException) {
                            LOG.warn("migrateFromSharedPreferences: key=$key stored as non-Int, attempting String read")
                            val s = oldPrefs.getString(key, null) ?: continue
                            s.toIntOrNull() ?: continue
                        }
                    }
                    is Long -> {
                        try {
                            oldPrefs.getLong(key, 0L)
                        } catch (e: ClassCastException) {
                            LOG.warn("migrateFromSharedPreferences: key=$key stored as non-Long, attempting String read")
                            val s = oldPrefs.getString(key, null) ?: continue
                            s.toLongOrNull() ?: continue
                        }
                    }
                    is Boolean -> {
                        try {
                            oldPrefs.getBoolean(key, false)
                        } catch (e: ClassCastException) {
                            LOG.warn("migrateFromSharedPreferences: key=$key stored as non-Boolean, attempting String read")
                            val s = oldPrefs.getString(key, null) ?: continue
                            s.toBooleanStrictOrNull() ?: continue
                        }
                    }
                    else -> continue
                }
                moved[key] = value
                editor.remove(key)
            } catch (e: Throwable) {
                LOG.warn("migrateFromSharedPreferences: key=$key failed", e)
            }
        }

        cache.putAll(moved)
        // What DataStore already has is newer: it was saved after an earlier try that failed.
        // Defaults aren't among it, since seedDefaults() skips the keys that are in the cache.
        val saved = moved.isEmpty() || DataStoreManager.edit(dataStore) { prefs ->
            val stored = prefs.asMap().keys.map { it.name }
            for ((key, value) in moved) {
                if (key !in stored) put(prefs, key, value)
            }
        }
        if (!saved) {
            LOG.warn("migrateFromSharedPreferences: not saved, trying again at the next start")
            return
        }

        editor.putBoolean("_migrated_to_datastore", true)
        editor.apply()
        LOG.info("migrateFromSharedPreferences: migration complete")
    }

    private fun buildDefaults(): Map<String, Any> {
        val m = HashMap<String, Any>()
        m[Constants.PREF_KEY_CORE_UUID] = uuidToString(UUID.randomUUID())
        m[Constants.PREF_KEY_CORE_LAST_SEEN_VERSION_BUILD] = ""
        m[Constants.PREF_KEY_MAIN_APPLICATION_ON_CREATE_TIMESTAMP] = System.currentTimeMillis()

        m[Constants.PREF_KEY_GUI_VIBRATE_ON_FINISHED_DOWNLOAD] = true
        m[Constants.PREF_KEY_GUI_LAST_MEDIA_TYPE_FILTER] = Constants.FILE_TYPE_TORRENTS.toInt()
        m[Constants.PREF_KEY_GUI_TOS_ACCEPTED] = false
        m[Constants.PREF_KEY_GUI_FINISHED_DOWNLOADS_BETWEEN_RATINGS_REMINDER] = 10
        m[Constants.PREF_KEY_GUI_INITIAL_SETTINGS_COMPLETE] = false
        m[Constants.PREF_KEY_GUI_ICEBASE_ENABLED] = true
        m[Constants.PREF_KEY_GUI_ENABLE_PERMANENT_STATUS_NOTIFICATION] = true
        m[Constants.PREF_KEY_GUI_SEARCH_KEYWORDFILTERDRAWER_TIP_TOUCHTAGS_DISMISSED] = false
        m[Constants.PREF_KEY_GUI_SEARCH_FILTER_DRAWER_BUTTON_CLICKED] = false
        m[Constants.PREF_KEY_GUI_SHOW_TRANSFERS_ON_DOWNLOAD_START] = true
        m[Constants.PREF_KEY_GUI_SHOW_NEW_TRANSFER_DIALOG] = true
        m[Constants.PREF_KEY_GUI_SUPPORT_VPN_THRESHOLD] = 50
        m[Constants.PREF_KEY_GUI_INSTALLATION_TIMESTAMP] = -1L
        m[Constants.PREF_KEY_GUI_DISTRACTION_FREE_SEARCH] = true
        m[Constants.PREF_KEY_GUI_PLAYER_REPEAT_MODE] = MusicPlaybackService.REPEAT_ALL
        m[Constants.PREF_KEY_GUI_PLAYER_SHUFFLE_ENABLED] = false
        m[Constants.PREF_KEY_GUI_THEME_MODE] = "system"

        m[Constants.PREF_KEY_SEARCH_COUNT_DOWNLOAD_FOR_TORRENT_DEEP_SCAN] = 20
        m[Constants.PREF_KEY_SEARCH_COUNT_ROUNDS_FOR_TORRENT_DEEP_SCAN] = 10
        m[Constants.PREF_KEY_SEARCH_INTERVAL_MS_FOR_TORRENT_DEEP_SCAN] = 2000
        m[Constants.PREF_KEY_SEARCH_MIN_SEEDS_FOR_TORRENT_DEEP_SCAN] = 20
        m[Constants.PREF_KEY_SEARCH_MIN_SEEDS_FOR_TORRENT_RESULT] = 20
        m[Constants.PREF_KEY_SEARCH_MAX_TORRENT_FILES_TO_INDEX] = 100
        m[Constants.PREF_KEY_SEARCH_FULLTEXT_SEARCH_RESULTS_LIMIT] = 256

        m[Constants.PREF_KEY_SEARCH_USE_SOUNDCLOUD] = true
        m[Constants.PREF_KEY_SEARCH_USE_ARCHIVEORG] = true
        m[Constants.PREF_KEY_SEARCH_USE_FROSTCLICK] = true
        m[Constants.PREF_KEY_SEARCH_USE_NYAA] = true
        m[Constants.PREF_KEY_SEARCH_USE_TPB] = true
        m[Constants.PREF_KEY_SEARCH_USE_TORRENTZ2] = true
        m[Constants.PREF_KEY_SEARCH_USE_APIBAY] = true
        m[Constants.PREF_KEY_SEARCH_USE_ONE337X] = true
        m[Constants.PREF_KEY_SEARCH_USE_BITSEARCH] = true
        m[Constants.PREF_KEY_SEARCH_USE_THERARBG] = true
        m[Constants.PREF_KEY_SEARCH_USE_TORRENTDOWNLOAD] = true
        m[Constants.PREF_KEY_SEARCH_USE_YTS] = true
        m[Constants.PREF_KEY_SEARCH_USE_LINUXTRACKER] = true
        // Local is a diagnostic: same LocalIndex path as inbound IceBridge answers.
        // Off by default so normal search is web + Distributed only.
        m[Constants.PREF_KEY_SEARCH_USE_LOCAL] = false
        m[Constants.PREF_KEY_SEARCH_USE_DISTRIBUTED] = true
        m[Constants.PREF_KEY_ICEBRIDGE_ENABLED] = true
        m[Constants.PREF_KEY_ICEBRIDGE_USE_REMOTE] = false
        m[Constants.PREF_KEY_ICEBRIDGE_REMOTE_URL] = ""
        m[Constants.PREF_KEY_ICEBRIDGE_REMOTE_TOKEN] = ""
        // Stored as strings so EditTextPreference works with PreferenceDataStore.
        m[Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT] = "0"
        m[Constants.PREF_KEY_ICEBRIDGE_ROLE] = "BOTH"
        m[Constants.PREF_KEY_ICEBRIDGE_USE_RUST_RELAY] = false
        m[Constants.PREF_KEY_ICEBRIDGE_PUBLIC_CATALOG] = true
        m[Constants.PREF_KEY_SEARCH_USE_YT] = (Constants.IS_BASIC_AND_DEBUG || !Constants.IS_GOOGLE_PLAY_DISTRIBUTION)
        m[Constants.PREF_KEY_SEARCH_USE_KNABEN] = true
        m[Constants.PREF_KEY_SEARCH_USE_TORRENTSCSV] = true

        m[Constants.PREF_KEY_NETWORK_ENABLE_DHT] = true
        m[Constants.PREF_KEY_NETWORK_USE_WIFI_ONLY] = false
        m[Constants.PREF_KEY_NETWORK_BITTORRENT_ON_VPN_ONLY] = false
        // Daily data limit: opt-in, off by default (frostwire/frostwire#28).
        m[Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_ENABLED] = false
        // Stored as a string so EditTextPreference works with PreferenceDataStore.
        m[Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MB] = "500"
        m[Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MOBILE_ONLY] = true
        m[Constants.PREF_KEY_NETWORK_DAILY_DATA_USED_BYTES] = 0L
        m[Constants.PREF_KEY_NETWORK_DAILY_DATA_USED_DAY] = -1L

        m[Constants.PREF_KEY_NETWORK_I2P_ENABLED] = false
        m[Constants.PREF_KEY_NETWORK_I2P_HOSTNAME] = "127.0.0.1"
        m[Constants.PREF_KEY_NETWORK_I2P_PORT] = "7656"
        m[Constants.PREF_KEY_NETWORK_I2P_ALLOW_MIXED] = false
        m[Constants.PREF_KEY_NETWORK_I2P_DEFAULT_NETWORK_MODE] = "MIXED"
        m[Constants.PREF_KEY_NETWORK_I2P_INBOUND_QUANTITY] = "3"
        m[Constants.PREF_KEY_NETWORK_I2P_OUTBOUND_QUANTITY] = "3"
        m[Constants.PREF_KEY_NETWORK_I2P_INBOUND_LENGTH] = "3"
        m[Constants.PREF_KEY_NETWORK_I2P_OUTBOUND_LENGTH] = "3"
        m[Constants.PREF_KEY_NETWORK_NATPMP_GATEWAY] = ""
        m[Constants.PREF_KEY_NETWORK_NATPMP_LEASE_DURATION] = "3600"
        m[Constants.PREF_KEY_NETWORK_ALLOW_MULTIPLE_CONNECTIONS_PER_PID] = false

        m[Constants.PREF_KEY_TORRENT_SEED_FINISHED_TORRENTS] = false
        m[Constants.PREF_KEY_TORRENT_SEED_FINISHED_TORRENTS_WIFI_ONLY] = true
        m[Constants.PREF_KEY_TORRENT_MAX_DOWNLOAD_SPEED] = 0L
        m[Constants.PREF_KEY_TORRENT_MAX_UPLOAD_SPEED] = 0L
        m[Constants.PREF_KEY_TORRENT_MAX_DOWNLOADS] = 4L
        m[Constants.PREF_KEY_TORRENT_MAX_UPLOADS] = 4L
        m[Constants.PREF_KEY_TORRENT_MAX_TOTAL_CONNECTIONS] = 200L
        m[Constants.PREF_KEY_TORRENT_MAX_PEERS] = 200L
        m[Constants.PREF_KEY_TORRENT_DELETE_STARTED_TORRENT_FILES] = false
        m[Constants.PREF_KEY_TORRENT_TRANSFER_DETAIL_LAST_SELECTED_TAB_INDEX] = 1
        m[Constants.PREF_KEY_TORRENT_SEQUENTIAL_TRANSFERS_ENABLED] = false
        m[Constants.PREF_KEY_TORRENT_INCOMING_PORT_START] = 1024
        m[Constants.PREF_KEY_TORRENT_INCOMING_PORT_END] = 57000

        m[Constants.PREF_KEY_STORAGE_PATH] = Environment.getExternalStorageDirectory().absolutePath

        return m
    }

    private fun buildVolatileKeys(): Set<String> = setOf(
        Constants.PREF_KEY_SEARCH_COUNT_DOWNLOAD_FOR_TORRENT_DEEP_SCAN,
        Constants.PREF_KEY_SEARCH_COUNT_ROUNDS_FOR_TORRENT_DEEP_SCAN,
        Constants.PREF_KEY_SEARCH_INTERVAL_MS_FOR_TORRENT_DEEP_SCAN,
        Constants.PREF_KEY_SEARCH_MIN_SEEDS_FOR_TORRENT_DEEP_SCAN,
        Constants.PREF_KEY_SEARCH_MIN_SEEDS_FOR_TORRENT_RESULT,
        Constants.PREF_KEY_SEARCH_MAX_TORRENT_FILES_TO_INDEX,
        Constants.PREF_KEY_SEARCH_FULLTEXT_SEARCH_RESULTS_LIMIT,
        Constants.PREF_KEY_MAIN_APPLICATION_ON_CREATE_TIMESTAMP,
    )

    private fun applyBuildPolicy() {
        if (!BuildConfig.DEBUG) {
            setDefault(Constants.PREF_KEY_SEARCH_USE_LOCAL, false)
        }
    }

    private fun uuidToString(uuid: UUID): String {
        val msb = uuid.mostSignificantBits
        val lsb = uuid.leastSignificantBits
        val buffer = ByteArray(16)
        for (i in 0..7) buffer[i] = (msb ushr 8 * (7 - i)).toByte()
        for (i in 8..15) buffer[i] = (lsb ushr 8 * (7 - i)).toByte()
        return Hex.encode(buffer)
    }
}
