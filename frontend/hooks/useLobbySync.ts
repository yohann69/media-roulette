import { useState, useRef } from "react";
import { useRouter } from "expo-router";
import { File, UploadType } from "expo-file-system";
import { processInBatches } from "../utils/parallelProcessing";
import { encryptForUpload } from "../utils/gameMedia";
import { MEDIA_NEEDED_TO_START, type SyncItem } from "../utils/mediaSync";
import { useSocket, SOCKET_URL } from "../stores/useSocket";
import { useSocketEvent } from "./useSocketEvent";
import { useTranslation } from "./useTranslation";

/** An upload that hangs must not hold the whole game back. */
const UPLOAD_TIMEOUT_MS = 20_000;

async function uploadOnce(file: File, uploadToken: string, mediaId: string): Promise<string> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), UPLOAD_TIMEOUT_MS);
  try {
    const result = await file.upload(`${SOCKET_URL}/upload`, {
      httpMethod: "POST",
      uploadType: UploadType.MULTIPART,
      fieldName: "media",
      mimeType: "application/octet-stream",
      // The id lets the server count this item as soon as it arrives.
      headers: { "x-upload-token": uploadToken, "x-media-id": mediaId },
      // iOS defaults to a background session, which the system schedules when it
      // likes (often tens of seconds later) and which can fail outright. The game
      // is waiting on this upload right now, so send it straight away.
      sessionType: "foreground",
      signal: controller.signal,
    });
    if (result.status !== 200) throw new Error(`HTTP ${result.status}`);
    return (JSON.parse(result.body) as { filename: string }).filename;
  } finally {
    clearTimeout(timer);
  }
}

/** One retry: the server accepts a couple of extra uploads per player for this. */
async function uploadWithRetry(file: File, uploadToken: string, mediaId: string): Promise<string> {
  try {
    return await uploadOnce(file, uploadToken, mediaId);
  } catch (error) {
    console.warn("Upload failed, retrying", error);
    return uploadOnce(file, uploadToken, mediaId);
  }
}

interface UseLobbySyncParams {
  pin: string;
  isHost: boolean;
}

/**
 * Downloads the game's media when the host starts the game. The server starts
 * the first round by itself once every player has the media.
 */
export function useLobbySync({ pin, isHost }: UseLobbySyncParams) {
  const router = useRouter();
  const { t } = useTranslation();
  const notifySyncComplete = useSocket((s) => s.notifySyncComplete);

  const [isSyncing, setIsSyncing] = useState(false);
  const [syncProgress, setSyncProgress] = useState(0);
  const [syncStatus, setSyncStatus] = useState("");
  const [allReady, setAllReady] = useState(false);
  const [isStarting, setIsStarting] = useState(false);
  const syncInProgress = useRef(false);

  useSocketEvent("game-started", () => {
    router.replace({ pathname: "/game", params: { pin, isHost: isHost ? "true" : "false" } });
  });

  // The host started the game and some of our media was chosen: encrypt and
  // upload just those items. The rest of our selection never leaves the phone.
  useSocketEvent<{ items: string[] }>("upload-request", async ({ items }) => {
    setIsSyncing(true);
    setSyncProgress(0);
    setSyncStatus(t("lobby.preparingGame"));

    const { roomKey, uploadToken, preparedMedia, myUploads } = useSocket.getState();
    const done: Array<{ id: string; filename: string }> = [];
    if (!roomKey || !uploadToken) {
      console.warn("Can't share media yet: missing room key");
      useSocket.getState().socket?.emit("uploads-complete", { pin, items: done });
      return;
    }

    // Asked again after a reconnect: don't send twice what already arrived.
    const alreadySent = new Map([...myUploads].map(([filename, id]) => [id, filename]));

    let completed = 0;
    await processInBatches(
      items,
      async (id) => {
        const prepared = preparedMedia.get(id);
        if (!prepared) return;
        const sent = alreadySent.get(id);
        if (sent) {
          done.push({ id, filename: sent });
          return;
        }
        let encrypted: File | null = null;
        try {
          encrypted = await encryptForUpload(prepared.uri, roomKey, id);
          const filename = await uploadWithRetry(encrypted, uploadToken, id);
          myUploads.set(filename, id);
          done.push({ id, filename });
        } catch (error) {
          console.error("Failed to share media", id, error);
        } finally {
          encrypted?.delete();
          completed++;
          setSyncProgress(completed / items.length);
        }
      },
      4
    );
    useSocket.getState().socket?.emit("uploads-complete", { pin, items: done });
  });

  // The game's media is ready on the server: download it in round order. We're
  // ready to play once the first rounds are on the phone; the rest keeps
  // downloading during the game.
  useSocketEvent<{ media: SyncItem[] }>("sync-media", async ({ media }) => {
    if (syncInProgress.current) return;
    syncInProgress.current = true;
    setIsSyncing(true);
    setSyncProgress(0);
    setSyncStatus(t("lobby.syncingMedia"));

    const needed = Math.min(MEDIA_NEEDED_TO_START, media.length);
    const unsubscribe = useSocket.subscribe((s) => {
      const ready = media.filter((m) => m.index < needed && s.localMediaMap.has(m.index)).length;
      setSyncProgress(needed ? ready / needed : 1);
    });
    try {
      await useSocket.getState().syncGameMedia(pin, media);
      setSyncProgress(1);
      setSyncStatus(t("lobby.waitingForOthers"));
      await notifySyncComplete(pin);
    } catch (error) {
      console.error("Sync error:", error);
      setSyncStatus(t("common.error"));
    } finally {
      unsubscribe();
      syncInProgress.current = false;
    }
  });

  useSocketEvent("all-players-ready", () => {
    setAllReady(true);
    setIsSyncing(false);
    setSyncStatus(t("lobby.allReady"));
  });

  return {
    isSyncing,
    syncProgress,
    syncStatus,
    allReady,
    isStarting,
    setIsStarting,
    setSyncStatus,
  };
}
