package com.yohann69.mediaroulette.game

import com.yohann69.mediaroulette.net.*
import java.io.File

/** Where the game is, for this phone. Drives which screen shows. */
enum class Phase { None, Lobby, Waiting, Reveal, Results, Skipped, Caption, CaptionVote, CaptionResults, Podium }

/** What the lobby is busy with once the host pressed start. */
enum class SyncStage { Preparing, Downloading, WaitingForOthers, Ready }

enum class Lost { Disconnected, RemovedByHost }

data class Round(
    val number: Int,
    val total: Int,
    val media: MediaData,
    val options: List<Option>,
    val slowReveal: Boolean,
    val yearRange: YearRange?,
    /** Time Machine round: we guess when, not who. Null from servers that only know years. */
    val dateGuess: DateGuess?,
    /** All times below are SystemClock.elapsedRealtime(). */
    val receivedAt: Long,
    val remainingMs: Long,
    /** Set once the media is visible: the countdown starts there. */
    val shownAt: Long? = null,
    val endsAt: Long? = null,
    val guess: String? = null,
    val year: Int? = null,
    /** Where our dials stand ("2024-06-09T18"), and whether we confirmed. */
    val takenAt: String? = null,
    val confirmed: Boolean = false,
    val expired: Boolean = false,
)

data class CaptionPhase(
    val endsAt: Long,
    val mine: String? = null,
    val choices: List<CaptionChoice> = emptyList(),
    val vote: String? = null,
    val results: List<CaptionResult> = emptyList(),
)

data class GameState(
    val connected: Boolean = false,
    val connectionFailed: Boolean = false,
    val phase: Phase = Phase.None,
    val room: Room? = null,
    val myId: String? = null,
    val hasRoomKey: Boolean = false,
    /** Progress of our own media being prepared, null when idle. */
    val preparing: Float? = null,
    val sync: SyncStage? = null,
    val syncProgress: Float = 0f,
    val media: Map<Int, File> = emptyMap(),
    /** Indexes of the media that is ours. */
    val ownMedia: Set<Int> = emptySet(),
    val round: Round? = null,
    val result: RoundResult? = null,
    /** The owner is holding "show again". */
    val showingAgain: Boolean = false,
    val caption: CaptionPhase? = null,
    val finished: GameFinished? = null,
    val rematchHost: String? = null,
    val lost: Lost? = null,
) {
    val me: RoomPlayer? get() = room?.players?.find { it.id == myId }
    val isHost: Boolean get() = me?.isHost == true
    val roundFile: File? get() = round?.let { media[it.media.index] }
    val roundIsMine: Boolean get() = round?.media?.index in ownMedia
    fun nameOf(id: String?): String? = room?.players?.find { it.id == id }?.name ?: round?.options?.find { it.id == id }?.name
}
