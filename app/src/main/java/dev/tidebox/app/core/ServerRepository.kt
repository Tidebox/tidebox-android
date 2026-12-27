package dev.tidebox.app.core

import dev.tidebox.app.data.api.Capabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Feature names of `GET /api/v1/capabilities` -> `features`. */
object Feature {
    const val FILES = "files"
    const val UPLOADS = "uploads"
    const val CHANGES = "changes"
    const val LOOKUP = "lookup"
    const val VERSIONS = "versions"
    const val SHARES = "shares"
    const val UPLOAD_LINKS = "upload_links"
    const val ALBUMS = "albums"
    const val PHOTOS = "photos"
    const val PHOTO_METADATA = "photo_metadata"
    const val SIGNED_LINKS = "signed_links"
    const val DEVICE_SETTINGS = "device_settings"
    const val QUICK_LOGIN = "quick_login"
    const val WEBDAV = "webdav"
    const val APP_UPDATES = "app_updates"
    /** People: faces grouped by person (rev 3). GET people says whether it is switched on. */
    const val PEOPLE = "people"
    /** Bursts and similar shots with the shot to keep (rev 3). */
    const val PHOTO_CLEANUP = "photo_cleanup"
    /** folders/{id}/children?media=hide|only: the Files view without photos and videos. */
    const val FILES_WITHOUT_MEDIA = "files_without_media"
    /** GET/PUT appearance: the account's theme, shared with the web app (core/ThemeSync). */
    const val APPEARANCE_SYNC = "appearance_sync"
    /** GET shared and the file API on items other accounts shared with this one. */
    const val PEOPLE_SHARING = "people_sharing"
}

/**
 * What the paired server offers. [caps] is null for a server of `api_revision` 1
 * (no capabilities endpoint: only pairing and quick sign-in work), or while
 * nothing could be loaded yet.
 */
data class ServerState(
    val loaded: Boolean = false,
    val caps: Capabilities? = null,
    /** The server answered 404 for the capabilities endpoint (rev 1). */
    val legacy: Boolean = false,
    /** `api_version` of the server is not 1: the app refuses it. */
    val incompatible: Boolean = false,
    val lastError: Throwable? = null,
) {
    val revision: Int get() = caps?.apiRevision ?: 1

    /** Whether a feature can be used. Quick sign-in is rev 1 and on unless switched off. */
    fun has(feature: String): Boolean {
        if (incompatible) return false
        if (feature == Feature.QUICK_LOGIN) return caps?.features?.get(feature) ?: true
        val c = caps ?: return false
        return c.apiVersion == 1 && c.features[feature] == true
    }

    fun policies(kind: String, fallback: List<String>): List<String> =
        caps?.conflictPolicies?.get(kind)?.takeIf { it.isNotEmpty() } ?: fallback
}

class ServerRepository(
    private val api: ApiProvider,
    private val sessions: SessionManager,
    private val settings: AppSettings,
) {
    private val _state = MutableStateFlow(ServerState())
    val state: StateFlow<ServerState> = _state.asStateFlow()
    private val mutex = Mutex()

    fun has(feature: String) = _state.value.has(feature)

    /** Load the cached capabilities (fast, offline) before the first refresh. */
    suspend fun loadCached() {
        if (_state.value.loaded) return
        val json = settings.cachedCapabilities() ?: return
        val caps = runCatching { AppJson.decodeFromString(Capabilities.serializer(), json) }.getOrNull() ?: return
        _state.value = ServerState(loaded = true, caps = caps, incompatible = caps.apiVersion != 1)
    }

    /** GET capabilities + GET me; keeps the last known state on network errors. */
    suspend fun refresh(): ServerState = mutex.withLock {
        val session = sessions.current ?: return@withLock _state.value
        val service = api.apiFor(session.baseUrl)
        var next = _state.value
        try {
            val caps = apiCall { service.capabilities() }
            settings.setCachedCapabilities(AppJson.encodeToString(Capabilities.serializer(), caps))
            next = ServerState(loaded = true, caps = caps, incompatible = caps.apiVersion != 1)
        } catch (e: ApiException) {
            if (e.status == 404) {
                settings.setCachedCapabilities(null)
                next = ServerState(loaded = true, legacy = true)
            } else {
                next = next.copy(loaded = true, lastError = e)
            }
        } catch (e: java.io.IOException) {
            loadCached()
            next = _state.value.copy(loaded = true, lastError = e)
        } catch (e: kotlinx.serialization.SerializationException) {
            // Not a Tidebox answer (captive portal, an access proxy's login page).
            loadCached()
            next = _state.value.copy(loaded = true, lastError = java.io.IOException(e.message, e))
        } catch (e: IllegalArgumentException) {
            loadCached()
            next = _state.value.copy(loaded = true, lastError = java.io.IOException(e.message, e))
        }
        try {
            val me = apiCall { service.me() }
            sessions.update {
                it.copy(
                    deviceName = me.device.name.ifBlank { it.deviceName },
                    userName = me.user.name,
                    userEmail = me.user.email,
                    webdavUrl = me.server.webdav?.url ?: it.webdavUrl,
                    uploadsWithToken = me.server.uploads?.deviceToken ?: false,
                    serverName = me.server.name ?: it.serverName,
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Revocation is noticed by the interceptor; anything else is not fatal here.
        }
        _state.value = next
        next
    }

    fun reset() {
        _state.value = ServerState()
    }
}
