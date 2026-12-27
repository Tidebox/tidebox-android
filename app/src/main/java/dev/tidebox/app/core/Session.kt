package dev.tidebox.app.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What the app knows about the paired server and this device. */
@Serializable
data class Session(
    /** Server base URL without trailing slash, e.g. `https://cloud.example.com`. */
    val baseUrl: String,
    val token: String,
    val deviceId: String,
    val deviceName: String,
    val userName: String = "",
    val userEmail: String = "",
    val webdavUrl: String? = null,
    val webdavUsername: String? = null,
    val webdavPassword: String? = null,
    /** `server.uploads.device_token` of GET me: the upload protocol takes the device token. */
    val uploadsWithToken: Boolean = false,
    val serverName: String? = null,
) {
    /** Absolute URL of a path the server returned (`/api/v1/...`), or the URL itself when absolute. */
    fun absolute(pathOrUrl: String): String =
        if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) pathOrUrl
        else baseUrl.trimEnd('/') + (if (pathOrUrl.startsWith("/")) pathOrUrl else "/$pathOrUrl")

    /**
     * Whether [url] points at this server (the token is only ever sent there).
     * Compared as parsed URLs: OkHttp lower-cases hosts and drops default ports.
     */
    fun isOwnUrl(url: String): Boolean {
        val base = baseUrl.toHttpUrlOrNull() ?: return false
        val other = url.toHttpUrlOrNull() ?: return false
        if (base.scheme != other.scheme || base.host != other.host || base.port != other.port) return false
        val basePath = base.encodedPath.trimEnd('/')
        return basePath.isEmpty() || other.encodedPath == basePath || other.encodedPath.startsWith("$basePath/")
    }

    companion object {
        /** Canonical form of a server base URL: lower-case host, no default port, no trailing slash. */
        fun canonicalBaseUrl(url: String): String =
            (url.trim().toHttpUrlOrNull()?.toString() ?: url.trim()).trimEnd('/')
    }
}

/**
 * Holds the current [Session], persisted encrypted in [SecureStore]. Readable
 * synchronously (OkHttp interceptor, DocumentsProvider) and observable.
 */
class SessionManager(private val store: SecureStore) {
    private val _session = MutableStateFlow(load())
    val session: StateFlow<Session?> = _session.asStateFlow()

    /** Set when the server answered `device_revoked` / `unauthenticated` to our token. */
    private val _revoked = MutableStateFlow(store.get(KEY_REVOKED) == "1")
    val revoked: StateFlow<Boolean> = _revoked.asStateFlow()

    /**
     * The server answered `403 account_disabled`: an admin disabled the account.
     * Temporary: the token, the pairing and every local copy are kept; background
     * work waits, and the flag goes as soon as an authenticated call succeeds.
     * Not persisted: the first call after a restart finds out again.
     */
    private val _accountDisabled = MutableStateFlow(false)
    val accountDisabled: StateFlow<Boolean> = _accountDisabled.asStateFlow()

    fun setAccountDisabled(disabled: Boolean) {
        if (_accountDisabled.value != disabled) _accountDisabled.value = disabled
    }

    val current: Session? get() = _session.value
    val isPaired: Boolean get() = _session.value != null

    fun save(session: Session) {
        @Suppress("NAME_SHADOWING")
        val session = session.copy(baseUrl = Session.canonicalBaseUrl(session.baseUrl))
        store.put(KEY_SESSION, AppJson.encodeToString(Session.serializer(), session))
        store.put(KEY_REVOKED, null)
        _revoked.value = false
        _session.value = session
    }

    fun update(transform: (Session) -> Session) {
        val s = _session.value ?: return
        save(transform(s))
    }

    fun markRevoked() {
        if (_session.value == null) return
        store.put(KEY_REVOKED, "1")
        _revoked.value = true
    }

    fun clear() {
        store.clear()
        _revoked.value = false
        _accountDisabled.value = false
        _session.value = null
    }

    private fun load(): Session? = store.get(KEY_SESSION)?.let {
        runCatching { AppJson.decodeFromString(Session.serializer(), it) }.getOrNull()
    }

    private companion object {
        const val KEY_SESSION = "session"
        const val KEY_REVOKED = "revoked"
    }
}
