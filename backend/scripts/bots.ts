/**
 * Bot players that join an existing game (e.g. one created on a simulator),
 * share real JPEG photos and play: they guess at random each round.
 *
 *   npx tsx scripts/bots.ts <serverUrl> <pin> <count> <photoDir> [trouble]
 *
 * [trouble] makes the last bot misbehave, to check the others aren't held up:
 *   "frozen" never uploads nor finishes downloading; "slow" takes 3 s per download.
 */
import { io, type Socket } from "socket.io-client";
import { xchacha20poly1305 } from "@noble/ciphers/chacha.js";
import { x25519 } from "@noble/curves/ed25519.js";
import { hkdf } from "@noble/hashes/hkdf.js";
import { sha256 } from "@noble/hashes/sha2.js";
import { randomBytes } from "node:crypto";
import fs from "node:fs";
import path from "node:path";

const [url, pin, countArg, photoDir, trouble] = process.argv.slice(2);
const count = Number(countArg ?? 4);
const photos = fs.readdirSync(photoDir).filter((f) => f.endsWith(".jpg")).map((f) => path.join(photoDir, f));

const FILE_AAD = new TextEncoder().encode("media-roulette:file:v1");
const SEAL_INFO = new TextEncoder().encode("media-roulette:room-key:v1");
const b64 = (b: Uint8Array) => Buffer.from(b).toString("base64");
const shared = (sk: Uint8Array, pk: Uint8Array) => hkdf(sha256, x25519.getSharedSecret(sk, pk), undefined, SEAL_INFO, 32);
const log = (...a: unknown[]) => console.log(new Date().toISOString().slice(11, 23), ...a);

/** A date and hour as Time Machine exchanges them: "2024-06-09T18". */
function randomMoment(minYear: number, maxYear: number) {
  const part = (min: number, max: number) => String(min + Math.floor(Math.random() * (max - min + 1))).padStart(2, "0");
  return `${part(minYear, maxYear)}-${part(1, 12)}-${part(1, 28)}T${part(0, 23)}`;
}

async function bot(n: number) {
  const name = `Bot${n}`;
  const frozen = trouble === "frozen" && n === count;
  const slow = trouble === "slow" && n === count;
  const sk = randomBytes(32);
  const pk = x25519.getPublicKey(sk);
  const s: Socket = io(url, { transports: ["websocket"], forceNew: true });
  let players: any[] = [];
  let roomKey: Uint8Array | undefined;
  let uploadToken = "";
  let myId = "";
  let syncStart = 0;
  const mine = photos.filter((_, i) => i % count === n - 1);

  s.on("room-update", (room: any) => (players = room.players));
  s.on("player-joined", (d: any) => d.players && (players = d.players));
  s.on("key-request", ({ playerId, publicKey }: any) => {
    if (!roomKey) return;
    const nonce = randomBytes(24);
    const sealed = xchacha20poly1305(shared(sk, Buffer.from(publicKey, "base64")), nonce).encrypt(roomKey);
    s.emit("share-room-key", { pin, to: playerId, sealed: b64(Buffer.concat([nonce, sealed])) });
  });
  s.on("room-key", ({ from, sealed }: any) => {
    const sender = players.find((p) => p.id === from);
    if (!sender?.publicKey) return log(name, "room key from unknown sender");
    const data = Buffer.from(sealed, "base64");
    roomKey = xchacha20poly1305(shared(sk, Buffer.from(sender.publicKey, "base64")), data.subarray(0, 24)).decrypt(data.subarray(24));
    log(name, "got the room key");
    s.emit("set-media-pool", { pin, mediaPool: mine.map((_, i) => ({ id: `${name}-${i}`, mediaType: "photo", takenAt: randomMoment(2016, 2026) })) });
  });
  s.on("upload-request", async ({ items }: { items: string[] }) => {
    if (frozen) return log(name, "frozen: not uploading");
    const done: any[] = [];
    for (const id of items) {
      const file = fs.readFileSync(mine[Number(id.split("-")[1])]);
      const nonce = randomBytes(24);
      const cipher = xchacha20poly1305(roomKey!, nonce, FILE_AAD).encrypt(file);
      const form = new FormData();
      form.append("media", new Blob([Buffer.from("MRE1"), nonce, cipher]), "file");
      const res = await fetch(`${url}/upload`, { method: "POST", body: form, headers: { "x-upload-token": uploadToken, "x-media-id": id } });
      if (res.status === 200) done.push({ id, filename: ((await res.json()) as any).filename });
      else log(name, "upload HTTP", res.status);
    }
    s.emit("uploads-complete", { pin, items: done });
    log(name, `uploaded ${done.length}/${items.length}`);
  });
  s.on("sync-media", async ({ media }: any) => {
    if (frozen) return;
    syncStart = Date.now();
    s.emit("media-ready", { pin, indexes: [] });
    let ok = 0;
    for (const m of [...media].sort((a: any, b: any) => a.index - b.index)) {
      if (slow) await new Promise((r) => setTimeout(r, 3000));
      const res = await fetch(`${url}/media/${pin}/${m.filename}`, { headers: { "x-upload-token": uploadToken } });
      if (res.status === 200) {
        ok++;
        s.emit("media-ready", { pin, indexes: [m.index] });
      }
      else log(name, "download HTTP", res.status);
      if (ok === 1) s.emit("sync-complete", { pin });
    }
    log(name, `downloaded ${ok}/${media.length} in ${Date.now() - syncStart} ms`);
  });
  s.on("game-started", () => log(name, "game started"));
  s.on("new-round", (d: any) => {
    log(name, `round ${d.round}: media index ${d.mediaData?.index}`);
    const options = d.options ?? [];
    setTimeout(() => {
      if (d.dateGuess) {
        const takenAt = randomMoment(d.dateGuess.minYear, d.dateGuess.maxYear);
        return s.emit("submit-guess", { pin, takenAt, final: true });
      }
      const pick = options[Math.floor(Math.random() * options.length)];
      if (pick) s.emit("submit-guess", { pin, targetUser: pick.id });
    }, 1000 + Math.random() * 2000);
  });
  // The media owner moves the game on, like a real player tapping "Continue".
  s.on("round-result", (r: any) => {
    if (r?.actualOwnerId && r.actualOwnerId === myId) setTimeout(() => s.emit("continue-game", { pin }), 2000);
  });
  s.on("game-finished", () => log(name, "game finished"));
  s.on("error", (e: any) => log(name, "error", e?.message));
  s.on("join-error", (e: any) => log(name, "join error", e?.message));

  await new Promise((r) => s.once("connect", r));
  s.emit("join-game", { pin, playerName: name, publicKey: b64(pk) });
  const joined: any = await new Promise((r) => s.once("joined-game", r));
  uploadToken = joined.uploadToken;
  myId = joined.playerId;
  players = joined.room?.players ?? [];
  log(name, "joined");
}

for (let i = 1; i <= count; i++) bot(i);
