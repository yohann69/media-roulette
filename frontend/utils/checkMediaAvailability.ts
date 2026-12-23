import { getPermissionsAsync, requestPermissionsAsync } from "expo-media-library";
import { loadExcludedAssetIds, queryCandidates } from "./fetchRandomMedia";

interface MediaAvailabilityResult {
  hasEnough: boolean;
  photoCount: number;
  videoCount: number;
  requiredPhotos: number;
  requiredVideos: number;
  /** True when the user only granted access to a subset of their library (iOS / Android 14+). */
  limitedAccess: boolean;
}

type Mode = "Photo" | "Video" | "Mix" | "Blind";

function requirements(mode: Mode) {
  // Mix needs a full selection grid in each phase (20 photos then 20 videos).
  return {
    requiredPhotos: mode === "Photo" || mode === "Blind" ? 10 : mode === "Mix" ? 20 : 0,
    requiredVideos: mode === "Video" ? 10 : mode === "Mix" ? 20 : 0,
  };
}

/**
 * Checks that the user has enough usable media for the selected game mode,
 * asking for library access if it hasn't been granted yet.
 */
export async function checkMediaAvailability(mode: Mode): Promise<MediaAvailabilityResult> {
  const { requiredPhotos, requiredVideos } = requirements(mode);
  const empty = { hasEnough: false, photoCount: 0, videoCount: 0, requiredPhotos, requiredVideos, limitedAccess: false };

  try {
    let permission = await getPermissionsAsync();
    if (permission.status !== "granted") {
      permission = await requestPermissionsAsync();
      if (permission.status !== "granted") return empty;
    }

    // Only what the game may really use counts. Without exclusions, a part of the library is enough to tell.
    const excluded = await loadExcludedAssetIds();
    const limit = excluded.size > 0 ? undefined : 500;
    const usable = async (kind: "photo" | "video") =>
      (await queryCandidates(kind, limit)).filter((item) => !excluded.has(item.id));
    const [photos, videos] = await Promise.all([
      requiredPhotos > 0 ? usable("photo") : [],
      requiredVideos > 0 ? usable("video") : [],
    ]);

    return {
      hasEnough: photos.length >= requiredPhotos && videos.length >= requiredVideos,
      photoCount: photos.length,
      videoCount: videos.length,
      requiredPhotos,
      requiredVideos,
      limitedAccess: permission.accessPrivileges === "limited",
    };
  } catch (error) {
    console.error("Error checking media availability:", error);
    return empty;
  }
}
