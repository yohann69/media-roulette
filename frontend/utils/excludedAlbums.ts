import { getStoredItem, setStoredItem, STORAGE_KEYS } from "./storage";

export async function loadExcludedAlbums(): Promise<Set<string>> {
  try {
    const raw = await getStoredItem(STORAGE_KEYS.excludedAlbums);
    if (!raw) return new Set();
    return new Set(JSON.parse(raw) as string[]);
  } catch (error) {
    console.error("Failed to load excluded albums", error);
    return new Set();
  }
}

export async function saveExcludedAlbums(ids: Set<string>): Promise<void> {
  try {
    await setStoredItem(STORAGE_KEYS.excludedAlbums, JSON.stringify(Array.from(ids)));
  } catch (error) {
    console.error("Failed to save excluded albums", error);
  }
}

/**
 * Chat apps that fill the library with what others sent. Their albums stay out of the game
 * unless the player allows them: those photos are rarely theirs, and often private.
 */
export const CHAT_APPS = ["WhatsApp", "Telegram"] as const;
export type ChatApp = (typeof CHAT_APPS)[number];

/** The chat app an album belongs to ("WhatsApp", "WhatsApp Business"…), if any. */
export function chatOf(albumTitle: string): ChatApp | undefined {
  return CHAT_APPS.find((app) => albumTitle.toLowerCase().includes(app.toLowerCase()));
}

export async function loadAllowedChats(): Promise<Set<ChatApp>> {
  try {
    const saved: string[] = JSON.parse((await getStoredItem(STORAGE_KEYS.allowedChats)) ?? "[]");
    return new Set(CHAT_APPS.filter((app) => saved.includes(app)));
  } catch (error) {
    console.error("Failed to load allowed chat apps", error);
    return new Set();
  }
}

export async function saveAllowedChats(chats: Set<ChatApp>): Promise<void> {
  try {
    await setStoredItem(STORAGE_KEYS.allowedChats, JSON.stringify(Array.from(chats)));
  } catch (error) {
    console.error("Failed to save allowed chat apps", error);
  }
}
