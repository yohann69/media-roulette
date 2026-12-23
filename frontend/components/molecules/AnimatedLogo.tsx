import { useEffect, useRef } from "react";
import { Animated, Easing, StyleSheet, View } from "react-native";
import { SvgXml } from "react-native-svg";
import { HUB, POINTER, WHEEL } from "./logoLayers";

type GameMode = "Photo" | "Video" | "Mix" | "Blind" | "TimeMachine" | "SlowReveal" | "Caption" | "initial" | "random";

interface AnimatedLogoProps {
  targetMode?: GameMode;
  size?: number;
}

/** Wheel rotation that puts a mode's segment (photo, video or mix) under the pointer. */
const PHOTO = -30;
const VIDEO = -90;
const MIX = -150;
const SEGMENT = 60;

const TARGET_ANGLES: Record<GameMode, number | null> = {
  Photo: PHOTO,
  Video: VIDEO,
  Mix: MIX,
  Blind: null, // Doesn't spin
  TimeMachine: PHOTO, // Photo games land on the photo segment
  SlowReveal: PHOTO,
  Caption: PHOTO,
  initial: 0, // Between two segments
  random: null,
};

const SPINS = 3;
const SPIN_MS = 3000;

/**
 * The logo as a wheel that spins to a game mode. Its three layers are drawn once and
 * moved by the native driver, so it stays smooth whatever else the app is doing.
 */
export function AnimatedLogo({ targetMode, size = 280 }: AnimatedLogoProps) {
  const rotation = useRef(new Animated.Value(0)).current;
  /** Where the wheel is, or will be when the current spin ends. */
  const angle = useRef(0);
  const lastTarget = useRef<GameMode | undefined>(undefined);

  useEffect(() => {
    if (targetMode === undefined || targetMode === "Blind") return;
    if (lastTarget.current === targetMode && targetMode !== "random") return;
    lastTarget.current = targetMode;

    const target = targetMode === "random" ? [PHOTO, VIDEO, MIX][Math.floor(Math.random() * 3)] : TARGET_ANGLES[targetMode] ?? 0;
    const ahead = (((target - angle.current) % 360) + 360) % 360 || 360;
    angle.current += SPINS * 360 + ahead;
    Animated.timing(rotation, {
      toValue: angle.current,
      duration: SPIN_MS,
      easing: Easing.bezier(0.2, 0.8, 0.2, 1), // Realistic deceleration
      useNativeDriver: true,
    }).start();
  }, [targetMode, rotation]);

  const spin = rotation.interpolate({ inputRange: [0, 360], outputRange: ["0deg", "360deg"] });
  // Each segment going by pushes the pointer aside, then lets it fall back.
  const kick = Animated.modulo(rotation, SEGMENT).interpolate({
    inputRange: [0, 6, 22, SEGMENT],
    outputRange: ["0deg", "-13deg", "0deg", "0deg"],
  });

  return (
    <View style={{ width: size, height: size }}>
      <Animated.View style={{ transform: [{ rotate: spin }] }}>
        <SvgXml xml={WHEEL} width={size} height={size} />
      </Animated.View>
      <View style={StyleSheet.absoluteFill}>
        <SvgXml xml={HUB} width={size} height={size} />
      </View>
      <Animated.View style={[StyleSheet.absoluteFill, { transformOrigin: ["50%", "9%", 0], transform: [{ rotate: kick }] }]}>
        <SvgXml xml={POINTER} width={size} height={size} />
      </Animated.View>
    </View>
  );
}
