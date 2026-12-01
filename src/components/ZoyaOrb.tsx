import { useEffect, useRef } from "react";
import type { AnimeExpression } from "../utils/companion";

export type OrbState = "idle" | "listening" | "thinking" | "speaking" | "error";

export const ZOYA_AVATAR_SRC = "/assets/aistudio/file_0000000047bc81f8a1a77eab1fe5f902_f3982dd8.png";

interface ZoyaOrbProps {
  state: OrbState;
  audioLevel: number;
  isWakeGreeting?: boolean;
  expression?: AnimeExpression;
}

// Measured facial & upper-body landmarks (normalized 0..1) on 941x1672 HD Zoya anime portrait
const FACE_TILT_RAD = 0.101; // ~5.8 deg clockwise head tilt
const LANDMARKS = {
  focusX: 0.5,
  focusY: 0.16,
  bodyPivotX: 0.52,
  bodyPivotY: 0.65,
  leftEye: { x: 0.435, y: 0.211, rx: 0.052, ry: 0.02 },
  rightEye: { x: 0.592, y: 0.221, rx: 0.052, ry: 0.021 },
  mouth: { x: 0.488, y: 0.303, halfW: 0.036 },
  cheekL: { x: 0.405, y: 0.258 },
  cheekR: { x: 0.585, y: 0.27 },
} as const;

export function ZoyaOrb({
  state,
  audioLevel,
  isWakeGreeting = false,
  expression = "neutral",
}: ZoyaOrbProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const sizeRef = useRef<{ width: number; height: number }>({ width: 960, height: 720 });
  const stateRef = useRef<OrbState>(state);
  const levelRef = useRef<number>(audioLevel);
  const wakeRef = useRef<boolean>(isWakeGreeting);
  const exprRef = useRef<AnimeExpression>(expression);
  const imgRef = useRef<HTMLImageElement | null>(null);
  const imgLoadedRef = useRef<boolean>(false);

  stateRef.current = state;
  levelRef.current = audioLevel;
  wakeRef.current = isWakeGreeting;
  exprRef.current = expression;

  useEffect(() => {
    const img = new Image();
    img.decoding = "async";
    img.src = ZOYA_AVATAR_SRC;
    img.onload = () => {
      imgRef.current = img;
      imgLoadedRef.current = true;
    };
    if (img.complete && img.naturalWidth > 0) {
      imgRef.current = img;
      imgLoadedRef.current = true;
    }
  }, []);

  useEffect(() => {
    const container = containerRef.current;
    if (!container) return;

    const updateBounds = () => {
      const rect = container.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) {
        sizeRef.current = { width: rect.width, height: rect.height };
      }
    };
    updateBounds();

    if (typeof ResizeObserver === "undefined") {
      window.addEventListener("resize", updateBounds);
      return () => window.removeEventListener("resize", updateBounds);
    }

    const observer = new ResizeObserver(updateBounds);
    observer.observe(container);
    return () => observer.disconnect();
  }, []);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext("2d");
    if (!ctx) return;

    const prefersReducedMotion =
      typeof window !== "undefined" &&
      window.matchMedia("(prefers-reduced-motion: reduce)").matches;

    let animId = 0;
    let smoothLevel = 0;
    let smoothMouth = 0;
    let smoothSmile = 0.25;
    let prevState: OrbState = stateRef.current;
    let prevWake = wakeRef.current;

    // Natural blink scheduler
    let nextBlinkAt = performance.now() + 2200;
    let blinkStartAt = -1;
    let doubleBlinkPending = false;
    const BLINK_DURATION_MS = 155;

    const triggerBlink = (now: number) => {
      if (blinkStartAt < 0) {
        blinkStartAt = now;
      }
    };

    const drawEyelidBlink = (
      eyeX: number,
      eyeY: number,
      rx: number,
      ry: number,
      blinkProgress: number
    ) => {
      if (blinkProgress <= 0.02) return;
      ctx.save();
      ctx.translate(eyeX, eyeY);
      ctx.rotate(FACE_TILT_RAD);

      ctx.beginPath();
      ctx.ellipse(0, 0, rx, ry * 1.18, 0, 0, Math.PI * 2);
      ctx.clip();

      const lidHeight = ry * 2.36 * blinkProgress;
      const lidGrad = ctx.createLinearGradient(0, -ry * 1.2, 0, -ry * 1.2 + lidHeight);
      lidGrad.addColorStop(0, "rgba(252, 227, 218, 0.97)");
      lidGrad.addColorStop(0.75, "rgba(244, 203, 192, 0.98)");
      lidGrad.addColorStop(1, "rgba(217, 167, 159, 0.99)");

      ctx.fillStyle = lidGrad;
      ctx.fillRect(-rx * 1.25, -ry * 1.3, rx * 2.5, lidHeight);

      const lashY = -ry * 1.12 + lidHeight * 0.93;
      ctx.strokeStyle = "rgba(38, 28, 34, 0.92)";
      ctx.lineWidth = Math.max(1.8, rx * 0.16);
      ctx.lineCap = "round";
      ctx.beginPath();
      ctx.moveTo(-rx * 0.92, lashY - ry * 0.08);
      ctx.quadraticCurveTo(0, lashY + ry * 0.22 * blinkProgress, rx * 0.92, lashY - ry * 0.05);
      ctx.stroke();

      ctx.restore();
    };

    const render = (now: number) => {
      const { width: viewW, height: viewH } = sizeRef.current;
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      const targetPxW = Math.max(1, Math.round(viewW * dpr));
      const targetPxH = Math.max(1, Math.round(viewH * dpr));
      if (canvas.width !== targetPxW || canvas.height !== targetPxH) {
        canvas.width = targetPxW;
        canvas.height = targetPxH;
      }

      ctx.save();
      ctx.scale(dpr, dpr);
      ctx.clearRect(0, 0, viewW, viewH);
      ctx.fillStyle = "#0A0D16";
      ctx.fillRect(0, 0, viewW, viewH);

      const currentState = stateRef.current;
      const isWake = wakeRef.current;
      const currentExpr = exprRef.current;
      const targetLevel = Math.max(0, Math.min(1, levelRef.current));
      smoothLevel += (targetLevel - smoothLevel) * 0.28;

      if (currentState !== prevState) {
        if (currentState === "listening" || currentState === "speaking") {
          triggerBlink(now);
        }
        prevState = currentState;
      }
      if (isWake && !prevWake) {
        triggerBlink(now);
      }
      prevWake = isWake;

      // Update blink envelope
      let blinkProgress = 0;
      if (!prefersReducedMotion) {
        if (blinkStartAt < 0 && now >= nextBlinkAt) {
          blinkStartAt = now;
          doubleBlinkPending = Math.random() < 0.22;
        }
        if (blinkStartAt >= 0) {
          const elapsed = now - blinkStartAt;
          if (elapsed >= BLINK_DURATION_MS) {
            blinkStartAt = -1;
            if (doubleBlinkPending) {
              doubleBlinkPending = false;
              nextBlinkAt = now + 110;
            } else {
              nextBlinkAt = now + 2800 + Math.random() * 1900;
            }
          } else {
            blinkProgress = Math.sin((elapsed / BLINK_DURATION_MS) * Math.PI);
          }
        }
      }

      const t = now * 0.001;
      const breath = prefersReducedMotion
        ? 0.5
        : (Math.sin(t * (currentState === "speaking" ? 3.2 : 1.5)) + 1) * 0.5;

      // Audio-driven lip-sync mouth aperture (strictly closed when not speaking)
      const syllableMod =
        currentState === "speaking" && !prefersReducedMotion
          ? 0.78 + 0.22 * Math.sin(t * 17.5) * Math.cos(t * 9.3)
          : 0;
      const targetMouth =
        currentState === "speaking"
          ? Math.min(1, Math.max(0, (smoothLevel * 1.15 - 0.04) * syllableMod))
          : 0;
      smoothMouth += (targetMouth - smoothMouth) * 0.42;

      const exprSmileBoost =
        currentExpr === "celebrating"
          ? 0.96
          : currentExpr === "happy" || currentExpr === "playful"
            ? 0.84
            : currentExpr === "caring"
              ? 0.62
              : 0.25;
      const targetSmile = isWake
        ? 0.96
        : currentState === "speaking"
          ? Math.max(0.68, exprSmileBoost)
          : currentState === "listening"
            ? 0.48
            : exprSmileBoost;
      smoothSmile += (targetSmile - smoothSmile) * 0.08;

      const img = imgRef.current;
      if (img && imgLoadedRef.current && img.naturalWidth > 0) {
        // CenterCrop scaling with slight 2.5% overscan so breathing/sway never shows edges
        const coverScale =
          Math.max(viewW / img.naturalWidth, viewH / img.naturalHeight) * 1.025;
        const drawW = img.naturalWidth * coverScale;
        const drawH = img.naturalHeight * coverScale;
        const baseLeft = (viewW - drawW) * LANDMARKS.focusX;
        const baseTop = (viewH - drawH) * LANDMARKS.focusY;

        // Gentle breathing & optional greeting/happy hand-wave sway (zero circular effects)
        let swayDeg = 0;
        let breathShiftY = 0;
        let breathScale = 1;
        if (!prefersReducedMotion) {
          const waveActive =
            isWake ||
            currentExpr === "celebrating" ||
            currentExpr === "happy" ||
            currentExpr === "playful";
          const waveAmp = isWake || currentExpr === "celebrating" ? 0.95 : waveActive ? 0.55 : 0.28;
          const stateTilt =
            currentState === "listening"
              ? -0.65
              : currentState === "thinking"
                ? 0.55
                : currentState === "speaking"
                  ? Math.sin(t * 4.5) * (0.4 + smoothMouth * 0.6)
                  : 0;
          swayDeg = Math.sin(t * 2.2) * waveAmp + stateTilt;
          breathShiftY = -(breath - 0.5) * (viewH * 0.0045);
          breathScale = 1 + (breath - 0.5) * 0.011 + (currentState === "speaking" ? smoothMouth * 0.008 : 0);
        }

        const pivotX = baseLeft + drawW * LANDMARKS.bodyPivotX;
        const pivotY = baseTop + drawH * LANDMARKS.bodyPivotY;

        ctx.save();
        ctx.translate(pivotX, pivotY + breathShiftY);
        ctx.rotate((swayDeg * Math.PI) / 180);
        ctx.scale(breathScale, breathScale);
        ctx.translate(-pivotX, -pivotY);

        // Layer 1: Full-screen anime character portrait
        ctx.drawImage(img, baseLeft, baseTop, drawW, drawH);

        // Layer 2: Soft facial expression cheek warmth
        if (smoothSmile > 0.25) {
          const blushAlpha = Math.min(0.09, (smoothSmile - 0.25) * 0.12);
          for (const cheek of [LANDMARKS.cheekL, LANDMARKS.cheekR]) {
            const chX = baseLeft + drawW * cheek.x;
            const chY = baseTop + drawH * cheek.y;
            const chR = drawW * 0.05;
            const blush = ctx.createRadialGradient(chX, chY, 0, chX, chY, chR);
            blush.addColorStop(0, `rgba(244, 114, 182, ${blushAlpha})`);
            blush.addColorStop(1, "rgba(244, 114, 182, 0)");
            ctx.fillStyle = blush;
            ctx.beginPath();
            ctx.arc(chX, chY, chR, 0, Math.PI * 2);
            ctx.fill();
          }
        }

        // Layer 3: Audio-driven lip-sync while speaking (preserves natural smile when idle)
        if (smoothMouth > 0.025) {
          const mX = baseLeft + drawW * LANDMARKS.mouth.x;
          const mY = baseTop + drawH * LANDMARKS.mouth.y;
          const widthMod = 0.88 + 0.18 * (0.5 + 0.5 * Math.sin(t * 12.2));
          const cavHalfW = drawW * LANDMARKS.mouth.halfW * widthMod;
          const cavHalfH = drawH * (0.008 + smoothMouth * 0.011);
          const jawShift = drawH * (smoothMouth - 0.38) * 0.014;

          ctx.save();
          ctx.translate(mX, mY + cavHalfH * 0.12);
          ctx.rotate(FACE_TILT_RAD);

          ctx.beginPath();
          ctx.moveTo(-cavHalfW, 0);
          ctx.quadraticCurveTo(0, -cavHalfH * 0.58, cavHalfW, 0);
          ctx.quadraticCurveTo(0, cavHalfH * 1.32, -cavHalfW, 0);
          ctx.closePath();
          ctx.clip();

          const cavityGrad = ctx.createRadialGradient(0, 0, 1, 0, 0, cavHalfW * 1.15);
          cavityGrad.addColorStop(0, "#3A0F1E");
          cavityGrad.addColorStop(0.75, "#6B223B");
          cavityGrad.addColorStop(1, "#B8546E");
          ctx.fillStyle = cavityGrad;
          ctx.fillRect(-cavHalfW * 1.2, -cavHalfH * 1.2, cavHalfW * 2.4, cavHalfH * 2.8);

          const teethGrad = ctx.createLinearGradient(0, -cavHalfH * 0.55, 0, cavHalfH * 0.12);
          teethGrad.addColorStop(0, "rgba(250, 243, 242, 0.9)");
          teethGrad.addColorStop(1, "rgba(229, 207, 210, 0)");
          ctx.fillStyle = teethGrad;
          ctx.fillRect(-cavHalfW * 0.72, -cavHalfH * 0.6, cavHalfW * 1.44, cavHalfH * 0.75);
          ctx.restore();

          const dxJaw = -Math.sin(FACE_TILT_RAD) * jawShift;
          const dyJaw = Math.cos(FACE_TILT_RAD) * jawShift;

          ctx.save();
          ctx.translate(mX, mY);
          ctx.rotate(FACE_TILT_RAD);
          ctx.beginPath();
          ctx.moveTo(-drawW * 0.056, -drawH * 0.001 + jawShift * 0.2);
          ctx.quadraticCurveTo(
            0,
            drawH * 0.007 + jawShift * 0.5,
            drawW * 0.056,
            -drawH * 0.001 + jawShift * 0.2
          );
          ctx.bezierCurveTo(
            drawW * 0.068,
            drawH * 0.028 + jawShift,
            drawW * 0.036,
            drawH * 0.05 + jawShift,
            0,
            drawH * 0.053 + jawShift
          );
          ctx.bezierCurveTo(
            -drawW * 0.036,
            drawH * 0.05 + jawShift,
            -drawW * 0.068,
            drawH * 0.028 + jawShift,
            -drawW * 0.056,
            -drawH * 0.001 + jawShift * 0.2
          );
          ctx.closePath();
          ctx.clip();

          ctx.rotate(-FACE_TILT_RAD);
          ctx.translate(-mX, -mY);
          ctx.drawImage(img, baseLeft + dxJaw, baseTop + dyJaw, drawW, drawH);
          ctx.restore();
        }

        // Layer 4: Natural Eyelid Blinking
        if (blinkProgress > 0.02) {
          drawEyelidBlink(
            baseLeft + drawW * LANDMARKS.leftEye.x,
            baseTop + drawH * LANDMARKS.leftEye.y,
            drawW * LANDMARKS.leftEye.rx,
            drawH * LANDMARKS.leftEye.ry,
            blinkProgress
          );
          drawEyelidBlink(
            baseLeft + drawW * LANDMARKS.rightEye.x,
            baseTop + drawH * LANDMARKS.rightEye.y,
            drawW * LANDMARKS.rightEye.rx,
            drawH * LANDMARKS.rightEye.ry,
            blinkProgress
          );
        }

        ctx.restore();
      }

      ctx.restore();
      animId = requestAnimationFrame(render);
    };

    animId = requestAnimationFrame(render);
    return () => cancelAnimationFrame(animId);
  }, []);

  return (
    <div ref={containerRef} className="absolute inset-0 h-full w-full overflow-hidden">
      <canvas
        ref={canvasRef}
        role="img"
        aria-label={`ZOYA AI full-screen anime companion avatar (${state})`}
        className="block h-full w-full select-none"
      />
    </div>
  );
}
