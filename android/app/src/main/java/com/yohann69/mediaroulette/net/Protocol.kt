package com.yohann69.mediaroulette.net

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What the game server sends and accepts (backend/src/protocol.ts and types.ts). */
val AppJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    coerceInputValues = true
}

@Serializable
data class GameSettings(
    val rounds: Int = 10,
    val timer: Int = 5,
    val mode: String = "Photo",
    val playVideoWithSound: Boolean = true,
    val blindMode: Boolean = false,
    val timeMachine: Boolean = false,
    val slowReveal: Boolean = false,
    val captionMode: Boolean = false,
)

@Serializable
data class RoomPlayer(
    val id: String,
    val name: String,
    val isHost: Boolean = false,
    val score: Int = 0,
    val state: String = "selecting",
    val connected: Boolean = true,
    val mediaCount: Int = 0,
    val publicKey: String? = null,
    val hasRoomKey: Boolean = false,
    val seriesWins: Int = 0,
    val seriesScore: Int = 0,
)

@Serializable
data class Room(
    val pin: String,
    val players: List<RoomPlayer> = emptyList(),
    val settings: GameSettings = GameSettings(),
    val gameState: String = "lobby",
    val gamesPlayed: Int = 0,
)

@Serializable
data class Joined(
    val pin: String,
    val room: Room,
    val playerId: String,
    val resumeToken: String,
    val uploadToken: String,
    /** Rematch only: whether we started it (and so host it). */
    val created: Boolean = false,
)

@Serializable data class PoolItem(val id: String, val mediaType: String, val year: Int? = null, val takenAt: String? = null)
@Serializable data class KeyRequest(val playerId: String, val publicKey: String)
@Serializable data class RoomKey(val from: String, val sealed: String)
@Serializable data class UploadRequest(val items: List<String>)
@Serializable data class Uploaded(val id: String, val filename: String)
@Serializable data class UploadResponse(val filename: String)
@Serializable data class SyncItem(val index: Int, val filename: String, val mediaType: String)
@Serializable data class SyncMedia(val media: List<SyncItem>)
@Serializable data class MediaData(val id: String, val index: Int = -1, val mediaType: String)
@Serializable data class Option(val id: String, val name: String)
@Serializable data class YearRange(val min: Int, val max: Int)
/** Time Machine: who took the media, and the years to choose from. */
@Serializable data class DateGuess(val ownerId: String, val minYear: Int, val maxYear: Int)

@Serializable
data class NewRound(
    val round: Int,
    val totalRounds: Int,
    val mediaData: MediaData,
    val duration: Int = 0,
    val remainingMs: Long? = null,
    val options: List<Option> = emptyList(),
    val twist: String? = null,
    val captionEndsInMs: Long? = null,
    val yearRange: YearRange? = null,
    val dateGuess: DateGuess? = null,
)

@Serializable
data class PlayerResult(
    val playerId: String,
    val playerName: String,
    val guessedPlayerId: String? = null,
    val isCorrect: Boolean = false,
    val roundScore: Int = 0,
    val timeTaken: Double? = null,
    val totalScore: Int = 0,
    val tooSlow: Boolean = false,
    val streak: Int = 0,
    val dateGuess: String? = null,
    val yearGuess: Int? = null,
    val yearBonus: Int = 0,
)

@Serializable
data class LeaderboardEntry(val playerId: String, val playerName: String, val totalScore: Int = 0, val roundScore: Int = 0)

@Serializable
data class RoundResult(
    val actualOwnerId: String,
    val actualTakenAt: String? = null,
    val actualYear: Int? = null,
    val results: List<PlayerResult> = emptyList(),
    val leaderboard: List<LeaderboardEntry> = emptyList(),
)

@Serializable data class CaptionChoice(val id: String, val text: String, val mine: Boolean = false)
@Serializable data class CaptionVote(val captions: List<CaptionChoice>, val endsInMs: Long)
@Serializable data class CaptionResult(val authorId: String, val authorName: String, val text: String, val votes: Int = 0, val points: Int = 0)
@Serializable data class CaptionResults(val results: List<CaptionResult> = emptyList())

@Serializable
data class GameStats(
    val longestStreak: Streak = Streak(),
    val fastestAnswer: Fastest = Fastest(),
    val averageTime: Double? = null,
    val worstPlayer: Worst = Worst(),
    val hardestRound: Hardest = Hardest(),
    val masterOfDisguise: Disguise = Disguise(),
    val bestCaption: BestCaption? = null,
    val closestDate: ClosestDate? = null,
) {
    @Serializable data class ClosestDate(val playerName: String, val daysOff: Int)
    @Serializable data class Streak(val playerName: String? = null, val streak: Int = 0)
    @Serializable data class Fastest(val playerName: String? = null, val time: Double? = null)
    @Serializable data class Worst(val playerName: String? = null, val correctAnswers: Int? = null, val totalRounds: Int? = null)
    @Serializable data class Hardest(val round: Int? = null, val correctCount: Int? = null)
    @Serializable data class Disguise(val playerName: String? = null, val fooled: Int = 0)
    @Serializable data class BestCaption(val playerName: String, val text: String, val votes: Int = 0)
}

@Serializable data class GameFinished(val leaderboard: List<LeaderboardEntry> = emptyList(), val stats: GameStats? = null)
@Serializable data class RematchAvailable(val hostName: String)
