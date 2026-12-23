import { useSelectionScreenLogic } from "./useSelectionScreenLogic";

const stay = () => {};

/** Blind mode in the lobby: draws and confirms this player's photos without ever showing them. */
export function BlindSelection({ isHost, pin }: { isHost: boolean; pin: string }) {
  useSelectionScreenLogic({ isHost: isHost ? "true" : "false", pin }, stay);
  return null;
}
