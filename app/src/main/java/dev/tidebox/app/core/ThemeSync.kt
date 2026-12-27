package dev.tidebox.app.core

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicInteger

/**
 * The account's theme (capability `appearance_sync`): [SYSTEM], [LIGHT] or
 * [DARK], the same as on the website; [SYSTEM] follows this phone's dark mode.
 * The last known value is cached, so the first frame has the right colours,
 * also offline. While the app is in the foreground the server is read again
 * every [POLL_MS]: a change made on the website or on another phone shows up
 * within seconds. Without the capability (or when not paired) the app follows
 * the phone, as before.
 */
class ThemeSync(
    private val scope: CoroutineScope,
    private val api: ApiProvider,
    private val sessions: SessionManager,
    private val server: ServerRepository,
    private val settings: AppSettings,
) {
    // Read once, blocking: the first frame must already have the right colours.
    private val _mode = MutableStateFlow(
        runCatching { runBlocking(Dispatchers.IO) { normalize(settings.appearance.first()) } }.getOrDefault(SYSTEM),
    )
    val mode: StateFlow<String> = _mode.asStateFlow()

    /** Bumped by every choice made here: a read that started before it must not undo it. */
    private val choices = AtomicInteger()

    /** Saves still in flight: reads are not applied meanwhile. */
    private val saving = AtomicInteger()

    init {
        scope.launch {
            ProcessLifecycleOwner.get().lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(server.state, sessions.session, sessions.revoked) { state, session, revoked ->
                    when {
                        session == null -> false
                        // Revoked, or the server not known yet: keep the cached theme.
                        revoked || !state.loaded || (state.caps == null && !state.legacy) -> null
                        else -> state.has(Feature.APPEARANCE_SYNC)
                    }
                }.distinctUntilChanged().collectLatest { synced ->
                    when (synced) {
                        null -> Unit
                        false -> store(SYSTEM)
                        true -> while (true) {
                            refresh()
                            delay(POLL_MS)
                        }
                    }
                }
            }
        }
    }

    /** Reads the account's theme; network errors keep the current one, quietly. */
    suspend fun refresh() {
        if (sessions.current == null || sessions.revoked.value || !server.has(Feature.APPEARANCE_SYNC)) return
        val before = choices.get()
        val remote = try {
            normalize(apiCall { api.api().appearance() }.appearance)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        if (choices.get() == before && saving.get() == 0) store(remote)
    }

    /**
     * Applies [mode] at once and saves it on the server. When the save fails the
     * choice stays until the next [refresh] brings back the server's value.
     */
    fun set(mode: String) {
        val m = normalize(mode)
        val choice = choices.incrementAndGet()
        saving.incrementAndGet()
        _mode.value = m
        scope.launch {
            try {
                settings.setAppearance(m)
                val saved = apiCall { api.api().setAppearance(buildJsonObject { put("appearance", m) }) }
                if (choices.get() == choice) store(normalize(saved.appearance))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Not saved: the next refresh shows the server's value again.
            } finally {
                saving.decrementAndGet()
            }
        }
    }

    private suspend fun store(mode: String) {
        if (_mode.value == mode) return
        _mode.value = mode
        try {
            settings.setAppearance(mode)
        } catch (_: java.io.IOException) {
            // Only the cache: the theme is right until the app restarts.
        }
    }

    companion object {
        const val SYSTEM = "system"
        const val LIGHT = "light"
        const val DARK = "dark"
        const val POLL_MS = 15_000L

        /** Unknown or missing values mean "follow the phone". */
        fun normalize(value: String?): String = value?.takeIf { it == LIGHT || it == DARK } ?: SYSTEM
    }
}
