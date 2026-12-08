import fs from "node:fs";
import type { IncomingHttpHeaders } from "node:http";

/**
 * Abuse limits. The game needs little: a party is a handful of phones, so these
 * caps are far above normal use and only stop someone trying to exhaust the
 * server (memory, sockets, disk) with scripted clients.
 */
export const ABUSE_LIMITS = {
  /** Rooms open at once on this server. */
  maxRooms: Number(process.env.MAX_ROOMS) || 2000,
  /** Players in one room (the vote screen is built for a party, not a stadium). */
  maxPlayersPerRoom: 16,
  /** Open connections from one IP address (a party behind one Wi-Fi shares an IP). */
  maxSocketsPerIp: Number(process.env.MAX_SOCKETS_PER_IP) || 40,
  /** Open connections in total. */
  maxSockets: Number(process.env.MAX_SOCKETS) || 10_000,
  /** Largest Socket.IO message accepted (the biggest real one is a few KB). */
  maxMessageBytes: 32 * 1024,
  /** Uploads are refused when the disk has less free space than this. */
  minFreeDiskBytes: 1024 * 1024 * 1024,
  /** Extra uploads allowed per player beyond the media requested from them (retries). */
  uploadRetryMargin: 2,
};

/**
 * Which request header carries the client's real IP address. It must be one the
 * hosting proxy sets itself (a client-supplied X-Forwarded-For can be forged,
 * which would bypass every per-IP limit).
 * - On Railway: X-Real-IP, set by Railway's edge.
 * - Elsewhere: CLIENT_IP_HEADER (e.g. cf-connecting-ip behind Cloudflare), or the
 *   TCP address when the server is reached directly.
 */
const CLIENT_IP_HEADER = (
  process.env.CLIENT_IP_HEADER || (process.env.RAILWAY_ENVIRONMENT ? "x-real-ip" : "")
).toLowerCase();

export function clientIp(headers: IncomingHttpHeaders, remoteAddress: string | undefined): string {
  if (CLIENT_IP_HEADER) {
    const value = headers[CLIENT_IP_HEADER];
    const ip = (Array.isArray(value) ? value[0] : value)?.split(",")[0]?.trim();
    if (ip) return ip;
  }
  return remoteAddress || "unknown";
}

/**
 * Removes characters that can disguise text: control characters, zero-width
 * characters and bidirectional overrides (which can make "Alex" display as
 * another player's name, or reverse a caption).
 */
const INVISIBLE_OR_CONTROL = /[\u0000-\u001F\u007F-\u009F­͏؜ᅟᅠ឴឵᠎​-‏‪-‮⁠-⁯ㅤ︀-️﻿ﾠ]/g;

export function cleanText(text: string): string {
  return text.normalize("NFC").replace(/\s+/g, " ").replace(INVISIBLE_OR_CONTROL, "").trim();
}

/** Free space on the disk holding `dir`, or Infinity if it can't be read. */
export function freeDiskBytes(dir: string): number {
  try {
    const stats = fs.statfsSync(dir);
    return stats.bavail * stats.bsize;
  } catch {
    return Infinity;
  }
}

/** Counts open connections per IP address and in total. */
export class ConnectionLimiter {
  private perIp = new Map<string, number>();
  private total = 0;

  /** Registers a connection if the limits allow it. */
  tryAdd(ip: string): boolean {
    const current = this.perIp.get(ip) ?? 0;
    if (current >= ABUSE_LIMITS.maxSocketsPerIp || this.total >= ABUSE_LIMITS.maxSockets) return false;
    this.perIp.set(ip, current + 1);
    this.total += 1;
    return true;
  }

  remove(ip: string) {
    const current = this.perIp.get(ip) ?? 0;
    if (current <= 1) this.perIp.delete(ip);
    else this.perIp.set(ip, current - 1);
    this.total = Math.max(0, this.total - 1);
  }
}
