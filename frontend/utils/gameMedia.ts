import { randomUUID } from "expo-crypto";
import { Directory, File, Paths } from "expo-file-system";
import { decryptMedia, encryptMedia } from "./e2e";

/**
 * Where game media lives on the phone:
 * - `prepared/`: your own compressed media, ready to be shared if chosen for the game.
 * - `game_<pin>/`: decrypted media from other players, for the current game only.
 * Both are deleted when the game ends, when you leave, and at app start.
 */

const PREPARED = "prepared";

function directory(name: string): Directory {
  const dir = new Directory(Paths.cache, name);
  if (!dir.exists) dir.create({ intermediates: true });
  return dir;
}

const extensionFor = (mediaType: "photo" | "video") => (mediaType === "video" ? "mp4" : "jpg");

/**
 * Moves a freshly compressed file into the prepared folder. Returns its new URI.
 * The name is never reused: ids start over at each game ("m0", "m1"...), and the
 * image cache would show a previous game's photo for a name it has already seen.
 */
export function storePrepared(sourceUri: string, id: string, mediaType: "photo" | "video"): string {
  const destination = new File(directory(PREPARED), `${id}-${randomUUID()}.${extensionFor(mediaType)}`);
  if (destination.exists) destination.delete();
  new File(sourceUri).moveSync(destination);
  return destination.uri;
}

/** Whether a playable URI is one of our own prepared files (i.e. we own this media). */
export function isPreparedUri(uri: string | undefined): boolean {
  return !!uri && uri.includes(`/${PREPARED}/`);
}

export function clearPrepared() {
  deleteDirectory(PREPARED);
}

export function gameDirectory(pin: string): Directory {
  return directory(`game_${pin}`);
}

export function clearGameMedia(pin: string) {
  deleteDirectory(`game_${pin}`);
}

/** Removes every game and prepared folder (e.g. left over after the app was killed). */
export function clearAllGameMedia() {
  for (const entry of Paths.cache.list()) {
    if (entry instanceof Directory && (entry.name.startsWith("game_") || entry.name === PREPARED || entry.name === "upload_tmp")) {
      entry.delete();
    }
  }
}

function deleteDirectory(name: string) {
  try {
    const dir = new Directory(Paths.cache, name);
    if (dir.exists) dir.delete();
  } catch (error) {
    console.warn(`Could not delete ${name}:`, error);
  }
}

/** Encrypts a prepared file with the room key into a temporary file for upload. */
export async function encryptForUpload(uri: string, roomKey: Uint8Array, name: string): Promise<File> {
  const plain = await new File(uri).bytes();
  const encrypted = new File(directory("upload_tmp"), `${name}.bin`);
  if (encrypted.exists) encrypted.delete();
  encrypted.create();
  await encrypted.write(encryptMedia(plain, roomKey));
  return encrypted;
}

/** A download that hangs is given up and retried, instead of leaving the round without its photo. */
const DOWNLOAD_TIMEOUT_MS = 20_000;

/** Largest decrypted media accepted (the app's own files are a few MB at most). */
const MAX_MEDIA_BYTES = 12 * 1024 * 1024;

/** JPEG for photos, MP4/MOV ("ftyp" box) for videos: what the app's compression produces. */
export function looksLikeGameMedia(bytes: Uint8Array, mediaType: "photo" | "video"): boolean {
  if (bytes.length < 12 || bytes.length > MAX_MEDIA_BYTES) return false;
  if (mediaType === "photo") return bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff;
  return bytes[4] === 0x66 && bytes[5] === 0x74 && bytes[6] === 0x79 && bytes[7] === 0x70; // "ftyp"
}

/** Downloads an encrypted game file and writes its decrypted content. Returns the playable URI. */
export async function downloadAndDecrypt(options: {
  url: string;
  token: string;
  roomKey: Uint8Array;
  pin: string;
  index: number;
  mediaType: "photo" | "video";
}): Promise<string> {
  const dir = gameDirectory(options.pin);
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), DOWNLOAD_TIMEOUT_MS);
  const encrypted = await File.downloadFileAsync(options.url, new File(dir, `${options.index}.bin`), {
    headers: { "x-upload-token": options.token },
    idempotent: true,
    signal: controller.signal,
  }).finally(() => clearTimeout(timer));
  try {
    const plain = decryptMedia(await encrypted.bytes(), options.roomKey);
    // Another player's phone produced this file: only pass on the formats the app
    // itself creates (JPEG photos, MP4 clips) to the image and video decoders.
    if (!looksLikeGameMedia(plain, options.mediaType)) throw new Error("Unexpected media format");
    const output = new File(dir, `${options.index}.${extensionFor(options.mediaType)}`);
    if (output.exists) output.delete();
    output.create();
    await output.write(plain);
    return output.uri;
  } finally {
    encrypted.delete();
  }
}
