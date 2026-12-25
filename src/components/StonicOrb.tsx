import { useEffect, useRef } from 'react';
import { Square } from 'lucide-react';
import type { OrbState } from '../types';

export type VoiceGenderType = 'female' | 'male';

interface StonicOrbProps {
  state: OrbState;
  size?: 'lg' | 'md' | 'sm';
  audioLevel?: number;
  voiceGender?: VoiceGenderType;
  onChangeVoiceGender?: (gender: VoiceGenderType) => void;
  showGenderToggle?: boolean;
  showTerminate?: boolean;
  onTerminate?: () => void;
  activeModuleLabel?: string;
}

interface BurstParticle {
  x: number;
  y: number;
  vx: number;
  vy: number;
  tx: number;
  ty: number;
  r: number;
  alpha: number;
  phase: number;
}

interface AmbientDust {
  x: number;
  y: number;
  vy: number;
  vx: number;
  r: number;
  alpha: number;
  phase: number;
}

/**
 * Tactile glowing emerald-green FEMALE | MALE segmented button pill
 * positioned directly beneath the live character.
 */
export function VoiceGenderToggle({
  value,
  onChange,
  compact = false,
}: {
  value: VoiceGenderType;
  onChange: (g: VoiceGenderType) => void;
  compact?: boolean;
}) {
  const isFemale = value !== 'male';
  return (
    <div
      role="group"
      aria-label="Select Voice Character"
      className={`relative inline-grid grid-cols-2 items-center p-1 rounded-full bg-[#050C0B]/95 border border-emerald-500/40 shadow-[0_6px_28px_rgba(0,0,0,0.65),inset_0_1px_0_rgba(110,231,183,0.16)] ${
        compact ? 'w-[196px] h-[38px]' : 'w-[228px] h-[44px]'
      }`}
    >
      {/* Sliding emerald-green active button pill */}
      <div
        aria-hidden="true"
        className={`pointer-events-none absolute top-1 bottom-1 w-[calc(50%-4px)] rounded-full bg-gradient-to-b from-emerald-400 via-emerald-500 to-teal-600 border border-emerald-200/80 shadow-[0_0_20px_rgba(16,185,129,0.65),inset_0_1px_1px_rgba(255,255,255,0.45)] transition-transform duration-300 ease-out ${
          isFemale ? 'left-1 translate-x-0' : 'left-1 translate-x-full'
        }`}
      />
      <button
        type="button"
        onClick={() => onChange('female')}
        aria-pressed={isFemale}
        className={`relative z-10 h-full rounded-full font-display font-bold tracking-widest uppercase transition-colors duration-200 cursor-pointer flex items-center justify-center ${
          compact ? 'text-[11px]' : 'text-xs'
        } ${isFemale ? 'text-[#02120B]' : 'text-emerald-200/65 hover:text-emerald-100'}`}
      >
        Female
      </button>
      <button
        type="button"
        onClick={() => onChange('male')}
        aria-pressed={!isFemale}
        className={`relative z-10 h-full rounded-full font-display font-bold tracking-widest uppercase transition-colors duration-200 cursor-pointer flex items-center justify-center ${
          compact ? 'text-[11px]' : 'text-xs'
        } ${!isFemale ? 'text-[#02120B]' : 'text-emerald-200/65 hover:text-emerald-100'}`}
      >
        Male
      </button>
    </div>
  );
}

/**
 * Exact video-matched animated Female & Male cyan-teal spirit companion
 * with real sparkling particle dissolve/reform morph animation on toggle.
 */
export function StonicOrb({
  state,
  size = 'lg',
  audioLevel = 0,
  voiceGender = 'female',
  onChangeVoiceGender,
  showGenderToggle = false,
  showTerminate = false,
  onTerminate,
  activeModuleLabel,
}: StonicOrbProps) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const stateRef = useRef<OrbState>(state);
  const levelRef = useRef<number>(audioLevel);
  const smoothLevelRef = useRef<number>(0);
  const genderRef = useRef<VoiceGenderType>(voiceGender);
  const prevGenderRef = useRef<VoiceGenderType>(voiceGender);
  const morphProgressRef = useRef<number>(1); // 0..1 (1 = settled)
  const femaleImgRef = useRef<HTMLImageElement | null>(null);
  const maleImgRef = useRef<HTMLImageElement | null>(null);

  useEffect(() => {
    stateRef.current = state;
  }, [state]);

  useEffect(() => {
    levelRef.current = audioLevel;
  }, [audioLevel]);

  useEffect(() => {
    if (genderRef.current !== voiceGender) {
      prevGenderRef.current = genderRef.current;
      genderRef.current = voiceGender;
      morphProgressRef.current = 0; // trigger sparkling dissolve-to-reform morph!
    }
  }, [voiceGender]);

  const widthPx = size === 'lg' ? 286 : size === 'md' ? 228 : 140;
  const heightPx = size === 'lg' ? 276 : size === 'md' ? 220 : 136;

  useEffect(() => {
    const fImg = new Image();
    fImg.src = '/assets/spirit-female.png';
    fImg.onload = () => {
      femaleImgRef.current = fImg;
    };
    const mImg = new Image();
    mImg.src = '/assets/spirit-male.png';
    mImg.onload = () => {
      maleImgRef.current = mImg;
    };
  }, []);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    const prefersReduced =
      typeof window !== 'undefined' &&
      window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;

    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    canvas.width = Math.round(widthPx * dpr);
    canvas.height = Math.round(heightPx * dpr);
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

    const dustCount = size === 'lg' ? 26 : size === 'md' ? 18 : 10;
    const ambientDust: AmbientDust[] = Array.from({ length: dustCount }, (_, i) => ({
      x: ((i * 73.13) % 100) / 100,
      y: ((i * 41.77) % 100) / 100,
      vy: 0.008 + (i % 4) * 0.004,
      vx: ((i % 7) - 3) * 0.0022,
      r: 0.8 + (i % 3) * 0.55,
      alpha: 0.2 + (i % 5) * 0.09,
      phase: i * 0.83,
    }));

    // Sparkling morph particles emitted during Male <-> Female switch
    const morphCount = 190;
    const morphParticles: BurstParticle[] = Array.from({ length: morphCount }, (_, i) => {
      const angle = (i * 2.39996) % (Math.PI * 2);
      const rad = 0.08 + ((i * 37.9) % 100) / 290;
      return {
        x: 0.5 + Math.cos(angle) * rad * 0.72,
        y: 0.46 + Math.sin(angle) * rad,
        vx: Math.cos(angle) * (0.14 + (i % 5) * 0.06),
        vy: Math.sin(angle) * (0.11 + (i % 4) * 0.05) - 0.05,
        tx: 0.5 + Math.cos(angle + 0.5) * rad * 0.7,
        ty: 0.46 + Math.sin(angle + 0.5) * rad * 0.96,
        r: 0.8 + (i % 4) * 0.55,
        alpha: 0.45 + (i % 5) * 0.11,
        phase: i * 0.41,
      };
    });

    let animId = 0;
    let lastNow = performance.now();
    let elapsed = 0;

    const drawFrame = (now: number) => {
      const dt = Math.min(0.05, (now - lastNow) / 1000);
      lastNow = now;
      if (!prefersReduced) {
        elapsed += dt;
        if (morphProgressRef.current < 1) {
          morphProgressRef.current = Math.min(1, morphProgressRef.current + dt / 0.72);
        }
      } else {
        morphProgressRef.current = 1;
      }

      const curState = stateRef.current;
      const targetLevel = Math.max(0, Math.min(1, levelRef.current));
      smoothLevelRef.current +=
        (targetLevel - smoothLevelRef.current) * (targetLevel > smoothLevelRef.current ? 0.28 : 0.12);
      const speechPulse =
        curState === 'speaking'
          ? Math.max(smoothLevelRef.current, 0.34 + 0.28 * Math.sin(elapsed * 7.2) + 0.18 * Math.sin(elapsed * 11.5))
          : smoothLevelRef.current;
      const lvl = Math.max(0, Math.min(1, speechPulse));

      const breathSin = Math.sin(elapsed * (curState === 'speaking' ? 2.6 : 1.45));
      const floatY = breathSin * (curState === 'speaking' ? 6.5 : 4.5);
      const swayDeg =
        curState === 'listening'
          ? breathSin * 0.025 + 0.018
          : curState === 'thinking'
          ? Math.sin(elapsed * 2.1) * 0.032
          : breathSin * 0.016;
      const scaleX = 1 + breathSin * 0.016 + (curState === 'speaking' ? lvl * 0.032 : lvl * 0.015);
      const scaleY = 1 + breathSin * 0.024 + (curState === 'speaking' ? lvl * 0.044 : lvl * 0.02);

      const mp = morphProgressRef.current;
      // Dissolve curve: peak scatter at mp = 0.45
      const scatterAmt = mp < 1 ? Math.sin(mp * Math.PI) : 0;
      const oldAlpha = mp < 0.45 ? Math.max(0, 1 - mp / 0.45) : 0;
      const newAlpha = mp > 0.35 ? Math.min(1, (mp - 0.35) / 0.65) : 0;

      const isMale = genderRef.current === 'male';
      const auraRgb = isMale ? '34, 184, 224' : '28, 198, 214';
      const emeraldGlowRgb = '16, 185, 129';

      ctx.clearRect(0, 0, widthPx, heightPx);

      const cx = widthPx * 0.5;
      const cy = heightPx * 0.46 + floatY;
      const unit = Math.min(widthPx, heightPx);

      // 1. Atmospheric cyan-teal nebula halo behind spirit
      const haloR = unit * (0.54 + breathSin * 0.03 + lvl * 0.09);
      const halo = ctx.createRadialGradient(cx, cy, unit * 0.04, cx, cy, haloR);
      halo.addColorStop(0, `rgba(${auraRgb}, ${0.24 + lvl * 0.2 + scatterAmt * 0.22})`);
      halo.addColorStop(0.5, `rgba(${emeraldGlowRgb}, ${0.08 + lvl * 0.06})`);
      halo.addColorStop(1, 'rgba(4, 12, 14, 0)');
      ctx.fillStyle = halo;
      ctx.beginPath();
      ctx.arc(cx, cy, haloR, 0, Math.PI * 2);
      ctx.fill();

      // 2. Ambient drifting stardust
      for (const p of ambientDust) {
        if (!prefersReduced) {
          p.y -= p.vy * dt * (curState === 'speaking' ? 1.8 : 1);
          p.x += p.vx * dt;
          if (p.y < -0.04) p.y = 1.04;
          if (p.x < -0.04) p.x = 1.04;
          if (p.x > 1.04) p.x = -0.04;
        }
        const tw = 0.45 + 0.55 * Math.sin(elapsed * 2.3 + p.phase);
        ctx.fillStyle = `rgba(186, 246, 255, ${p.alpha * tw})`;
        ctx.beginPath();
        ctx.arc(p.x * widthPx, p.y * heightPx, p.r, 0, Math.PI * 2);
        ctx.fill();
      }

      // 3. Draw dissolving old character & materializing new character
      const drawSpirit = (img: HTMLImageElement | null, alpha: number, blurScale: number) => {
        if (!img || alpha <= 0.01) return;
        ctx.save();
        ctx.translate(cx, cy);
        ctx.rotate(swayDeg);
        ctx.scale(scaleX * blurScale, scaleY * blurScale);
        ctx.globalAlpha = Math.max(0, Math.min(1, alpha));
        const drawSize = unit * 0.98;
        ctx.drawImage(img, -drawSize / 2, -drawSize / 2, drawSize, drawSize);
        ctx.restore();
      };

      const oldImg = prevGenderRef.current === 'male' ? maleImgRef.current : femaleImgRef.current;
      const newImg = genderRef.current === 'male' ? maleImgRef.current : femaleImgRef.current;

      if (mp < 1) {
        drawSpirit(oldImg, oldAlpha * 0.92, 1 + (1 - oldAlpha) * 0.1);
        drawSpirit(newImg, newAlpha * (0.94 + lvl * 0.06), 1.08 - newAlpha * 0.08);
      } else {
        // Subtle flowing mist echo layer for live hair shimmer
        ctx.save();
        ctx.translate(cx + Math.sin(elapsed * 1.1) * 5.5, cy - 2);
        ctx.scale(scaleX * 1.045, scaleY * 1.025);
        ctx.globalAlpha = 0.15 + lvl * 0.16;
        if (newImg) {
          const drawSize = unit * 0.98;
          ctx.drawImage(newImg, -drawSize / 2, -drawSize / 2, drawSize, drawSize);
        }
        ctx.restore();

        drawSpirit(newImg, 0.95 + lvl * 0.05, 1);
      }

      // 4. Sparkling cyan dissolve/reform particle burst (just like 0:04-0:05 of the video!)
      if (scatterAmt > 0.02) {
        ctx.save();
        ctx.globalCompositeOperation = 'lighter';
        for (const p of morphParticles) {
          const spread = scatterAmt * 1.18;
          const swirl = (1 - mp) * 0.25;
          const px = (p.x + p.vx * spread * 0.85 + Math.sin(elapsed * 8 + p.phase) * 0.025 * spread) * widthPx;
          const py = (p.y + p.vy * spread * 0.85 + swirl * Math.cos(p.phase)) * heightPx;
          const r = p.r * (0.75 + scatterAmt * 1.25);
          ctx.fillStyle = `rgba(125, 240, 255, ${p.alpha * scatterAmt * 0.98})`;
          ctx.beginPath();
          ctx.arc(px, py, r, 0, Math.PI * 2);
          ctx.fill();
        }
        ctx.restore();
      }

      // 5. Voice-reactive luminous cheek glow & expanding rings
      ctx.save();
      ctx.globalCompositeOperation = 'lighter';
      const cheekX = cx - unit * 0.095;
      const cheekY = cy - unit * 0.075;
      const cheekR = unit * (0.1 + lvl * 0.09);
      const cheek = ctx.createRadialGradient(cheekX, cheekY, 0, cheekX, cheekY, cheekR);
      cheek.addColorStop(0, `rgba(224, 255, 255, ${0.06 + lvl * 0.26})`);
      cheek.addColorStop(1, 'rgba(34, 211, 238, 0)');
      ctx.fillStyle = cheek;
      ctx.beginPath();
      ctx.arc(cheekX, cheekY, cheekR, 0, Math.PI * 2);
      ctx.fill();

      if (curState === 'speaking' || curState === 'listening') {
        const rp = (elapsed * (curState === 'speaking' ? 0.85 : 0.55)) % 1;
        const rr = unit * (0.18 + rp * (0.3 + lvl * 0.14));
        ctx.strokeStyle = `rgba(${auraRgb}, ${(1 - rp) * (curState === 'speaking' ? 0.34 : 0.22)})`;
        ctx.lineWidth = 1.6;
        ctx.beginPath();
        ctx.arc(cx, cy - unit * 0.05, rr, 0, Math.PI * 2);
        ctx.stroke();
      }
      ctx.restore();

      if (!prefersReduced) {
        animId = requestAnimationFrame(drawFrame);
      }
    };

    animId = requestAnimationFrame(drawFrame);
    return () => cancelAnimationFrame(animId);
  }, [widthPx, heightPx, size]);

  const stateLabel =
    state === 'listening'
      ? 'Listening'
      : state === 'thinking'
      ? 'Thinking'
      : state === 'speaking'
      ? 'Speaking'
      : state === 'acting'
      ? activeModuleLabel || 'Helping You'
      : 'Alive & Ready';

  return (
    <div className="relative flex flex-col items-center select-none">
      <div className="relative flex flex-col items-center justify-center">
        <canvas
          ref={canvasRef}
          style={{ width: widthPx, height: heightPx }}
          className="block pointer-events-none"
          aria-label={`JUNAID AI live ${voiceGender} character status: ${stateLabel}`}
        />

        {showGenderToggle && onChangeVoiceGender && (
          <div className="-mt-3 mb-2">
            <VoiceGenderToggle
              value={voiceGender}
              onChange={onChangeVoiceGender}
              compact={size !== 'lg'}
            />
          </div>
        )}

        <div className="flex items-center gap-2 text-xs font-medium tracking-wide text-cyan-200/85">
          <span>
            {stateLabel} · {voiceGender === 'male' ? 'Male' : 'Female'} Voice
          </span>
        </div>

        {showTerminate && onTerminate && (
          <button
            type="button"
            onClick={onTerminate}
            className="mt-2.5 min-h-[40px] px-5 py-2 bg-rose-950/80 hover:bg-rose-900/90 border border-rose-500/50 text-rose-100 text-xs font-semibold tracking-wider uppercase stonic-chamfer-sm flex items-center gap-2 transition-colors cursor-pointer"
          >
            <Square className="w-3.5 h-3.5 fill-current" />
            <span>Stop Voice</span>
          </button>
        )}
      </div>
    </div>
  );
}
