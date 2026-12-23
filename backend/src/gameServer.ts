import type { Server, Socket } from "socket.io";
import { schemas, type ClientEvent, type Payload } from "./protocol.js";
import { RoomRegistry, type PlayerContext } from "./rooms.js";
import {
  isDateRound,
  answerTime,
  buildDeck,
  calculateGameStats,
  CAPTION_VOTE_POINTS,
  leaderboard,
  ROUND_GRACE_MS,
  scoreRound,
  twistFor,
} from "./game.js";
import { KeyedRateLimiter, TokenBucket } from "./rateLimit.js";
import { ABUSE_LIMITS, clientIp as ipFromHeaders, ConnectionLimiter } from "./security.js";
import * as mediaStore from "./mediaStore.js";
// Debug-only helper (JavaScript): a no-op unless Drive credentials are configured.
import { enqueueBackup } from "./driveBackup.js";
import type { CaptionState, Player, Room } from "./types.js";
import crypto from "node:crypto";
import path from "node:path";

export interface GameServerOptions {
  /** How long a disconnected player keeps their seat. */
  reconnectGraceMs?: number;
  /** Rooms with no activity for this long are closed. */
  inactivityTimeoutMs?: number;
  /** How often player latency is measured. */
  latencyIntervalMs?: number;
  /** Pause between "game-started" and the first round, so every phone is on the game screen. */
  firstRoundDelayMs?: number;
  /** How long owners have to upload the media chosen for the game. */
  collectTimeoutMs?: number;
  /** While collecting, a player who shows no progress for this long is no longer waited for. */
  uploadStallMs?: number;
  /** How long the game waits for every phone to download the first rounds. */
  syncTimeoutMs?: number;
  /** How long a round may be held for phones still downloading its media. */
  roundMediaWaitMs?: number;
  /** Pause after a skipped round before the next media shows. */
  skipPauseMs?: number;
  /** Media older than this is deleted from disk, whatever the game state (backstop). */
  mediaMaxAgeMs?: number;
  /** Caption mode: time to write a caption, then to vote for the best one. */
  captionWriteMs?: number;
  captionVoteMs?: number;
}

/** "Show again" can't stay on screen longer than this, even if the release is lost. */
const SHOW_AGAIN_MAX_MS = 15_000;

/** A guess must arrive within the round duration, plus this tolerance. */
const LATE_GUESS_TOLERANCE_MS = 250;

/**
 * Server-authoritative game flow: the server decides when rounds start and end,
 * measures answer times itself, and never reveals who owns a media item before
 * the round result.
 */
export class GameServer {
  readonly registry = new RoomRegistry();
  private roundTimers = new Map<string, NodeJS.Timeout>();
  private disconnectTimers = new Map<string, NodeJS.Timeout>();
  private showAgainTimers = new Map<string, NodeJS.Timeout>();
  private intervals: NodeJS.Timeout[] = [];
  // Phones at a party share one IP (same Wi-Fi): room for a full room joining at once.
  private joinLimiter = new KeyedRateLimiter(30, 20 / 60); // 30 at once, then 20 join attempts per minute per IP
  private createLimiter = new KeyedRateLimiter(5, 5 / 60); // 5 games per minute per IP
  private readonly graceMs: number;
  private readonly firstRoundDelayMs: number;
  private readonly collectTimeoutMs: number;
  private readonly uploadStallMs: number;
  private readonly syncTimeoutMs: number;
  private readonly roundMediaWaitMs: number;
  private readonly skipPauseMs: number;
  private readonly captionWriteMs: number;
  private readonly captionVoteMs: number;

  constructor(
    private io: Server,
    options: GameServerOptions = {}
  ) {
    this.graceMs = options.reconnectGraceMs ?? 60_000;
    this.firstRoundDelayMs = options.firstRoundDelayMs ?? 2000;
    this.collectTimeoutMs = options.collectTimeoutMs ?? 30_000;
    this.uploadStallMs = options.uploadStallMs ?? 8000;
    this.syncTimeoutMs = options.syncTimeoutMs ?? 12_000;
    this.roundMediaWaitMs = options.roundMediaWaitMs ?? 6000;
    this.skipPauseMs = options.skipPauseMs ?? 1500;
    this.captionWriteMs = options.captionWriteMs ?? 40_000;
    this.captionVoteMs = options.captionVoteMs ?? 20_000;
    const mediaMaxAge = options.mediaMaxAgeMs ?? 3 * 60 * 60_000;
    const inactivity = options.inactivityTimeoutMs ?? 15 * 60_000;

    // Caps open connections per IP and in total: WebSockets can stay open
    // indefinitely, so this is what stops one client from exhausting the server.
    const connections = new ConnectionLimiter();
    io.use((socket, next) => {
      const ip = clientIp(socket);
      if (!connections.tryAdd(ip)) {
        next(new Error("Too many connections"));
        return;
      }
      socket.once("disconnect", () => connections.remove(ip));
      next();
    });
    io.on("connection", (socket) => this.onConnection(socket));

    this.intervals.push(
      setInterval(() => this.measureLatency(), options.latencyIntervalMs ?? 5000),
      setInterval(() => this.closeInactiveRooms(inactivity), 60_000),
      setInterval(() => mediaStore.sweepOlderThan(mediaMaxAge), 10 * 60_000),
      setInterval(() => {
        this.joinLimiter.prune(10 * 60_000);
        this.createLimiter.prune(10 * 60_000);
      }, 10 * 60_000)
    );
  }

  close() {
    this.intervals.forEach(clearInterval);
    this.roundTimers.forEach(clearTimeout);
    this.disconnectTimers.forEach(clearTimeout);
    this.showAgainTimers.forEach(clearTimeout);
  }

  // ── Connection & dispatch ────────────────────────────────────────────────

  private onConnection(socket: Socket) {
    const bucket = new TokenBucket(30, 15); // per-socket event budget
    const ip = clientIp(socket);

    const on = <E extends ClientEvent>(event: E, handler: (data: Payload<E>, ctx: PlayerContext | null) => void) => {
      socket.on(event as string, (raw: unknown) => {
        if (!bucket.take()) return;
        const parsed = schemas[event].safeParse(raw);
        if (!parsed.success) return;
        try {
          handler(parsed.data as Payload<E>, this.registry.getContext(socket.id));
        } catch (error) {
          console.error(`Error handling ${event}:`, error);
          socket.emit("error", { message: `Failed to handle ${event}` });
        }
      });
    };

    /** Like `on`, but only for players of the room named in the payload. */
    const onMember = <E extends ClientEvent>(event: E, handler: (data: Payload<E>, ctx: PlayerContext) => void) => {
      on(event, (data, ctx) => {
        const pin = (data as { pin?: string } | undefined)?.pin;
        if (!ctx || (pin !== undefined && ctx.room.pin !== pin)) return;
        ctx.room.lastActivityTime = Date.now();
        handler(data, ctx);
      });
    };

    on("create-game", (data, ctx) => {
      if (!this.createLimiter.take(ip)) {
        socket.emit("error", { message: "Too many games created, try again in a minute" });
        return;
      }
      if (this.registry.rooms.size >= ABUSE_LIMITS.maxRooms) {
        socket.emit("error", { message: "The server is busy, try again in a few minutes" });
        return;
      }
      if (ctx) this.leave(ctx); // one room per socket
      const { room, player } = this.registry.createRoom(socket.id, data.hostName, data.settings ?? {}, data.publicKey);
      socket.join(room.pin);
      socket.emit("game-created", {
        pin: room.pin,
        room: this.registry.publicRoom(room),
        playerId: player.id,
        resumeToken: player.resumeToken,
        uploadToken: player.uploadToken,
      });
    });

    on("join-game", (data, ctx) => {
      if (!this.joinLimiter.take(ip)) {
        socket.emit("join-error", { message: "Too many attempts, try again in a minute" });
        return;
      }
      if (ctx && ctx.room.pin !== data.pin) this.leave(ctx);
      const result = this.registry.joinRoom(data.pin, socket.id, data.playerName, data.publicKey);
      if ("error" in result) {
        socket.emit("join-error", { message: result.error });
        return;
      }
      const { room, player } = result;
      socket.join(room.pin);
      socket.emit("joined-game", {
        pin: room.pin,
        room: this.registry.publicRoom(room),
        playerId: player.id,
        resumeToken: player.resumeToken,
        uploadToken: player.uploadToken,
      });
      socket.to(room.pin).emit("player-joined", {
        player: { id: player.id, name: player.name, isHost: false },
        players: this.registry.publicRoom(room).players,
      });
      this.broadcastRoom(room);
      this.requestRoomKeyFor(room, player);
    });

    on("resume-session", (data) => this.resume(socket, data));

    on("leave-game", (_data, ctx) => {
      if (ctx) this.leave(ctx);
    });

    onMember("set-player-state", (data, { room, player }) => {
      player.state = data.state;
      this.broadcastRoom(room);
    });

    onMember("set-media-pool", (data, ctx) => this.setMediaPool(socket, data, ctx));

    onMember("uploads-complete", (data, ctx) => this.uploadsComplete(data, ctx));

    onMember("share-room-key", (data, { room, player }) => {
      const recipient = room.players.find((p) => p.id === data.to);
      if (!player.hasRoomKey || !recipient || recipient.hasRoomKey) return;
      // The sealed key is opaque to the server: it's encrypted for the recipient only.
      recipient.roomKeyShare = { from: player.id, sealed: data.sealed };
      recipient.hasRoomKey = true;
      this.sendRoomKey(recipient);
      this.broadcastRoom(room);
    });

    onMember("prepare-game", (data, { room, player }) => {
      if (!player.isHost || room.gameState !== "lobby") return;
      if (data.updatedSettings) Object.assign(room.settings, stripUndefined(data.updatedSettings));
      this.prepareGame(room);
    });

    onMember("sync-complete", (_data, { room, player }) => {
      if (room.gameState !== "syncing") return;
      room.readyPlayers.add(player.id);
      this.io.to(room.pin).emit("player-ready", {
        playerId: player.id,
        readyCount: room.readyPlayers.size,
        totalPlayers: room.players.length,
      });
      this.broadcastRoom(room);
      this.startIfEveryoneSynced(room);
    });

    onMember("media-ready", (data, { room, player }) => {
      player.reportsMedia = true;
      data.indexes.forEach((index) => player.mediaReady.add(index));
      this.resumeHeldRound(room);
    });

    // The game now starts automatically once every player has the media.
    // Kept so older clients that still send it don't error.
    onMember("start-game", (_data, { room }) => this.startIfEveryoneSynced(room));

    onMember("submit-guess", (data, ctx) => this.submitGuess(socket, data, ctx));

    onMember("continue-game", (_data, { room, player }) => {
      if (room.gameState !== "playing" || !room.currentMedia) return;
      if (room.phase !== "results" && room.phase !== "captionResults") return;
      // The owner moves the game on (in caption mode the host does, so the owner
      // stays anonymous). If they left or are offline, anyone can.
      const leader =
        room.phase === "captionResults"
          ? room.players.find((p) => p.isHost)
          : room.players.find((p) => p.id === room.currentMedia!.ownerId);
      if (leader && leader.connected && leader.id !== player.id) {
        socket.emit("error", { message: "Only the media owner can continue" });
        return;
      }
      this.nextRound(room);
    });

    onMember("submit-caption", (data, { room, player }) => {
      const extra = room.caption;
      if (room.phase !== "caption" || !extra) return;
      const existing = extra.captions.find((c) => c.authorId === player.id);
      if (existing) existing.text = data.text;
      else extra.captions.push({ id: crypto.randomBytes(4).toString("hex"), authorId: player.id, text: data.text });
      socket.emit("caption-received", { success: true });
      if (room.players.every((p) => extra.captions.some((c) => c.authorId === p.id))) this.startCaptionVote(room);
    });

    onMember("vote-caption", (data, { room, player }) => {
      const extra = room.caption;
      if (room.phase !== "captionVote" || !extra) return;
      const caption = extra.captions.find((c) => c.id === data.captionId);
      if (!caption || caption.authorId === player.id) return;
      extra.votes.set(player.id, caption.id);
      socket.emit("caption-vote-received", { success: true });
      this.finishCaptionIfEveryoneVoted(room);
    });

    onMember("skip-media", (_data, { room, player }) => {
      // In caption mode the owner can still hide it while captions are being written.
      const hideable = room.phase === "round" || room.phase === "caption";
      if (room.gameState !== "playing" || !hideable || room.currentMedia?.ownerId !== player.id) return;
      this.skipRound(room);
    });

    // "Show again": only while the owner holds the button. Hidden as soon as they
    // release it, and in any case if they disconnect, the game moves on, or after
    // SHOW_AGAIN_MAX_MS (so a lost "release" can never leave it stuck on everyone's screen).
    onMember("show-media-again", (_data, { room, player }) => {
      if (room.phase === "results" && room.currentMedia?.ownerId === player.id) {
        this.io.to(room.pin).emit("show-media-again", { mediaId: room.currentMedia.index });
        clearTimeout(this.showAgainTimers.get(room.pin));
        this.showAgainTimers.set(
          room.pin,
          setTimeout(() => this.hideMediaAgain(room), SHOW_AGAIN_MAX_MS)
        );
      }
    });

    onMember("hide-media-again", (_data, { room, player }) => {
      if (room.currentMedia?.ownerId === player.id) this.hideMediaAgain(room);
    });

    // Rematch: each player decides. The first one to ask creates a new room and
    // hosts it; the others can join it from the podium (or not).
    onMember("rematch", (data, ctx) => this.rematch(socket, data, ctx));

    onMember("kick-player", (data, { room, player }) => {
      if (!player.isHost || data.playerId === player.id) return;
      if (room.gameState !== "lobby" && room.gameState !== "finished") return;
      const target = room.players.find((p) => p.id === data.playerId);
      if (!target) return;
      if (target.socketId) {
        this.io.to(target.socketId).emit("kicked", { pin: room.pin });
        this.io.sockets.sockets.get(target.socketId)?.leave(room.pin);
      }
      this.removePlayer(room, target.id);
    });

    // Lets the app check its connection is still alive (e.g. when it returns to the foreground).
    socket.on("client-ping", (ack: unknown) => {
      if (typeof ack === "function") ack();
    });

    socket.on("disconnect", () => this.onDisconnect(socket.id));
  }

  // ── Lobby ────────────────────────────────────────────────────────────────

  private setMediaPool(socket: Socket, data: Payload<"set-media-pool">, { room, player }: PlayerContext) {
    if (room.gameState !== "lobby") {
      socket.emit("error", { message: "The game has already started" });
      return;
    }

    // Only ids and types: the media stays on the phone until it's chosen for the game.
    // The date is only kept for Time Machine games, and never sent to other players before the reveal.
    const keepDate = room.settings.timeMachine;
    player.mediaPool = data.mediaPool.map((item) => ({
      id: item.id,
      mediaType: item.mediaType,
      ...(keepDate && item.takenAt !== undefined ? { takenAt: item.takenAt } : {}),
      ...(keepDate && item.year !== undefined ? { year: item.year } : {}),
    }));
    player.state = "ready";
    this.broadcastRoom(room);
    socket.emit("media-pool-set", { success: true, accepted: player.mediaPool.length });
  }

  // ── Room key ─────────────────────────────────────────────────────────────

  /** Asks the players who hold the room key to seal it for `player`. */
  private requestRoomKeyFor(room: Room, player: Room["players"][number]) {
    if (player.hasRoomKey || !player.publicKey) return;
    for (const holder of room.players) {
      if (holder.hasRoomKey && holder.socketId) {
        this.io.to(holder.socketId).emit("key-request", { playerId: player.id, publicKey: player.publicKey });
      }
    }
  }

  private sendRoomKey(player: Room["players"][number]) {
    if (player.socketId && player.roomKeyShare) {
      this.io.to(player.socketId).emit("room-key", player.roomKeyShare);
    }
  }

  /**
   * Picks the game's media first, then asks each owner to upload only their
   * chosen items. Everything else a player selected never leaves their phone.
   */
  private prepareGame(room: Room) {
    const deck = buildDeck(room.players);
    if (deck.length === 0) {
      this.io.to(room.pin).emit("error", { message: "No media available to start the game" });
      return;
    }
    room.deck = deck.slice(0, room.settings.rounds);
    room.totalRounds = room.deck.length;
    room.gameState = "syncing";
    room.syncStage = "collecting";
    room.readyPlayers.clear();

    room.waitingForMedia = false;

    for (const player of room.players) {
      player.uploadsDone = !room.deck.some((m) => m.ownerId === player.id);
      player.uploadActivityAt = Date.now();
      player.mediaReady.clear();
      this.requestUploads(room, player);
    }
    this.broadcastRoom(room);

    this.watchCollecting(room, Date.now() + this.collectTimeoutMs);
    this.finishCollectingIfDone(room);
  }

  /**
   * One phone that sends nothing (offline, frozen, app in the background) must not
   * hold everyone: it's dropped from the wait once it stops making progress, and
   * the whole phase ends at `deadline` in any case.
   */
  private watchCollecting(room: Room, deadline: number) {
    this.clearRoundTimer(room.pin);
    this.roundTimers.set(
      room.pin,
      setTimeout(
        () => {
          if (room.syncStage !== "collecting") return;
          const now = Date.now();
          const waiting = room.players.some(
            (p) => !p.uploadsDone && (p.uploadsInFlight > 0 || now - p.uploadActivityAt < this.uploadStallMs)
          );
          if (!waiting || now >= deadline) this.finishCollecting(room);
          else this.watchCollecting(room, deadline);
        },
        Math.min(500, this.uploadStallMs, this.collectTimeoutMs)
      )
    );
  }

  uploadStarted(player: Player) {
    player.uploadsInFlight++;
    player.uploadActivityAt = Date.now();
  }

  uploadEnded(player: Player) {
    player.uploadsInFlight = Math.max(0, player.uploadsInFlight - 1);
    player.uploadActivityAt = Date.now();
  }

  /** An uploaded file whose item is known right away: no need to wait for "uploads-complete". */
  mediaUploaded(room: Room, player: Player, id: string, filename: string) {
    if (room.gameState !== "syncing" || room.syncStage !== "collecting") return;
    const mine = room.deck.filter((m) => m.ownerId === player.id);
    const item = mine.find((m) => m.id === id);
    if (item && !item.filename) item.filename = filename;
    if (mine.every((m) => m.filename)) player.uploadsDone = true;
    this.finishCollectingIfDone(room);
  }

  private requestUploads(room: Room, player: Room["players"][number]) {
    if (player.uploadsDone || !player.socketId) return;
    const items = room.deck.filter((m) => m.ownerId === player.id && !m.filename).map((m) => m.id);
    this.io.to(player.socketId).emit("upload-request", { pin: room.pin, items });
  }

  private uploadsComplete(data: Payload<"uploads-complete">, { room, player }: PlayerContext) {
    if (room.gameState !== "syncing" || room.syncStage !== "collecting") return;
    for (const { id, filename } of data.items) {
      const item = room.deck.find((m) => m.ownerId === player.id && m.id === id);
      // Only files this player actually uploaded to this room.
      if (item && player.uploadedFiles.has(filename)) item.filename = filename;
    }
    player.uploadsDone = true;
    this.finishCollectingIfDone(room);
  }

  private finishCollectingIfDone(room: Room) {
    if (room.syncStage === "collecting" && room.players.every((p) => p.uploadsDone)) this.finishCollecting(room);
  }

  /** Starts the download phase with whatever media was uploaded in time. */
  private finishCollecting(room: Room) {
    if (room.gameState !== "syncing" || room.syncStage !== "collecting") return;
    this.clearRoundTimer(room.pin);

    room.deck = room.deck.filter((m) => m.filename).map((m, index) => ({ ...m, index }));
    if (room.deck.length === 0) {
      room.gameState = "lobby";
      room.syncStage = null;
      this.io.to(room.pin).emit("error", { message: "No media could be shared, please try again" });
      this.broadcastRoom(room);
      return;
    }
    room.totalRounds = room.deck.length;
    room.syncStage = "downloading";

    // Debug-only backup; a no-op unless Drive credentials are configured.
    for (const item of room.deck) {
      const owner = room.players.find((p) => p.id === item.ownerId);
      enqueueBackup({
        localPath: path.join(mediaStore.roomDir(room.pin), item.filename!),
        username: owner?.name ?? "unknown",
        originalFilename: item.filename,
      });
    }

    this.io.to(room.pin).emit("sync-media", { media: this.publicDeck(room), count: room.deck.length });
    this.broadcastRoom(room);
    // Late phones join the game anyway and finish downloading while it runs.
    this.roundTimers.set(
      room.pin,
      setTimeout(() => this.startPlaying(room), this.syncTimeoutMs)
    );
  }

  /** Media list sent to players: never includes who owns what. */
  private publicDeck(room: Room) {
    return room.deck.map(({ index, mediaType, filename }) => ({ index, mediaType, filename: filename! }));
  }

  private startIfEveryoneSynced(room: Room) {
    if (room.gameState !== "syncing" || room.syncStage !== "downloading") return;
    // A phone that already held up the uploads isn't waited for a second time (it
    // still joins the game, and catches up if it can).
    if (room.readyPlayers.size === 0) return;
    if (!room.players.every((p) => room.readyPlayers.has(p.id) || !p.uploadsDone)) return;
    this.startPlaying(room);
  }

  private startPlaying(room: Room) {
    if (!this.registry.rooms.has(room.pin) || room.gameState !== "syncing" || room.syncStage !== "downloading") return;
    this.clearRoundTimer(room.pin);
    room.gameState = "playing";
    room.syncStage = null;
    room.currentRound = 0;
    room.deckPosition = -1;
    room.phase = null;
    this.io.to(room.pin).emit("all-players-ready");
    this.io.to(room.pin).emit("game-started", { currentRound: 1, totalRounds: room.totalRounds });
    // Short "get ready" pause: phones switch to the game screen before the clock starts.
    const timer = setTimeout(() => {
      if (this.registry.rooms.has(room.pin) && room.gameState === "playing" && room.currentRound === 0) {
        this.nextRound(room);
      }
    }, this.firstRoundDelayMs);
    this.roundTimers.set(room.pin, timer);
  }

  /**
   * Starts or joins the rematch of a finished game. The new room keeps the
   * settings and each player's series (games won, points); the old room is left.
   */
  private rematch(socket: Socket, data: Payload<"rematch">, { room, player }: PlayerContext) {
    if (room.gameState !== "finished") {
      socket.emit("error", { message: "Game is not finished yet" });
      return;
    }
    const existing = room.rematchPin ? this.registry.rooms.get(room.rematchPin) : undefined;
    const series = { seriesWins: player.seriesWins, seriesScore: player.seriesScore };
    const name = player.name;

    let created = false;
    let ctx: PlayerContext;
    if (existing && existing.gameState === "lobby") {
      this.leave({ room, player });
      const joined = this.registry.joinRoom(existing.pin, socket.id, name, data.publicKey);
      if ("error" in joined) {
        socket.emit("error", { message: joined.error });
        return;
      }
      ctx = joined;
    } else {
      if (!this.createLimiter.take(clientIp(socket))) {
        socket.emit("error", { message: "Too many games created, try again in a minute" });
        return;
      }
      if (this.registry.rooms.size >= ABUSE_LIMITS.maxRooms) {
        socket.emit("error", { message: "The server is busy, try again in a few minutes" });
        return;
      }
      const { settings, gamesPlayed, pin: oldPin } = room;
      this.leave({ room, player });
      ctx = this.registry.createRoom(socket.id, name, { ...settings }, data.publicKey);
      ctx.room.gamesPlayed = gamesPlayed;
      created = true;
      const old = this.registry.rooms.get(oldPin);
      if (old) {
        old.rematchPin = ctx.room.pin;
        this.io.to(old.pin).emit("rematch-available", { pin: ctx.room.pin, hostName: name });
      }
    }

    Object.assign(ctx.player, series);
    socket.join(ctx.room.pin);
    socket.emit("rematch-entered", {
      pin: ctx.room.pin,
      room: this.registry.publicRoom(ctx.room),
      playerId: ctx.player.id,
      resumeToken: ctx.player.resumeToken,
      uploadToken: ctx.player.uploadToken,
      created,
    });
    if (!created) {
      socket.to(ctx.room.pin).emit("player-joined", {
        player: { id: ctx.player.id, name: ctx.player.name, isHost: false },
        players: this.registry.publicRoom(ctx.room).players,
      });
      this.requestRoomKeyFor(ctx.room, ctx.player);
    }
    this.broadcastRoom(ctx.room);
  }

  // ── Rounds ───────────────────────────────────────────────────────────────

  /** Moves to the next playable media, or ends the game. */
  private nextRound(room: Room, mediaWaitOver = false) {
    this.clearRoundTimer(room.pin);
    this.hideMediaAgain(room);
    room.waitingForMedia = false;
    const inRoom = new Set(room.players.map((p) => p.id));

    // Skip media from players who have left the game: nobody could guess them.
    let position = room.deckPosition + 1;
    while (position < room.deck.length && !inRoom.has(room.deck[position].ownerId)) position++;

    const remainingPlayable = room.deck.slice(position).filter((m) => inRoom.has(m.ownerId)).length;
    room.totalRounds = Math.min(room.settings.rounds, room.currentRound + remainingPlayable);

    if (position >= room.deck.length || room.currentRound >= room.totalRounds) {
      this.finishGame(room);
      return;
    }

    // Everyone must see the same photo at the same time: hold the round for a
    // moment if a phone is still downloading it.
    if (!mediaWaitOver && !this.everyoneCanShow(room, room.deck[position].index)) {
      room.phase = null;
      room.waitingForMedia = true;
      this.roundTimers.set(
        room.pin,
        setTimeout(() => {
          if (this.registry.rooms.has(room.pin) && room.gameState === "playing") this.nextRound(room, true);
        }, this.roundMediaWaitMs)
      );
      return;
    }

    room.deckPosition = position;
    room.currentMedia = room.deck[position];
    room.currentRound += 1;
    room.currentTwist = twistFor(room.currentRound, room.currentMedia.mediaType, room.settings.slowReveal);
    room.caption = null;
    room.guesses.clear();
    room.roundStartedAt = Date.now();

    if (room.settings.captionMode) {
      // Caption mode: no guessing, everyone writes a caption for the media.
      room.phase = "caption";
      room.caption = this.newCaption(this.captionWriteMs);
      this.io.to(room.pin).emit("new-round", this.roundPayload(room));
      this.setPhaseTimer(room, this.captionWriteMs, () => this.startCaptionVote(room));
      return;
    }

    room.phase = "round";
    this.io.to(room.pin).emit("new-round", this.roundPayload(room));
    const timer = setTimeout(() => this.endRound(room), room.settings.timer * 1000 + ROUND_GRACE_MS);
    this.roundTimers.set(room.pin, timer);
  }

  /** Players who are offline, or whose app is too old to say what it has, are not waited for. */
  private everyoneCanShow(room: Room, index: number) {
    return room.players.every((p) => !p.connected || !p.reportsMedia || p.mediaReady.has(index));
  }

  /** Something changed while a round was held for its media: start it if nobody is missing it now. */
  private resumeHeldRound(room: Room) {
    if (room.gameState !== "playing" || !room.waitingForMedia) return;
    const inRoom = new Set(room.players.map((p) => p.id));
    const next = room.deck.slice(room.deckPosition + 1).find((m) => inRoom.has(m.ownerId));
    if (!next || this.everyoneCanShow(room, next.index)) this.nextRound(room);
  }

  private roundPayload(room: Room) {
    const media = room.currentMedia!;
    const yearRange = this.yearRange(room);
    const remainingMs = Math.max(0, room.settings.timer * 1000 - (Date.now() - room.roundStartedAt));
    return {
      round: room.currentRound,
      totalRounds: room.totalRounds,
      // Opaque id: the owner's library id would hint at who took it.
      mediaData: { id: `media-${media.index}`, index: media.index, mediaType: media.mediaType },
      duration: Math.ceil(remainingMs / 1000),
      remainingMs,
      options: room.players.map((p) => ({ id: p.id, name: p.name })),
      roundStartTime: room.roundStartedAt,
      twist: room.currentTwist,
      // Caption mode: time left to write a caption.
      captionEndsInMs: room.phase === "caption" ? this.remaining(room) : null,
      // Time Machine: who took it, and the years players can pick from (not the answer).
      dateGuess: yearRange && { ownerId: media.ownerId, minYear: yearRange.min, maxYear: yearRange.max },
      // For older apps, which still show the players: only the year they pick counts.
      yearRange,
    };
  }

  private yearRange(room: Room): { min: number; max: number } | null {
    if (!isDateRound(room)) return null;
    const years = room.deck
      .map((m) => (m.takenAt ? Number(m.takenAt.slice(0, 4)) : m.year))
      .filter((y): y is number => y !== undefined);
    const thisYear = new Date().getFullYear();
    return { min: Math.min(...years), max: Math.max(thisYear, ...years) };
  }

  private submitGuess(socket: Socket, data: Payload<"submit-guess">, { room, player }: PlayerContext) {
    if (room.gameState !== "playing" || room.phase !== "round") {
      socket.emit("guess-received", { success: false, message: "Round already ended" });
      return;
    }
    if (data.targetUser !== undefined && !room.players.some((p) => p.id === data.targetUser)) return;
    if (data.targetUser === undefined && data.year === undefined && data.takenAt === undefined) return;

    const timeTaken = answerTime(Date.now() - room.roundStartedAt, player.latencyMs, data.displayDelayMs);
    if (timeTaken > room.settings.timer * 1000 + LATE_GUESS_TOLERANCE_MS) {
      socket.emit("guess-received", { success: false, message: "Too late" });
      return;
    }

    // Players may change their mind while the round runs: the last guess counts.
    // In Time Machine, a guess is a draft until the player confirms it (older apps don't say).
    const previous = room.guesses.get(player.id);
    room.guesses.set(player.id, {
      guessedPlayerId: data.targetUser ?? previous?.guessedPlayerId ?? null,
      timeTaken: data.targetUser !== undefined ? timeTaken : (previous?.timeTaken ?? timeTaken),
      takenAt: data.takenAt ?? previous?.takenAt,
      year: data.year ?? previous?.year,
      final: data.final ?? (data.year !== undefined || previous?.final),
    });
    socket.emit("guess-received", { success: true });
    this.endRoundIfEveryoneGuessed(room);
  }

  /**
   * Ends the round early once every player has answered. Players who are briefly
   * offline still count: they may come back within the round, and the round timer
   * guarantees nobody waits forever.
   */
  /**
   * Drops the current round without scoring it (the owner chose to hide their
   * media). Nobody learns whose media it was; the next media is shown instead.
   */
  private skipRound(room: Room) {
    this.clearRoundTimer(room.pin);
    room.phase = null;
    room.guesses.clear();
    room.currentRound -= 1; // the skipped media doesn't count as a round
    this.io.to(room.pin).emit("round-skipped", {});
    this.roundTimers.set(
      room.pin,
      setTimeout(() => {
        if (this.registry.rooms.has(room.pin) && room.gameState === "playing") this.nextRound(room);
      }, this.skipPauseMs)
    );
  }

  private endRoundIfEveryoneGuessed(room: Room) {
    if (room.phase !== "round") return;
    const dateRound = isDateRound(room);
    const done = (id: string) => {
      const guess = room.guesses.get(id);
      return !!guess && (dateRound ? !!guess.final : guess.guessedPlayerId !== null);
    };
    if (room.guesses.size > 0 && room.players.every((p) => done(p.id))) this.endRound(room);
  }

  private endRound(room: Room) {
    if (room.phase !== "round" || !this.registry.rooms.has(room.pin)) return;
    this.clearRoundTimer(room.pin);
    room.phase = "results";
    room.lastRoundResult = scoreRound(room);
    room.lastActivityTime = Date.now();
    this.io.to(room.pin).emit("round-result", room.lastRoundResult);
  }

  // ── Caption mode ─────────────────────────────────────────────────────────

  private newCaption(durationMs: number): CaptionState {
    return { endsAt: Date.now() + durationMs, captions: [], votes: new Map(), result: null };
  }

  private remaining(room: Room) {
    return Math.max(0, (room.caption?.endsAt ?? 0) - Date.now());
  }

  private setPhaseTimer(room: Room, ms: number, next: () => void) {
    this.clearRoundTimer(room.pin);
    this.roundTimers.set(
      room.pin,
      setTimeout(() => {
        if (this.registry.rooms.has(room.pin) && room.gameState === "playing") next();
      }, ms)
    );
  }

  private startCaptionVote(room: Room) {
    const extra = room.caption;
    if (room.phase !== "caption" || !extra) return;
    if (extra.captions.length < 2) {
      // Nothing to vote on: show what was written and move on.
      this.finishCaption(room);
      return;
    }
    room.phase = "captionVote";
    extra.endsAt = Date.now() + this.captionVoteMs;
    // Shuffled and anonymous: authors are only revealed with the results.
    extra.captions.sort(() => Math.random() - 0.5);
    for (const player of room.players) this.sendCaptionVote(room, player);
    this.setPhaseTimer(room, this.captionVoteMs, () => this.finishCaption(room));
  }

  private sendCaptionVote(room: Room, player: Player) {
    if (!player.socketId || !room.caption) return;
    this.io.to(player.socketId).emit("caption-vote-start", {
      captions: room.caption.captions.map((c) => ({ id: c.id, text: c.text, mine: c.authorId === player.id })),
      endsInMs: this.remaining(room),
    });
  }

  private finishCaptionIfEveryoneVoted(room: Room) {
    const extra = room.caption;
    if (room.phase !== "captionVote" || !extra) return;
    // Players who only see their own caption have nothing to vote for.
    const voters = room.players.filter((p) => extra.captions.some((c) => c.authorId !== p.id));
    if (voters.every((p) => extra.votes.has(p.id))) this.finishCaption(room);
  }

  private finishCaption(room: Room) {
    const extra = room.caption;
    if ((room.phase !== "caption" && room.phase !== "captionVote") || !extra) return;
    this.clearRoundTimer(room.pin);
    const votesFor = new Map<string, number>();
    for (const captionId of extra.votes.values()) votesFor.set(captionId, (votesFor.get(captionId) ?? 0) + 1);

    const results = extra.captions
      .map((c) => {
        const author = room.players.find((p) => p.id === c.authorId);
        const votes = votesFor.get(c.id) ?? 0;
        const points = votes * CAPTION_VOTE_POINTS;
        if (author) author.score += points;
        return { authorId: c.authorId, authorName: author?.name ?? "", text: c.text, votes, points };
      })
      .sort((a, b) => b.votes - a.votes);

    room.phase = "captionResults";
    extra.result = { results, leaderboard: leaderboard(room) };
    this.io.to(room.pin).emit("caption-results", extra.result);
    // Best caption of the game, for the end screen.
    const top = results[0];
    if (top && top.votes > 0 && (!room.bestCaption || top.votes > room.bestCaption.votes)) {
      room.bestCaption = { playerName: top.authorName, text: top.text, votes: top.votes };
    }
    // The host moves on ("continue-game").
  }

  /** Re-checks the caption phase after a player left. */
  private recheckCaption(room: Room) {
    const extra = room.caption;
    if (!extra) return;
    if (room.phase === "caption" && room.players.every((p) => extra.captions.some((c) => c.authorId === p.id))) {
      this.startCaptionVote(room);
    } else if (room.phase === "captionVote") {
      this.finishCaptionIfEveryoneVoted(room);
    }
  }

  /** Replays the caption phase to a player who reconnected. */
  private replayCaption(room: Room, player: Player) {
    const extra = room.caption;
    if (!extra || !player.socketId) return;
    const to = this.io.to(player.socketId);
    // The caption phase itself is replayed by "new-round" (it carries captionEndsInMs).
    if (room.phase === "captionVote") this.sendCaptionVote(room, player);
    else if (room.phase === "captionResults") to.emit("caption-results", extra.result);
  }

  private finishGame(room: Room) {
    this.clearRoundTimer(room.pin);
    this.hideMediaAgain(room);
    let stats = null;
    try {
      stats = calculateGameStats(room);
    } catch (error) {
      console.error(`[Game ${room.pin}] Error calculating stats:`, error);
    }
    room.gameState = "finished";
    room.phase = null;
    if (stats) stats.bestCaption = room.bestCaption;
    room.finalResult = { leaderboard: leaderboard(room), stats };
    this.recordSeries(room);
    // Media is no longer needed once the game is over.
    mediaStore.deleteRoom(room.pin);
    room.players.forEach((p) => p.uploadedFiles.clear());
    this.io.to(room.pin).emit("game-finished", room.finalResult);
    this.broadcastRoom(room);
  }

  /** Rematches in the same room add up to a series: total points and games won. */
  private recordSeries(room: Room) {
    if (room.currentRound === 0) return;
    room.gamesPlayed += 1;
    const best = Math.max(...room.players.map((p) => p.score));
    for (const p of room.players) {
      p.seriesScore += p.score;
      if (best > 0 && p.score === best) p.seriesWins += 1;
    }
  }

  /** Hides the "show again" photo on every screen, if it was showing. */
  private hideMediaAgain(room: Room) {
    const timer = this.showAgainTimers.get(room.pin);
    if (!timer) return;
    clearTimeout(timer);
    this.showAgainTimers.delete(room.pin);
    this.io.to(room.pin).emit("hide-media-again");
  }

  private clearRoundTimer(pin: string) {
    clearTimeout(this.roundTimers.get(pin));
    this.roundTimers.delete(pin);
  }

  // ── Presence ─────────────────────────────────────────────────────────────

  private onDisconnect(socketId: string) {
    const ctx = this.registry.detachSocket(socketId);
    if (!ctx) return;
    const { room, player } = ctx;
    this.broadcastRoom(room);
    if (room.currentMedia?.ownerId === player.id) this.hideMediaAgain(room);
    this.resumeHeldRound(room);

    // Keep the seat for a while so a brief network drop or app switch isn't fatal.
    clearTimeout(this.disconnectTimers.get(player.id));
    this.disconnectTimers.set(
      player.id,
      setTimeout(() => {
        this.disconnectTimers.delete(player.id);
        if (!player.connected && room.players.includes(player)) this.removePlayer(room, player.id);
      }, this.graceMs)
    );
  }

  private resume(socket: Socket, data: Payload<"resume-session">) {
    const ctx = this.registry.resume(data.pin, data.playerId, data.resumeToken, socket.id);
    if (!ctx) {
      socket.emit("resume-failed", { message: "This game is no longer available" });
      return;
    }
    const { room, player } = ctx;
    clearTimeout(this.disconnectTimers.get(player.id));
    this.disconnectTimers.delete(player.id);
    socket.join(room.pin);

    socket.emit("session-resumed", {
      pin: room.pin,
      room: this.registry.publicRoom(room),
      playerId: player.id,
      resumeToken: player.resumeToken,
      uploadToken: player.uploadToken,
    });

    // Replay what the player missed while offline.
    this.sendRoomKey(player);
    this.requestRoomKeyFor(room, player);
    if (player.hasRoomKey) {
      // They may be the only one able to share it with players still waiting.
      for (const other of room.players) {
        if (!other.hasRoomKey && other.publicKey && player.socketId) {
          this.io.to(player.socketId).emit("key-request", { playerId: other.id, publicKey: other.publicKey });
        }
      }
    }
    // Lost the connection while the game was starting: leave the lobby like everyone else.
    if (room.gameState === "playing") {
      socket.emit("game-started", { currentRound: Math.max(1, room.currentRound), totalRounds: room.totalRounds });
    }
    if (room.gameState === "syncing" && room.syncStage === "collecting") {
      player.uploadActivityAt = Date.now();
      this.requestUploads(room, player);
    } else if (room.gameState === "syncing" && !room.readyPlayers.has(player.id)) {
      socket.emit("sync-media", { media: this.publicDeck(room), count: room.deck.length });
    } else if (room.gameState === "playing" && (!room.currentMedia || room.waitingForMedia)) {
      // The next round is about to start.
      socket.emit("sync-media", { media: this.publicDeck(room), count: room.deck.length });
    } else if (room.gameState === "playing" && room.currentMedia) {
      // The phone may have lost media it hadn't downloaded yet (e.g. the app restarted).
      socket.emit("sync-media", { media: this.publicDeck(room), count: room.deck.length });
      socket.emit("new-round", this.roundPayload(room));
      const afterRound = room.phase !== null && room.phase !== "round";
      if (afterRound && room.lastRoundResult) socket.emit("round-result", room.lastRoundResult);
      this.replayCaption(room, player);
    } else if (room.gameState === "finished" && room.finalResult) {
      socket.emit("game-finished", room.finalResult);
    }
    this.broadcastRoom(room);
  }

  /** Explicit leave: immediate removal, no grace period. */
  private leave({ room, player }: PlayerContext) {
    if (player.socketId) this.io.sockets.sockets.get(player.socketId)?.leave(room.pin);
    this.removePlayer(room, player.id);
  }

  private removePlayer(room: Room, playerId: string) {
    clearTimeout(this.disconnectTimers.get(playerId));
    this.disconnectTimers.delete(playerId);
    const { roomDeleted } = this.registry.removePlayer(room, playerId);
    if (roomDeleted) {
      this.clearRoundTimer(room.pin);
      return;
    }

    this.io.to(room.pin).emit("player-left", { playerId, players: this.registry.publicRoom(room).players });
    this.broadcastRoom(room);

    // Re-check anything that may have been waiting on this player.
    this.finishCollectingIfDone(room);
    this.startIfEveryoneSynced(room);
    this.endRoundIfEveryoneGuessed(room);
    this.recheckCaption(room);
    this.resumeHeldRound(room);
    if (room.gameState === "playing" && room.players.length < 2) this.finishGame(room);
  }

  private measureLatency() {
    for (const room of this.registry.rooms.values()) {
      for (const player of room.players) {
        const socket = player.socketId ? this.io.sockets.sockets.get(player.socketId) : undefined;
        if (!socket) continue;
        const sentAt = Date.now();
        socket.timeout(2000).emit("latency-ping", (err: Error | null) => {
          if (err) return;
          const oneWay = (Date.now() - sentAt) / 2;
          player.latencyMs = Math.round(player.latencyMs * 0.7 + oneWay * 0.3);
        });
      }
    }
  }

  private closeInactiveRooms(thresholdMs: number) {
    for (const room of this.registry.inactiveRooms(thresholdMs)) {
      this.io.to(room.pin).emit("game-abandoned", { message: "Game was inactive for too long and has been closed" });
      this.io.in(room.pin).socketsLeave(room.pin);
      this.clearRoundTimer(room.pin);
      room.players.forEach((p) => clearTimeout(this.disconnectTimers.get(p.id)));
      this.registry.deleteRoom(room.pin);
    }
  }

  private broadcastRoom(room: Room) {
    if (this.registry.rooms.has(room.pin)) {
      this.io.to(room.pin).emit("room-update", this.registry.publicRoom(room));
    }
  }
}

/** The client's real IP address (see security.ts: never a client-supplied header). */
function clientIp(socket: Socket): string {
  return ipFromHeaders(socket.handshake.headers, socket.handshake.address);
}

function stripUndefined<T extends object>(obj: T): Partial<T> {
  return Object.fromEntries(Object.entries(obj).filter(([, v]) => v !== undefined)) as Partial<T>;
}
