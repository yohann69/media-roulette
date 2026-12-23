import { z } from "zod";
import { cleanText } from "./security.js";

/**
 * Schemas for every event a client may send. Payloads that don't match are
 * dropped before reaching game logic.
 */

export const MAX_NAME_LENGTH = 16;
export const MAX_CAPTION_LENGTH = 80;

const pin = z.string().regex(/^\d{6}$/);
/** 32-byte X25519 public key, base64. */
const publicKey = z.string().regex(/^[A-Za-z0-9+/]{43}=$/);
const playerName = z
  .string()
  .transform((s) => cleanText(s).slice(0, MAX_NAME_LENGTH))
  .pipe(z.string().min(1))
  .catch("Player");

export const settingsSchema = z
  .object({
    rounds: z.number().int().min(1).max(100).catch(10),
    timer: z.number().int().min(3).max(30).catch(5),
    mode: z.enum(["Photo", "Video", "Mix"]).catch("Photo"),
    playVideoWithSound: z.boolean().optional().catch(true),
    blindMode: z.boolean().optional().catch(false),
    timeMachine: z.boolean().optional().catch(false),
    slowReveal: z.boolean().optional().catch(false),
    captionMode: z.boolean().optional().catch(false),
  })
  .partial();

/** A plausible year a photo was taken. */
const year = z.number().int().min(1900).max(2100);

/** A local date and hour, "2024-06-09T18". Only days that exist. */
const takenAt = z
  .string()
  .regex(/^(19|20)\d\d-\d\d-\d\dT([01]\d|2[0-3])$/)
  .refine((s) => {
    const date = new Date(`${s.slice(0, 10)}T00:00:00Z`);
    return !Number.isNaN(date.getTime()) && date.toISOString().startsWith(s.slice(0, 10));
  });

export const schemas = {
  "create-game": z.object({ hostName: playerName, settings: settingsSchema.optional(), publicKey: publicKey.optional() }),
  "join-game": z.object({ pin, playerName, publicKey: publicKey.optional() }),
  "resume-session": z.object({ pin, playerId: z.string().min(1).max(64), resumeToken: z.string().min(1).max(128) }),
  "leave-game": z.object({ pin: pin.optional() }).optional(),
  "set-player-state": z.object({ pin, state: z.enum(["selecting", "compressing", "uploading", "ready"]) }),
  "set-media-pool": z.object({
    pin,
    mediaPool: z
      .array(
        z.object({
          id: z.string().min(1).max(64),
          mediaType: z.enum(["photo", "video"]),
          /** Only sent in Time Machine games. Kept on the server until the reveal. */
          takenAt: takenAt.optional().catch(undefined),
          year: year.optional().catch(undefined),
        })
      )
      .max(100),
  }),
  /** The owner uploaded (encrypted) the media the server asked for. */
  "uploads-complete": z.object({
    pin,
    items: z.array(z.object({ id: z.string().min(1).max(64), filename: z.string().max(64) })).max(100),
  }),
  /** A player holding the room key seals it for another player. Opaque to the server. */
  "share-room-key": z.object({ pin, to: z.string().min(1).max(64), sealed: z.string().min(16).max(200) }),
  "prepare-game": z.object({ pin, updatedSettings: settingsSchema.optional() }),
  "sync-complete": z.object({ pin }),
  /** This phone can show these media of the deck (downloaded and decrypted). */
  "media-ready": z.object({ pin, indexes: z.array(z.number().int().min(0).max(99)).max(100) }),
  "start-game": z.object({ pin }),
  "submit-guess": z.object({
    pin,
    /** Who took it. Absent in Time Machine rounds. */
    targetUser: z.string().min(1).max(64).optional(),
    /** Time Machine: when it was taken. Sent as the player turns the dials, then with `final`. */
    takenAt: takenAt.optional(),
    final: z.boolean().optional(),
    /** What older apps send instead. */
    year: year.optional(),
    /** Time between the client receiving the round and the media becoming visible. */
    displayDelayMs: z.number().min(0).max(60_000).optional(),
  }),
  "continue-game": z.object({ pin }),
  /** The owner hides their own media during its round: the round is dropped. */
  "skip-media": z.object({ pin }),
  "show-media-again": z.object({ pin }),
  "hide-media-again": z.object({ pin }),
  /** After a game: start the rematch (first player) or join it. */
  rematch: z.object({ pin, publicKey: publicKey.optional() }),
  /** The host removes a player from the lobby. */
  "kick-player": z.object({ pin, playerId: z.string().min(1).max(64) }),
  "submit-caption": z.object({
    pin,
    text: z
      .string()
      .transform((s) => cleanText(s).slice(0, MAX_CAPTION_LENGTH))
      .pipe(z.string().min(1)),
  }),
  "vote-caption": z.object({ pin, captionId: z.string().min(1).max(16) }),

} as const;

export type ClientEvent = keyof typeof schemas;
export type Payload<E extends ClientEvent> = z.infer<(typeof schemas)[E]>;
