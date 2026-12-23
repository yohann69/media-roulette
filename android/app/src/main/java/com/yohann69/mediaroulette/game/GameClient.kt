package com.yohann69.mediaroulette.game

import android.os.SystemClock
import com.yohann69.mediaroulette.crypto.RoomCrypto
import com.yohann69.mediaroulette.media.LibraryItem
import com.yohann69.mediaroulette.media.MediaPrep
import com.yohann69.mediaroulette.media.MediaSync
import com.yohann69.mediaroulette.media.Prepared
import com.yohann69.mediaroulette.net.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add
import okhttp3.OkHttpClient
import java.io.File

/**
 * One phone's side of a game: talks to the server, moves the encrypted media around and keeps
 * [state], which the screens draw. Lives as long as the app; everything runs on the main thread.
 */
class GameClient(
    private val scope: CoroutineScope,
    private val cache: File,
    private val prep: MediaPrep,
    private val serverUrl: String,
    http: OkHttpClient,
) {
    private val _state = MutableStateFlow(GameState())
    val state: StateFlow<GameState> = _state.asStateFlow()

    private class Session(val pin: String, val playerId: String, val resumeToken: String, val uploadToken: String)

    private val api = MediaApi(serverUrl, http)
    private val keys by lazy { RoomCrypto.newKeyPair() }
    private var session: Session? = null
    private var roomKey: ByteArray? = null
    private var prepared: Map<String, Prepared> = emptyMap()
    /** Server filename → our local id, for the media we shared. */
    private val uploads = HashMap<String, String>()
    private var sync: MediaSync? = null
    /** Media announced before we had the key: downloaded as soon as it arrives. */
    private var waitingForKey: List<SyncItem>? = null
    private var prepareJob: Job? = null
    private var uploadJob: Job? = null
    private var roundTimer: Job? = null
    private var holdingShowAgain = false
    private class Waiter(val success: String, val failures: Set<String>, val onSuccess: (JsonElement) -> Unit) {
        val answer = CompletableDeferred<JsonElement?>()
    }

    private val waiters = ArrayList<Waiter>()

    private val socket = SocketIo(serverUrl, http, scope, onConnect = ::onConnect, onEvent = ::onEvent)

    init {
        // Files left over if the app was killed during a game.
        cache.listFiles()?.filter { it.name.startsWith("game_") || it.name == PREPARED || it.name == "upload_tmp" }?.forEach { it.deleteRecursively() }
        scope.launch { socket.connected.collect { up -> _state.update { it.copy(connected = up, connectionFailed = if (up) false else it.connectionFailed) } } }
        scope.launch { socket.failures.collect { n -> if (n >= 3) _state.update { it.copy(connectionFailed = true) } } }
    }

    val inviteUrl: String? get() = session?.let { "$serverUrl/j/${it.pin}" }

    // ── Connection ──────────────────────────────────────────────────────────

    /** App in the foreground: a connection that died while the phone slept can still look open. */
    fun onForeground() {
        if (!socket.connected.value) return socket.connect()
        scope.launch { if (!socket.ping(2000)) socket.reconnect() }
    }

    fun onBackground() = releaseShowAgain()

    fun retryConnection() {
        _state.update { it.copy(connectionFailed = false) }
        socket.reconnect()
    }

    private suspend fun awaitConnection(): Boolean {
        socket.connect()
        return withTimeoutOrNull(6000) { socket.connected.first { it } } != null
    }

    private fun onConnect() {
        val s = session ?: return
        send("resume-session") { put("pin", s.pin); put("playerId", s.playerId); put("resumeToken", s.resumeToken) }
    }

    private fun send(event: String, build: JsonObjectBuilder.() -> Unit = {}) {
        socket.emit(event, buildJsonObject { session?.let { put("pin", it.pin) }; build() })
    }

    /**
     * Sends and waits for the first of the [success] or error events. Null on failure.
     * [onSuccess] runs before the next event is handled: what the server sends right after its
     * answer (the room key, when joining) may depend on it.
     */
    private suspend fun request(
        event: String, success: String, timeoutMs: Long = 5000, failures: Set<String> = setOf("error"),
        onSuccess: (JsonElement) -> Unit = {}, build: JsonObjectBuilder.() -> Unit,
    ): JsonElement? {
        val waiter = Waiter(success, failures, onSuccess)
        waiters += waiter
        try {
            send(event, build)
            return withTimeoutOrNull(timeoutMs) { waiter.answer.await() }
        } finally {
            waiters -= waiter
        }
    }

    // ── Rooms ───────────────────────────────────────────────────────────────

    suspend fun create(name: String, settings: GameSettings): Boolean {
        if (!awaitConnection()) return false
        return request("create-game", "game-created", onSuccess = { enter(read(it), makesKey = true) }) {
            put("hostName", name); put("settings", AppJson.encodeToJsonElement(settings)); put("publicKey", keys.publicBase64)
        } != null
    }

    enum class JoinResult { Ok, NotFound, Offline }

    suspend fun join(pin: String, name: String): JoinResult {
        if (!awaitConnection()) return JoinResult.Offline
        val joined = request("join-game", "joined-game", failures = setOf("join-error", "error"), onSuccess = { enter(read(it), makesKey = false) }) {
            put("pin", pin); put("playerName", name); put("publicKey", keys.publicBase64)
        }
        return if (joined != null) JoinResult.Ok else JoinResult.NotFound
    }

    /** From the podium: starts the rematch (and hosts it) or joins the one already started. */
    suspend fun rematch(): Boolean = request("rematch", "rematch-entered", onSuccess = {
        val joined = read<Joined>(it)
        reset()
        enter(joined, makesKey = joined.created)
    }) { put("publicKey", keys.publicBase64) } != null

    fun leave() {
        send("leave-game")
        reset()
    }

    private fun enter(data: Joined, makesKey: Boolean) {
        session = Session(data.pin, data.playerId, data.resumeToken, data.uploadToken)
        // The host's phone makes the key that encrypts this game. The server never sees it.
        if (makesKey) roomKey = RoomCrypto.newRoomKey()
        _state.update {
            it.copy(phase = if (it.phase == Phase.None) Phase.Lobby else it.phase, room = data.room, myId = data.playerId, hasRoomKey = roomKey != null, lost = null)
        }
    }

    private fun reset(lost: Lost? = null) {
        listOf(prepareJob, uploadJob, roundTimer).forEach { it?.cancel() }
        sync?.stop()
        sync = null
        session?.let { File(cache, "game_${it.pin}").deleteRecursively() }
        clearPrepared()
        session = null
        roomKey = null
        waitingForKey = null
        holdingShowAgain = false
        _state.update { GameState(connected = it.connected, connectionFailed = it.connectionFailed, lost = lost) }
    }

    private fun clearPrepared() {
        prepared = emptyMap()
        uploads.clear()
        File(cache, PREPARED).deleteRecursively()
    }

    fun dismissLost() = _state.update { it.copy(lost = null) }

    fun kick(playerId: String) = send("kick-player") { put("playerId", playerId) }

    fun start(rounds: Int? = null) = send("prepare-game") {
        val settings = _state.value.room?.settings
        if (rounds != null && settings != null) put("updatedSettings", AppJson.encodeToJsonElement(settings.copy(rounds = rounds)))
    }

    // ── Our media ───────────────────────────────────────────────────────────

    /** The player is happy with their selection: prepare it in the background. Nothing is sent yet. */
    fun confirmSelection(items: List<LibraryItem>) {
        val settings = _state.value.room?.settings ?: return
        send("set-player-state") { put("state", "compressing") }
        _state.update { it.copy(preparing = 0f) }
        prepareJob?.cancel()
        prepareJob = scope.launch {
            clearPrepared()
            val named = items.mapIndexed { i, item -> "m$i" to item }
            val ready = prep.prepare(named, File(cache, PREPARED), settings.timer, settings.playVideoWithSound) { p ->
                _state.update { it.copy(preparing = p) }
            }
            prepared = ready
            // Time Machine: the date and hour are the only details about a photo that are ever shared.
            val dated = if (settings.timeMachine) named.toMap().filterValues { (it.year ?: 0) >= 1900 } else emptyMap()
            val pool = ready.map { (id, p) -> PoolItem(id, p.kind.wire, dated[id]?.year, dated[id]?.moment) }
            val ok = pool.isNotEmpty() && request("set-media-pool", "media-pool-set", 15_000) { put("mediaPool", AppJson.encodeToJsonElement(pool)) } != null
            _state.update { it.copy(preparing = null) }
            if (!ok) send("set-player-state") { put("state", "selecting") }
        }
    }

    /** Some of our media was drawn: encrypt and send just those. */
    private fun upload(ids: List<String>) {
        _state.update { it.copy(sync = SyncStage.Preparing, syncProgress = 0f) }
        uploadJob?.cancel()
        uploadJob = scope.launch {
            val key = roomKey
            val token = session?.uploadToken
            val slots = Semaphore(4)
            var completed = 0
            val sent = if (key == null || token == null) emptyList() else coroutineScope {
                ids.map { id ->
                    async {
                        // Asked again after a reconnect: don't send twice what already arrived.
                        val already = uploads.entries.find { it.value == id }?.key
                        val filename = already ?: prepared[id]?.let { p ->
                            runCatching { slots.withPermit { api.upload(p.file, key, token, id) } }
                                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                                .getOrNull()?.also { uploads[it] = id }
                        }
                        completed++
                        _state.update { it.copy(syncProgress = completed / ids.size.toFloat()) }
                        filename?.let { Uploaded(id, it) }
                    }
                }.awaitAll().filterNotNull()
            }
            send("uploads-complete") { put("items", AppJson.encodeToJsonElement(sent)) }
        }
    }

    // ── Everyone's media ────────────────────────────────────────────────────

    private fun download(media: List<SyncItem>) {
        val s = session ?: return
        val key = roomKey ?: run { waitingForKey = media; return }
        waitingForKey = null
        val running = sync?.takeIf { it.pin == s.pin } ?: MediaSync(
            scope, s.pin, media, api, s.uploadToken, key, File(cache, "game_${s.pin}"),
            own = { item -> uploads[item.filename]?.let { prepared[it]?.file } },
            onReady = { index, file ->
                _state.update { it.copy(media = it.media + (index to file)) }
                // The server holds a round until every phone can show it.
                reportReady(listOf(index))
            },
        ).also { sync = it }
        _state.update { st -> st.copy(ownMedia = media.filter { it.filename in uploads }.map { it.index }.toSet()) }
        if (_state.value.phase == Phase.Lobby) _state.update { it.copy(sync = SyncStage.Downloading, syncProgress = 0f) }
        scope.launch {
            running.started.join()
            if (sync !== running) return@launch
            if (_state.value.sync != null) _state.update { it.copy(sync = SyncStage.WaitingForOthers, syncProgress = 1f) }
            send("sync-complete")
        }
    }

    private fun reportReady(indexes: List<Int>) = send("media-ready") { putJsonArray("indexes") { indexes.forEach { add(it) } } }

    // ── Rounds ──────────────────────────────────────────────────────────────

    private fun newRound(data: NewRound) {
        val now = SystemClock.elapsedRealtime()
        val before = _state.value.round
        // Replayed after a reconnect: keep what we answered, and tell the server again.
        val same = before != null && before.number == data.round && before.media.id == data.mediaData.id && _state.value.phase in setOf(Phase.Reveal, Phase.Caption)
        val remaining = data.remainingMs ?: (data.duration * 1000L)
        val round = Round(
            data.round, data.totalRounds, data.mediaData, data.options, data.twist == "slowReveal", data.yearRange, data.dateGuess, now, remaining,
            guess = if (same) before.guess else null, year = if (same) before.year else null,
            takenAt = if (same) before.takenAt else null, confirmed = same && before.confirmed, expired = remaining <= 0 && data.captionEndsInMs == null,
        )
        roundTimer?.cancel()
        _state.update {
            it.copy(
                phase = if (data.captionEndsInMs != null) Phase.Caption else Phase.Reveal,
                round = round, result = null, showingAgain = false, sync = null,
                caption = data.captionEndsInMs?.let { ms -> CaptionPhase(now + ms, mine = if (same) it.caption?.mine else null) },
            )
        }
        sync?.ensure(data.mediaData.index)
        if (same) {
            round.guess?.let(::sendGuess)
            round.year?.let(::sendYear)
            round.takenAt?.let { sendDate(it, round.confirmed) }
        }
        // A photo that never shows must not block the round.
        if (data.captionEndsInMs == null) roundTimer = scope.launch { delay(1500); mediaShown() }
    }

    /** The round's photo or video is on screen: the countdown starts now. */
    fun mediaShown() {
        val r = _state.value.round ?: return
        if (_state.value.phase != Phase.Reveal || r.shownAt != null) return
        val now = SystemClock.elapsedRealtime()
        // The server credits at most this much loading time: beyond it, the countdown is shortened
        // so it never shows time that wouldn't count.
        val uncredited = maxOf(0, now - r.receivedAt - MAX_DISPLAY_CREDIT_MS)
        val left = r.remainingMs - uncredited
        roundTimer?.cancel()
        _state.update { it.copy(round = r.copy(shownAt = now, endsAt = now + maxOf(0, left), expired = left <= 0)) }
        if (left > 0) roundTimer = scope.launch {
            delay(left)
            _state.update { it.copy(round = it.round?.copy(expired = true)) }
        }
    }

    private fun displayDelay(): Long = _state.value.round?.let { (it.shownAt ?: SystemClock.elapsedRealtime()) - it.receivedAt }?.coerceIn(0, 60_000) ?: 0

    private fun sendGuess(playerId: String) = send("submit-guess") { put("targetUser", playerId); put("displayDelayMs", displayDelay()) }
    private fun sendYear(year: Int) = send("submit-guess") { put("year", year); put("displayDelayMs", displayDelay()) }

    private fun sendDate(takenAt: String, final: Boolean) =
        send("submit-guess") { put("takenAt", takenAt); put("final", final); put("displayDelayMs", displayDelay()) }

    /** Time Machine: every turn of the dials counts if time runs out; [final] ends the round once everyone is done. */
    fun guessDate(takenAt: String, final: Boolean) {
        val r = _state.value.round?.takeIf { !it.expired && !it.confirmed } ?: return
        _state.update { it.copy(round = r.copy(takenAt = takenAt, confirmed = final)) }
        sendDate(takenAt, final)
    }

    /** Can be changed until time runs out; the last answer counts. */
    fun guess(playerId: String) {
        val r = _state.value.round?.takeIf { !it.expired } ?: return
        _state.update { it.copy(round = r.copy(guess = playerId)) }
        sendGuess(playerId)
    }

    fun guessYear(year: Int) {
        val r = _state.value.round?.takeIf { !it.expired } ?: return
        _state.update { it.copy(round = r.copy(year = year)) }
        sendYear(year)
    }

    /** Hides our own media: the round is dropped. */
    fun hideMine() { if (_state.value.roundIsMine) send("skip-media") }

    fun continueGame() = send("continue-game")

    fun holdShowAgain() { holdingShowAgain = true; send("show-media-again") }
    fun releaseShowAgain() { if (holdingShowAgain) { holdingShowAgain = false; send("hide-media-again") } }

    suspend fun submitCaption(text: String): Boolean {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty() || request("submit-caption", "caption-received") { put("text", clean) } == null) return false
        _state.update { it.copy(caption = it.caption?.copy(mine = clean)) }
        return true
    }

    fun voteCaption(id: String) {
        _state.update { it.copy(caption = it.caption?.copy(vote = id)) }
        send("vote-caption") { put("captionId", id) }
    }

    // ── Server events ───────────────────────────────────────────────────────

    private inline fun <reified T> read(data: JsonElement): T = AppJson.decodeFromJsonElement(data)

    private fun onEvent(name: String, data: JsonElement, ack: (() -> Unit)?) {
        // Lets the server measure our network delay, for fair answer times.
        if (name == "latency-ping") { ack?.invoke(); return }
        try {
            waiters.filter { !it.answer.isCompleted && (name == it.success || name in it.failures) }.forEach {
                if (name == it.success) it.onSuccess(data)
                it.answer.complete(data.takeIf { _ -> name == it.success })
            }
            handle(name, data)
        } catch (e: IllegalArgumentException) {
            // A malformed event must not take the game down.
            android.util.Log.w("GameClient", "Ignored $name", e)
        }
    }

    private fun handle(name: String, data: JsonElement) {
        when (name) {
            "room-update" -> read<Room>(data).let { room -> if (room.pin == session?.pin) _state.update { it.copy(room = room) } }
            "session-resumed" -> enter(read(data), makesKey = false)
            "resume-failed", "game-abandoned" -> if (session != null) reset(Lost.Disconnected)
            "kicked" -> reset(Lost.RemovedByHost)

            "key-request" -> read<KeyRequest>(data).let { r ->
                val key = roomKey ?: return
                send("share-room-key") { put("to", r.playerId); put("sealed", RoomCrypto.sealRoomKey(key, r.publicKey, keys)) }
            }
            "room-key" -> read<RoomKey>(data).let { r ->
                if (roomKey != null) return
                val sender = _state.value.room?.players?.find { it.id == r.from }?.publicKey
                    ?: return Unit.also { android.util.Log.w("GameClient", "Room key from an unknown player (in a room: ${session != null})") }
                roomKey = runCatching { RoomCrypto.openRoomKey(r.sealed, sender, keys) }
                    .onFailure { android.util.Log.w("GameClient", "Room key can't be opened", it) }.getOrNull() ?: return
                _state.update { it.copy(hasRoomKey = true) }
                waitingForKey?.let(::download)
            }

            "upload-request" -> upload(read<UploadRequest>(data).items)
            "sync-media" -> {
                download(read<SyncMedia>(data).media)
                // Also after a reconnect, when what we reported before may have been lost.
                reportReady(sync?.files?.keys?.toList().orEmpty())
            }
            "all-players-ready" -> _state.update { it.copy(sync = SyncStage.Ready, syncProgress = 1f) }
            "game-started" -> if (_state.value.phase == Phase.Lobby) _state.update { it.copy(phase = Phase.Waiting, sync = null) }

            "new-round" -> newRound(read(data))
            "round-result" -> { roundTimer?.cancel(); _state.update { it.copy(phase = Phase.Results, result = read(data), showingAgain = false) } }
            "round-skipped" -> { roundTimer?.cancel(); _state.update { it.copy(phase = Phase.Skipped, showingAgain = false) } }
            "show-media-again" -> _state.update { it.copy(showingAgain = true) }
            "hide-media-again" -> _state.update { it.copy(showingAgain = false) }

            "caption-vote-start" -> read<CaptionVote>(data).let { v ->
                _state.update { it.copy(phase = Phase.CaptionVote, caption = CaptionPhase(SystemClock.elapsedRealtime() + v.endsInMs, mine = it.caption?.mine, choices = v.captions)) }
            }
            "caption-results" -> read<CaptionResults>(data).let { r ->
                _state.update { it.copy(phase = Phase.CaptionResults, caption = (it.caption ?: CaptionPhase(0)).copy(results = r.results)) }
            }

            "game-finished" -> {
                val end = read<GameFinished>(data)
                roundTimer?.cancel()
                sync?.stop()
                sync = null
                // Nobody's media is needed any more on this phone.
                session?.let { File(cache, "game_${it.pin}").deleteRecursively() }
                clearPrepared()
                _state.update { it.copy(phase = Phase.Podium, finished = end, round = null, result = null, caption = null, media = emptyMap(), ownMedia = emptySet(), showingAgain = false, sync = null) }
            }
            "rematch-available" -> _state.update { it.copy(rematchHost = read<RematchAvailable>(data).hostName) }
        }
    }

    private companion object {
        const val PREPARED = "prepared"
        /** Must match the server's MAX_DISPLAY_DELAY_CREDIT_MS. */
        const val MAX_DISPLAY_CREDIT_MS = 1500L
    }
}
