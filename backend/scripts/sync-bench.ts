/**
 * Plays the start of a game with N bot phones and times each sync step, using
 * the real protocol and real end-to-end encryption (like the app does).
 *
 *   npx tsx scripts/sync-bench.ts [serverUrl] [players] [rounds] [mediaKB]
 *
 * Each bot: joins, receives the room key, offers media, uploads what is asked,
 * downloads + decrypts everything, then reports "sync-complete".
 */
import { io, type Socket } from "socket.io-client";
import { xchacha20poly1305 } from "@noble/ciphers/chacha.js";
import { x25519 } from "@noble/curves/ed25519.js";
import { hkdf } from "@noble/hashes/hkdf.js";
import { sha256 } from "@noble/hashes/sha2.js";
import { randomBytes } from "node:crypto";

const url = process.argv[2] ?? "http://localhost:7171";
const playerCount = Number(process.argv[3] ?? 8);
const rounds = Number(process.argv[4] ?? 10);
const mediaKB = Number(process.argv[5] ?? 600);
/** "priority": ready once the first round is downloaded, on its own, before the others start (current app);
 *  "first": once the first 2 are, among 4 downloads at a time (app v9); "all": after everything (older apps). */
const readyMode = process.argv[6] ?? "priority";

const FILE_AAD = new TextEncoder().encode("media-roulette:file:v1");
const SEAL_INFO = new TextEncoder().encode("media-roulette:room-key:v1");
const b64 = (b: Uint8Array) => Buffer.from(b).toString("base64");
const shared = (sk: Uint8Array, pk: Uint8Array) => hkdf(sha256, x25519.getSharedSecret(sk, pk), undefined, SEAL_INFO, 32);

const t0 = Date.now();
const at = () => `${((Date.now() - t0) / 1000).toFixed(2)}s`;
const once = <T = any>(s: Socket, ev: string, ms = 120_000) =>
  new Promise<T>((res, rej) => {
    const timer = setTimeout(() => rej(new Error(`timeout ${ev}`)), ms);
    s.once(ev, (d: T) => (clearTimeout(timer), res(d)));
  });

interface Bot {
  name: string;
  socket: Socket;
  sk: Uint8Array;
  pk: Uint8Array;
  pin: string;
  playerId: string;
  uploadToken: string;
  roomKey?: Uint8Array;
  players: any[];
  timings: Record<string, number>;
}

function fakeJpeg(): Uint8Array {
  const b = randomBytes(mediaKB * 1024);
  b[0] = 0xff;
  b[1] = 0xd8;
  b[2] = 0xff;
  return b;
}

async function connect(): Promise<Socket> {
  const s = io(url, { transports: ["websocket"], forceNew: true, reconnection: false });
  await once(s, "connect", 10_000);
  return s;
}

function wire(bot: Bot) {
  const s = bot.socket;
  s.on("room-update", (room: any) => (bot.players = room.players));
  s.on("player-joined", (d: any) => d.players && (bot.players = d.players));
  s.on("key-request", ({ playerId, publicKey }: any) => {
    if (!bot.roomKey) return;
    const nonce = randomBytes(24);
    const sealed = xchacha20poly1305(shared(bot.sk, Buffer.from(publicKey, "base64")), nonce).encrypt(bot.roomKey);
    s.emit("share-room-key", { pin: bot.pin, to: playerId, sealed: b64(Buffer.concat([nonce, sealed])) });
  });
  s.on("room-key", ({ from, sealed }: any) => {
    const sender = bot.players.find((p) => p.id === from);
    if (!sender?.publicKey) return console.log(`${bot.name}: room key DROPPED (sender unknown)`);
    const data = Buffer.from(sealed, "base64");
    bot.roomKey = xchacha20poly1305(shared(bot.sk, Buffer.from(sender.publicKey, "base64")), data.subarray(0, 24)).decrypt(
      data.subarray(24)
    );
  });
  s.on("error", (e: any) => console.log(`${bot.name}: error`, e?.message));
  s.on("upload-request", async ({ items }: { items: string[] }) => {
    bot.timings.uploadAsked = Date.now();
    const done: any[] = [];
    await Promise.all(
      items.map(async (id) => {
        const nonce = randomBytes(24);
        const cipher = xchacha20poly1305(bot.roomKey!, nonce, FILE_AAD).encrypt(fakeJpeg());
        const form = new FormData();
        form.append("media", new Blob([Buffer.from("MRE1"), nonce, cipher]), "file");
        const res = await fetch(`${url}/upload`, { method: "POST", body: form, headers: { "x-upload-token": bot.uploadToken, "x-media-id": id } });
        if (res.status !== 200) return console.log(`${bot.name}: upload HTTP ${res.status}`);
        done.push({ id, filename: ((await res.json()) as any).filename });
      })
    );
    bot.timings.uploaded = Date.now();
    s.emit("uploads-complete", { pin: bot.pin, items: done });
  });
  s.on("sync-media", async ({ media }: any) => {
    bot.timings.syncMedia = Date.now();
    let failed = 0;
    let got = 0;
    const needed = Math.min(readyMode === "priority" ? 1 : 2, media.length);
    const sorted = [...media].sort((a: any, b: any) => a.index - b.index);
    const ready = () => {
      if (bot.timings.ready) return;
      bot.timings.ready = Date.now();
      s.emit("sync-complete", { pin: bot.pin });
    };
    let next = 0;
    const worker = async () => {
      while (next < sorted.length) {
        const m = sorted[next++];
        const res = await fetch(`${url}/media/${bot.pin}/${m.filename}`, { headers: { "x-upload-token": bot.uploadToken } });
        if (res.status !== 200) {
          failed++;
          console.log(`${bot.name}: download HTTP ${res.status}`);
          continue;
        }
        const data = new Uint8Array(await res.arrayBuffer());
        xchacha20poly1305(bot.roomKey!, data.subarray(4, 28), FILE_AAD).decrypt(data.subarray(28));
        if (m.index < needed && ++got === needed && readyMode !== "all") ready();
      }
    };
    if (readyMode === "priority") {
      let firstDone = false;
      const first = Promise.all(Array.from({ length: needed }, worker)).then(() => (firstDone = true));
      while (!bot.timings.ready && !firstDone) await new Promise((r) => setTimeout(r, 20));
      await Promise.all([first, ...Array.from({ length: 4 - needed }, worker)]);
    } else await Promise.all(Array.from({ length: readyMode === "first" ? 4 : 3 }, worker));
    bot.timings.downloaded = Date.now();
    if (failed) console.log(`${bot.name}: ${failed}/${media.length} downloads FAILED`);
    ready();
  });
  s.on("new-round", () => (bot.timings.firstRound ??= Date.now()));
}

async function main() {
  const bots: Bot[] = [];
  const make = async (name: string, create: boolean, pin?: string) => {
    const sk = randomBytes(32);
    const pk = x25519.getPublicKey(sk);
    const socket = await connect();
    const bot = { name, socket, sk, pk, players: [], timings: {} } as unknown as Bot;
    wire(bot);
    if (create) {
      socket.emit("create-game", { hostName: name, settings: { rounds, timer: 10 }, publicKey: b64(pk) });
      const d: any = await once(socket, "game-created");
      Object.assign(bot, { pin: d.pin, playerId: d.playerId, uploadToken: d.uploadToken, players: d.room?.players ?? [] });
      bot.roomKey = randomBytes(32);
    } else {
      socket.emit("join-game", { pin, playerName: name, publicKey: b64(pk) });
      const d: any = await once(socket, "joined-game");
      Object.assign(bot, { pin: d.pin, playerId: d.playerId, uploadToken: d.uploadToken, players: d.room?.players ?? [] });
    }
    bots.push(bot);
    return bot;
  };

  const host = await make("Bot1", true);
  for (let i = 2; i <= playerCount; i++) await make(`Bot${i}`, false, host.pin);
  await new Promise((r) => setTimeout(r, 500));
  const noKey = bots.filter((b) => !b.roomKey).map((b) => b.name);
  if (noKey.length) console.log("Without room key:", noKey.join(", "));

  for (const b of bots) {
    b.socket.emit("set-media-pool", {
      pin: b.pin,
      mediaPool: Array.from({ length: 10 }, (_, i) => ({ id: `${b.name}-m${i}`, mediaType: "photo" })),
    });
    await once(b.socket, "media-pool-set");
  }

  console.log(`${playerCount} players, ${rounds} rounds, ${mediaKB} KB photos — room ${host.pin}`);
  const start = Date.now();
  const firstRound = Promise.all(bots.map((b) => once(b.socket, "new-round")));
  host.socket.emit("prepare-game", { pin: host.pin });
  await firstRound;
  const total = Date.now() - start;

  const rel = (t?: number) => (t ? `${((t - start) / 1000).toFixed(2)}s` : "  -  ");
  for (const b of bots) {
    const t = b.timings;
    console.log(`${b.name.padEnd(6)} uploaded ${rel(t.uploaded)}  sync-media ${rel(t.syncMedia)}  ready ${rel(t.ready)}  all downloaded ${rel(t.downloaded)}  round ${rel(t.firstRound)}`);
  }
  console.log(`Total: prepare-game → first round on every phone: ${(total / 1000).toFixed(2)}s (${at()} since script start)`);
  bots.forEach((b) => b.socket.close());
}

main().catch((e) => {
  console.error(e);
  process.exit(1);
});
