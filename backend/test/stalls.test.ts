import { afterEach, describe, expect, it } from "vitest";
import { arrives, sleep, TestEnv, waitFor, type Session } from "./helpers.js";
import type { GameServerOptions } from "../src/gameServer.js";

/** One phone that is slow, frozen or offline must never hold up, or desynchronize, the others. */

let env: TestEnv;
afterEach(() => env.stop());

async function lobby(options: GameServerOptions = {}, names = ["P2"]) {
  env = new TestEnv();
  await env.start({ reconnectGraceMs: 10_000, uploadStallMs: 300, syncTimeoutMs: 400, roundMediaWaitMs: 600, ...options });
  const host = await env.create("Host", { rounds: 4, timer: 3 });
  const others = [];
  for (const name of names) others.push(await env.join(host.pin, name));
  return [host, ...others] as [Session, ...Session[]];
}

const syncComplete = (s: Session) => s.socket.on("sync-media", () => s.socket.emit("sync-complete", { pin: s.pin }));
const ready = (s: Session, indexes: number[]) => s.socket.emit("media-ready", { pin: s.pin, indexes });

/** Plays the current round to its end, then its owner moves on. */
async function finishRound(players: Session[]) {
  const result = waitFor<any>(players[0].socket, "round-result");
  for (const p of players) p.socket.emit("submit-guess", { pin: p.pin, targetUser: players[0].playerId });
  const { actualOwnerId } = await result;
  players.find((p) => p.playerId === actualOwnerId)!.socket.emit("continue-game", { pin: players[0].pin });
}

describe("collecting media", () => {
  it("stops waiting for a phone that never uploads", async () => {
    const [host, p2] = await lobby();
    await env.setPool(host, 2);
    await env.setPool(p2, 2, { respondToUploads: false });
    const sync = waitFor<any>(host.socket, "sync-media", 2000);
    host.socket.emit("prepare-game", { pin: host.pin });
    expect((await sync).media).toHaveLength(2);
  });

  it("keeps waiting for a slow phone that is making progress", async () => {
    const [host, p2] = await lobby();
    await env.setPool(host, 2);
    await env.setPool(p2, 2, { respondToUploads: false });
    p2.socket.on("upload-request", async ({ items }: { items: string[] }) => {
      const done = [];
      for (const id of items) {
        await sleep(200); // 400 ms in all: longer than the stall limit
        done.push({ id, filename: (await env.upload(p2.uploadToken)).body.filename });
      }
      p2.socket.emit("uploads-complete", { pin: p2.pin, items: done });
    });
    const sync = waitFor<any>(host.socket, "sync-media", 3000);
    host.socket.emit("prepare-game", { pin: host.pin });
    expect((await sync).media).toHaveLength(4);
  });

  it("counts an identified upload even if uploads-complete never arrives", async () => {
    const [host, p2] = await lobby({ uploadStallMs: 5000 });
    await env.setPool(host, 2);
    await env.setPool(p2, 2, { respondToUploads: false });
    p2.socket.on("upload-request", async ({ items }: { items: string[] }) => {
      for (const id of items) {
        const form = new FormData();
        form.append("media", new Blob([Buffer.concat([Buffer.from("MRE1"), Buffer.alloc(256, 7)])]), "file");
        await fetch(`${env.url}/upload`, { method: "POST", body: form, headers: { "x-upload-token": p2.uploadToken, "x-media-id": id } });
      }
    });
    const sync = waitFor<any>(host.socket, "sync-media", 2000);
    host.socket.emit("prepare-game", { pin: host.pin });
    expect((await sync).media).toHaveLength(4);
  });
});

describe("starting the game", () => {
  it("doesn't wait a second time for a phone that never uploaded", async () => {
    const [host, p2] = await lobby({ syncTimeoutMs: 5000 });
    await env.setPool(host, 2);
    await env.setPool(p2, 2, { respondToUploads: false });
    syncComplete(host);
    const rounds = [host, p2].map((p) => waitFor<any>(p.socket, "new-round", 2500));
    host.socket.emit("prepare-game", { pin: host.pin });
    const [a, b] = await Promise.all(rounds);
    expect(a.mediaData.index).toBe(b.mediaData.index);
  });

  it("starts without a frozen phone, which still gets the first round", async () => {
    const [host, p2] = await lobby();
    await env.setPool(host, 2);
    await env.setPool(p2, 2);
    syncComplete(host); // p2 never says it's done
    const rounds = [host, p2].map((p) => waitFor<any>(p.socket, "new-round", 2500));
    host.socket.emit("prepare-game", { pin: host.pin });
    const [a, b] = await Promise.all(rounds);
    expect(a.mediaData.index).toBe(b.mediaData.index);
  });

  it("brings a phone that lost its connection during the start into the game", async () => {
    const [host, p2] = await lobby();
    await env.setPool(host, 2);
    await env.setPool(p2, 2);
    syncComplete(host);
    p2.socket.on("sync-media", () => p2.socket.close());
    const round = waitFor<any>(host.socket, "new-round", 2500);
    host.socket.emit("prepare-game", { pin: host.pin });
    const { mediaData } = await round;

    const fresh = await env.connect();
    const started = waitFor(fresh, "game-started");
    const replay = waitFor<any>(fresh, "new-round");
    fresh.emit("resume-session", { pin: p2.pin, playerId: p2.playerId, resumeToken: p2.resumeToken });
    await started; // what makes the app leave the lobby
    expect((await replay).mediaData.index).toBe(mediaData.index);
  });
});

describe("same photo on every phone", () => {
  async function playing(options: GameServerOptions = {}) {
    const [host, p2] = await lobby(options);
    await env.setPool(host, 2);
    await env.setPool(p2, 2);
    for (const p of [host, p2]) p.socket.on("sync-media", () => ready(p, [0]));
    await env.startGame(host, [host, p2]);
    return [host, p2] as [Session, Session];
  }

  it("holds a round until every phone has its photo", async () => {
    const [host, p2] = await playing({ roundMediaWaitMs: 5000 });
    ready(host, [1]);
    await finishRound([host, p2]);
    expect(await arrives(host.socket, "new-round", 400)).toBe(false);
    const rounds = [host, p2].map((p) => waitFor<any>(p.socket, "new-round"));
    ready(p2, [1]);
    const [a, b] = await Promise.all(rounds);
    expect([a.round, a.mediaData.index, b.mediaData.index]).toEqual([2, 1, 1]);
  });

  it("doesn't hold it for more than the limit", async () => {
    const [host, p2] = await playing();
    ready(host, [1]);
    await finishRound([host, p2]);
    expect((await waitFor<any>(host.socket, "new-round", 1500)).round).toBe(2);
  });

  it("stops holding it when the late phone goes offline", async () => {
    const [host, p2] = await playing({ roundMediaWaitMs: 5000 });
    ready(host, [1]);
    await finishRound([host, p2]);
    await sleep(100);
    const round = waitFor<any>(host.socket, "new-round", 1500);
    p2.socket.close();
    expect((await round).round).toBe(2);
  });

  it("doesn't wait for older apps that never report their media", async () => {
    const [host, p2] = await lobby({ roundMediaWaitMs: 5000 });
    await env.setPool(host, 2);
    await env.setPool(p2, 2);
    host.socket.on("sync-media", () => ready(host, [0, 1, 2, 3]));
    await env.startGame(host, [host, p2]);
    const round = waitFor<any>(p2.socket, "new-round", 1000);
    await finishRound([host, p2]);
    expect((await round).round).toBe(2);
  });
});
