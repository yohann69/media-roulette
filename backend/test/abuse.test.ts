import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { io as ioClient } from "socket.io-client";
import { ABUSE_LIMITS, cleanText } from "../src/security.js";
import { sleep, TestEnv, waitFor } from "./helpers.js";

let env: TestEnv;
const saved = { ...ABUSE_LIMITS };

beforeEach(async () => {
  env = new TestEnv();
  await env.start();
});

afterEach(async () => {
  Object.assign(ABUSE_LIMITS, saved);
  await env.stop();
});

describe("abuse limits", () => {
  it("caps open connections per IP address", async () => {
    ABUSE_LIMITS.maxSocketsPerIp = 3;
    const ok = await Promise.all([env.connect(), env.connect(), env.connect()]);
    expect(ok.every((s) => s.connected)).toBe(true);

    const extra = ioClient(env.url, { transports: ["websocket"], forceNew: true, reconnection: false });
    const error = await waitFor<Error>(extra, "connect_error");
    expect(error.message).toBe("Too many connections");
    extra.close();

    // A slot frees up when a connection closes.
    ok[0].close();
    await sleep(100);
    const again = await env.connect();
    expect(again.connected).toBe(true);
  });

  it("refuses new players once a room is full", async () => {
    ABUSE_LIMITS.maxPlayersPerRoom = 2;
    const host = await env.create();
    await env.join(host.pin, "P2");
    const socket = await env.connect();
    socket.emit("join-game", { pin: host.pin, playerName: "P3" });
    expect((await waitFor<any>(socket, "join-error")).message).toBe("Room is full");
  });

  it("refuses new rooms once the server holds the maximum", async () => {
    ABUSE_LIMITS.maxRooms = 1;
    await env.create();
    const socket = await env.connect();
    socket.emit("create-game", { hostName: "Second" });
    expect((await waitFor<any>(socket, "error")).message).toMatch(/busy/);
  });

  it("drops oversized messages", async () => {
    const socket = await env.connect();
    const closed = waitFor(socket, "disconnect");
    socket.emit("create-game", { hostName: "x".repeat(64 * 1024) });
    await closed;
  });

  it("ignores a forged X-Forwarded-For when limiting by IP", async () => {
    // Each attempt claims a different address; they all still count for one IP.
    let refused = 0;
    for (let i = 0; i < 35; i++) {
      const socket = ioClient(env.url, {
        transports: ["websocket"],
        forceNew: true,
        reconnection: false,
        extraHeaders: { "x-forwarded-for": `10.0.0.${i}` },
      });
      await waitFor(socket, "connect");
      socket.emit("join-game", { pin: "999999", playerName: "Bot" });
      const answer = await waitFor<any>(socket, "join-error");
      if (/Too many attempts/.test(answer.message)) refused++;
      socket.close();
    }
    expect(refused).toBeGreaterThan(0);
  });
});

describe("text cleaning", () => {
  it("removes invisible and direction-changing characters from names and captions", () => {
    expect(cleanText("Al​ex")).toBe("Alex");
    expect(cleanText("‮xela")).toBe("xela");
    expect(cleanText("  two\n\nlines\t")).toBe("two lines");
    expect(cleanText("\u0000\u0007")).toBe("");
  });

  it("never lets a blank name through", async () => {
    const socket = await env.connect();
    socket.emit("create-game", { hostName: "​​" });
    const created = await waitFor<any>(socket, "game-created");
    expect(created.room.players[0].name).toBe("Player");
  });
});
