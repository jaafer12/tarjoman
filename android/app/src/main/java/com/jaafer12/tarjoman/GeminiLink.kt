package com.jaafer12.tarjoman

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/**
 * Whether Gemini answers from this phone right now. Checked when the app opens and whenever the network
 * changes (turning a VPN on or off changes it), and kept up to date by every real request.
 *
 * In Iran without a VPN every Gemini request waited out its own timeout: 8-10 s for each sentence and each
 * Persian voice. Once the check knows Gemini does not answer, the app goes straight to what works.
 */
object GeminiLink {
    enum class State { NO_KEY, UNKNOWN, OK, BLOCKED, LOCATION, BAD_KEY, OFFLINE }

    private val _state = MutableStateFlow(State.UNKNOWN)
    val state: StateFlow<State> = _state
    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking

    /** Worth sending a request: Gemini is not known to fail on this network. */
    val usable: Boolean get() = _state.value == State.OK || _state.value == State.UNKNOWN

    /** Called (on any thread) when the state changes, with the old and the new state. */
    @Volatile var onChange: ((State, State) -> Unit)? = null

    const val HOST = "generativelanguage.googleapis.com"

    /** Debug builds only: a "gemini_block" file in the cache makes every Gemini request stall, like Iran without a VPN. */
    @Volatile var testBlocked = false
        private set
    val host: String get() = if (testBlocked) "10.255.255.1" else HOST

    @Volatile private var app: Context? = null
    @Volatile private var key: () -> String? = { null }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    /** The network the last check ran on: the system also reports the network it is already on. */
    @Volatile private var checkedNet: String? = null

    fun start(ctx: Context, key: () -> String?) {
        this.key = key
        if (app == null) {
            app = ctx.applicationContext
            runCatching {
                ctx.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                    // a moment for the new network (or VPN) to settle before asking it
                    override fun onAvailable(network: Network) { if (network.toString() != checkedNet) check(delayMs = 1500) }
                    override fun onLost(network: Network) = check(delayMs = 1500)
                })
            }
        }
        check()
    }

    /** The key was added, changed or removed: forget what the old key got. */
    fun keyChanged() {
        set(if (key() == null) State.NO_KEY else State.UNKNOWN)
        check()
    }

    /**
     * Bumped by every new check. A dropped check may still be waiting on the old network (a blocked
     * connection cannot be interrupted): its late answer must not overwrite the newer one.
     */
    @Volatile private var round = 0

    /** Checks again, dropping a check already running. [delayMs] lets a new network settle first. */
    fun check(delayMs: Long = 0) {
        val ctx = app ?: return
        synchronized(this) {
            job?.cancel()
            val my = ++round
            job = scope.launch {
                delay(delayMs)
                _checking.value = true
                val s = probe(ctx)
                if (my == round) { set(s); _checking.value = false }
            }
        }
    }

    /** Checks again unless a check is already running. */
    fun recheck() { if (job?.isActive != true) check() }

    /** Checks now and returns the result (the user tapped the indicator). */
    suspend fun checkNow(): State {
        val ctx = app ?: return _state.value
        val my = synchronized(this) { job?.cancel(); ++round }
        _checking.value = true
        val s = withContext(Dispatchers.IO) { probe(ctx) }
        if (my == round) { set(s); _checking.value = false }
        return _state.value
    }

    /** A real request answered: Gemini works on this network. */
    fun worked() { Telemetry.count("gemini_ok"); if (key() != null) set(State.OK) }

    /** A real request failed. A refusal of the location is final; anything else is checked before believing it. */
    fun failed(e: Throwable) {
        Telemetry.geminiFailed(e)
        when {
            e is GeminiVoice.LocationException -> set(State.LOCATION)
            // a slow answer is not a blocked network, and a model can refuse a key the others accept
            e is GeminiVoice.KeyException || e.isNoConnection() -> recheck()
        }
    }

    /** The error to report when Gemini is skipped because of what the check found. */
    fun error(): IOException = when (_state.value) {
        State.LOCATION -> GeminiVoice.LocationException()
        State.BAD_KEY -> GeminiVoice.KeyException()
        else -> IOException("unreachable")
    }

    private fun set(s: State) {
        val old = _state.value
        if (old == s) return
        _state.value = s
        onChange?.invoke(old, s)
    }

    private fun probe(ctx: Context): State {
        checkedNet = ctx.networkKey()
        testBlocked = BuildConfig.DEBUG && File(ctx.cacheDir, "gemini_block").isFile
        val k = key() ?: return State.NO_KEY
        if (!ctx.isOnline()) return State.OFFLINE
        // Counting tokens generates nothing, so it uses no generation quota, and the server refuses
        // a wrong key or Iran's location for it just as for a real request.
        val c = URI("https://$host/v1beta/models/${GeminiSmart.PROBE_MODEL}:countTokens").toURL().openConnection() as HttpURLConnection
        return try {
            c.requestMethod = "POST"
            c.connectTimeout = 6000
            c.readTimeout = 6000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("x-goog-api-key", k)
            c.outputStream.use { it.write("{\"contents\":[{\"parts\":[{\"text\":\"سلام\"}]}]}".toByteArray()) }
            if (c.responseCode in 200..299) State.OK
            else when (GeminiVoice.failure(c)) {
                is GeminiVoice.LocationException -> State.LOCATION
                is GeminiVoice.KeyException -> State.BAD_KEY
                else -> State.OK // it answered, so the network reaches Gemini
            }
        } catch (e: Exception) {
            if (ctx.isOnline()) State.BLOCKED else State.OFFLINE
        } finally {
            c.disconnect()
        }
    }
}
