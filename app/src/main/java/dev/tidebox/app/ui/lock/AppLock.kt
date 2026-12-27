package dev.tidebox.app.ui.lock

import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Surface
import androidx.compose.ui.input.pointer.pointerInput
import dev.tidebox.app.BuildConfig
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.tidebox.app.AppGraph
import dev.tidebox.app.R
import dev.tidebox.app.ui.common.LoadingBox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Process-wide lock state. The app starts locked (cold start, also when the
 * process was started by the DocumentsProvider); it locks again
 * [RELOCK_AFTER_MS] after going to the background, even while no screen is
 * shown, so the Files app integration is locked too. Every change notifies the
 * provider's roots URI so the system Files app refreshes.
 */
object AppLock {
    const val RELOCK_AFTER_MS = 30_000L
    const val AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    val locked = MutableStateFlow(true)

    /** When our own prompt was shown (0 = none): the credential screen sends us to the background. */
    @Volatile private var authenticatingSince = 0L

    /**
     * True while our own prompt is on screen. A prompt that never answered
     * (the library can drop a request silently) stops counting after
     * [PROMPT_STALE_MS], so it can neither block the relock nor the next prompt.
     */
    val authenticating: Boolean
        get() = authenticatingSince != 0L && System.currentTimeMillis() - authenticatingSince < PROMPT_STALE_MS

    /**
     * The lock screen opened the prompt by itself in this lock episode. Reset
     * when the app locks or goes to the background, so cancelling the prompt
     * leaves the "Unlock" button instead of reopening the prompt in a loop.
     */
    @Volatile var autoPrompted = false

    private const val PROMPT_STALE_MS = 120_000L

    private var appContext: Context? = null
    private val handler = Handler(Looper.getMainLooper())
    private val relock = Runnable { if (!authenticating) setLocked(true) }

    /** Called once from Application.onCreate: watches the process going to the background. */
    fun install(context: Context) {
        appContext = context.applicationContext
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> onBackground()
                    Lifecycle.Event.ON_START -> onForeground()
                    else -> Unit
                }
            },
        )
    }

    internal fun onBackground() {
        handler.removeCallbacks(relock)
        if (!authenticating) {
            autoPrompted = false
            handler.postDelayed(relock, RELOCK_AFTER_MS)
        }
    }

    internal fun onForeground() {
        handler.removeCallbacks(relock)
    }

    fun unlock() {
        handler.removeCallbacks(relock)
        setLocked(false)
    }

    private fun setLocked(value: Boolean) {
        if (locked.value == value) return
        if (value) autoPrompted = false
        locked.value = value
        val ctx = appContext ?: return
        runCatching {
            ctx.contentResolver.notifyChange(
                DocumentsContract.buildRootsUri(BuildConfig.APPLICATION_ID + ".documents"),
                null,
            )
        }
    }

    /** BiometricManager status for biometrics-or-screen-lock. */
    fun status(context: Context): Int = BiometricManager.from(context).canAuthenticate(AUTHENTICATORS)

    fun isAvailable(context: Context): Boolean = status(context) == BiometricManager.BIOMETRIC_SUCCESS

    /**
     * Shows the system prompt (fingerprint/face or the screen lock PIN/pattern).
     * [onResult] gets true on success, false when cancelled or failed for good
     * (always on the main thread). Only call it while [activity] is resumed:
     * otherwise the library drops the request without any answer.
     */
    fun authenticate(activity: FragmentActivity, title: String, subtitle: String?, onResult: (Boolean) -> Unit) {
        if (!isAvailable(activity) || activity.isFinishing || activity.supportFragmentManager.isStateSaved) {
            onResult(false)
            return
        }
        authenticatingSince = System.currentTimeMillis()
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    authenticatingSince = 0L
                    onResult(true)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    authenticatingSince = 0L
                    onResult(false)
                }
                // onAuthenticationFailed (a finger not recognised) keeps the prompt open: nothing to do.
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .apply { if (subtitle != null) setSubtitle(subtitle) }
            .setAllowedAuthenticators(AUTHENTICATORS)
            .setConfirmationRequired(false)
            .build()
        try {
            prompt.authenticate(info)
        } catch (_: Exception) {
            authenticatingSince = 0L
            onResult(false)
        }
    }
}

/** The hosting FragmentActivity of a Compose context. */
fun Context.findFragmentActivity(): FragmentActivity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is FragmentActivity) return c
        c = c.baseContext
    }
    return null
}

/**
 * Shows [content] only after biometric / device-credential unlock when the app
 * lock is on. The content stays composed under an opaque lock screen, so the
 * navigation state and pending picker results survive a relock.
 */
@Composable
fun AppLockGate(graph: AppGraph, content: @Composable () -> Unit) {
    val enabled by remember { graph.settings.appLock.map<Boolean, Boolean?> { it } }.collectAsState(initial = null)
    val locked by AppLock.locked.collectAsState()
    Box(Modifier.fillMaxSize()) {
        content()
        when {
            enabled == null -> Blocker { LoadingBox() } // preference not read yet: never flash the content
            enabled == true && locked -> Blocker { LockScreen(graph) }
        }
    }
}

/**
 * Opaque full-screen layer over the app: Back leaves the app, touches stop
 * here. Being the topmost sibling with a pointer input (the non-clickable
 * [Surface] has one), it keeps every touch from the screens below without
 * consuming anything itself: consuming the events here, after the buttons
 * had seen them, cancelled their taps as soon as the finger moved a pixel,
 * so the "Unlock" button did not work.
 */
@Composable
private fun Blocker(inner: @Composable () -> Unit) {
    val context = LocalContext.current
    BackHandler { context.findFragmentActivity()?.moveTaskToBack(true) }
    Surface(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent() }
        },
        color = MaterialTheme.colorScheme.background,
    ) { inner() }
}

@Composable
private fun LockScreen(graph: AppGraph) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activity = remember(context) { context.findFragmentActivity() }
    val available = remember { AppLock.isAvailable(context) }
    var failed by remember { mutableStateOf(false) }
    val title = stringResource(R.string.lock_prompt_title)
    val subtitle = stringResource(R.string.lock_prompt_subtitle)
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    fun prompt() {
        val act = activity ?: return
        // Not resumed (the prompt would be dropped without an answer): the ON_RESUME below retries.
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        AppLock.authenticate(act, title, subtitle) { ok ->
            if (ok) AppLock.unlock() else failed = true
        }
    }

    // Open the prompt by itself once per lock episode, when the screen is really in front:
    // at the first composition if already resumed, else at the next resume. A cancelled
    // prompt is not reopened (that would loop): the button stays.
    fun autoPrompt() {
        if (!available || AppLock.autoPrompted || AppLock.authenticating) return
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        AppLock.autoPrompted = true
        prompt()
    }
    LaunchedEffect(Unit) { autoPrompt() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { autoPrompt() }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.lock_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        if (available) {
            if (failed) Text(stringResource(R.string.lock_failed), textAlign = TextAlign.Center)
            // The user asked: always open the prompt, whatever a previous one left behind.
            Button(onClick = { failed = false; prompt() }) { Text(stringResource(R.string.lock_unlock)) }
        } else {
            // Nothing enrolled (screen lock removed meanwhile): do not lock the owner out.
            Text(stringResource(R.string.lock_unavailable), textAlign = TextAlign.Center)
            Button(onClick = { AppLock.unlock() }) { Text(stringResource(R.string.lock_continue)) }
            OutlinedButton(onClick = {
                scope.launch {
                    graph.settings.setAppLock(false)
                    AppLock.unlock()
                }
            }) { Text(stringResource(R.string.lock_turn_off)) }
        }
    }
}
