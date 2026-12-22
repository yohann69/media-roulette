import { downloadAndDecrypt } from "./gameMedia";

/**
 * Downloads the game's media in round order, a few at a time, while the game
 * plays. The game can start as soon as the first rounds are on the phone; the
 * rest arrives in the background, and a media that a round needs right now
 * skips the queue. Failed downloads are retried.
 */

export interface SyncItem {
  index: number;
  filename: string;
  mediaType: "photo" | "video";
}

export interface SyncContext {
  serverUrl: string;
  pin: string;
  token: string;
  roomKey: Uint8Array;
  /** Our own media: already on the phone, never downloaded. */
  ownUri: (filename: string) => string | undefined;
  /** Called each time a media is ready to play. */
  onMedia: (index: number, uri: string) => void;
}

/**
 * Rounds that must be on the phone before the game may start. One is enough: the
 * next ones download during the round, and the server holds a round until every
 * phone has its media.
 */
export const MEDIA_NEEDED_TO_START = 1;
const CONCURRENCY = 4;
const RETRY_DELAYS_MS = [400, 1500, 4000];

interface Sync {
  ctx: SyncContext;
  items: SyncItem[];
  uris: Map<number, string>;
  pending: Map<number, Promise<string | null>>;
  next: number;
  stopped: boolean;
  ready: Promise<void>;
}

let current: Sync | null = null;

const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

function fetchItem(sync: Sync, item: SyncItem): Promise<string | null> {
  const existing = sync.pending.get(item.index);
  if (existing) return existing;
  const done = sync.uris.get(item.index);
  if (done) return Promise.resolve(done);

  const task = (async () => {
    const own = sync.ctx.ownUri(item.filename);
    if (own) return own;
    for (let attempt = 0; ; attempt++) {
      if (sync.stopped) return null;
      try {
        return await downloadAndDecrypt({
          url: `${sync.ctx.serverUrl}/media/${sync.ctx.pin}/${item.filename}`,
          token: sync.ctx.token,
          roomKey: sync.ctx.roomKey,
          pin: sync.ctx.pin,
          index: item.index,
          mediaType: item.mediaType,
        });
      } catch (error) {
        if (attempt >= RETRY_DELAYS_MS.length) {
          console.error("Failed to get media", item.filename, error);
          return null;
        }
        await sleep(RETRY_DELAYS_MS[attempt]);
      }
    }
  })().then((uri) => {
    if (sync.stopped) return null;
    if (uri) {
      sync.uris.set(item.index, uri);
      sync.ctx.onMedia(item.index, uri);
    }
    sync.pending.delete(item.index);
    return uri;
  });
  sync.pending.set(item.index, task);
  return task;
}

/**
 * Starts downloading a game's media (again for the same game, it keeps the
 * download already running). Resolves once the first rounds are ready.
 */
export function startMediaSync(ctx: SyncContext, media: SyncItem[]): Promise<void> {
  if (current && !current.stopped && current.ctx.pin === ctx.pin) return current.ready;
  stopMediaSync();

  const items = [...media].sort((a, b) => a.index - b.index);
  const sync: Sync = { ctx, items, uris: new Map(), pending: new Map(), next: 0, stopped: false, ready: Promise.resolve() };
  current = sync;

  const worker = async () => {
    while (!sync.stopped && sync.next < items.length) {
      await fetchItem(sync, items[sync.next++]);
    }
  };
  // The first rounds download on their own, so on a slow connection they get all
  // the bandwidth and the game starts sooner; the other downloads join after.
  for (let i = 0; i < Math.min(MEDIA_NEEDED_TO_START, items.length); i++) worker();
  sync.ready = Promise.all(items.slice(0, MEDIA_NEEDED_TO_START).map((item) => fetchItem(sync, item))).then(() => {});
  sync.ready.then(() => {
    for (let i = MEDIA_NEEDED_TO_START; i < CONCURRENCY; i++) worker();
  });
  return sync.ready;
}

/** Indexes of the media this phone can show, for the game being downloaded. */
export function readyMedia(): number[] {
  return current && !current.stopped ? [...current.uris.keys()] : [];
}

/** The media of a round: right away if it's on the phone, otherwise downloaded first. */
export function ensureMedia(index: number): Promise<string | null> {
  const sync = current;
  const item = sync?.items.find((i) => i.index === index);
  if (!sync || sync.stopped || !item) return Promise.resolve(null);
  return fetchItem(sync, item);
}

export function stopMediaSync() {
  if (current) current.stopped = true;
  current = null;
}
