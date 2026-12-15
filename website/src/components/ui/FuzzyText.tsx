import React, { useEffect, useRef } from 'react';

const INTRO_PEAK = 2;
const BURST_ATTACK = 70;
const BURST_DECAY = 240;

const followsText = (value?: string) => !value || /^(currentcolor|inherit)$/i.test(value);

let colorProbe: CanvasRenderingContext2D | null = null;

const toRgb = (value: string): [number, number, number] => {
  if (typeof document === 'undefined') return [255, 255, 255];
  if (!colorProbe) {
    const probe = document.createElement('canvas');
    probe.width = 1;
    probe.height = 1;
    colorProbe = probe.getContext('2d', { willReadFrequently: true });
  }
  if (!colorProbe) return [255, 255, 255];
  colorProbe.clearRect(0, 0, 1, 1);
  colorProbe.fillStyle = '#000';
  colorProbe.fillStyle = value;
  colorProbe.fillRect(0, 0, 1, 1);
  const [r, g, b] = colorProbe.getImageData(0, 0, 1, 1).data;
  return [r, g, b];
};

const channelColor = (rgb: [number, number, number], channel: number, additive: boolean) =>
  `rgb(${rgb.map((value, index) => (index === channel ? value : additive ? 0 : 255)).join(',')})`;

export interface FuzzyTextProps {
  text?: string;
  children?: React.ReactNode;
  fontSize?: number | string;
  fontWeight?: string | number;
  fontFamily?: string;
  color?: string;
  enableHover?: boolean;
  baseIntensity?: number;
  hoverIntensity?: number;
  fuzzRange?: number;
  fps?: number;
  direction?: 'horizontal' | 'vertical' | 'both';
  transitionDuration?: number;
  clickEffect?: boolean;
  glitchMode?: boolean;
  glitchInterval?: number;
  glitchDuration?: number;
  gradient?: string[] | null;
  gradientDirection?: 'horizontal' | 'vertical';
  letterSpacing?: number;
  sliceSize?: number;
  trigger?: 'hover' | 'always' | 'click';
  intro?: boolean;
  introDuration?: number;
  colorSplit?: number;
  className?: string;
}

export const FuzzyText: React.FC<FuzzyTextProps> = ({
  text: textProp,
  children,
  fontSize = 'clamp(3.75rem, min(16vw, 17vh), 9.5rem)',
  fontWeight = 900,
  fontFamily = "'Inter', system-ui, sans-serif",
  color = 'currentColor',
  enableHover = true,
  baseIntensity = 0.35,
  hoverIntensity = 0.65,
  fuzzRange = 32,
  fps = 60,
  direction = 'horizontal',
  transitionDuration = 0,
  clickEffect = false,
  glitchMode = false,
  glitchInterval = 2000,
  glitchDuration = 200,
  gradient = ['#ffffff', '#e0f2fe', '#7dd3fc'],
  gradientDirection = 'vertical',
  letterSpacing = 0,
  sliceSize = 1,
  trigger = 'always',
  intro = true,
  introDuration = 800,
  colorSplit = 0,
  className = '',
}) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const glitchRef = useRef(false);
  const introRef = useRef({ start: 0, done: !intro });
  const tuningRef = useRef({
    enableHover,
    baseIntensity,
    hoverIntensity,
    fps,
    transitionDuration,
    clickEffect,
    sliceSize,
    trigger,
    intro,
    introDuration,
    colorSplit,
  });

  // Explicit string prop avoids Astro React-island slot serialization turning children into [object Object]
  const resolvedText =
    typeof textProp === 'string'
      ? textProp
      : typeof children === 'string' || typeof children === 'number'
        ? String(children)
        : '';
  const gradientKey = Array.isArray(gradient) && gradient.length >= 2 ? gradient.join('|') : '';
  const splitOn = colorSplit > 0;

  useEffect(() => {
    tuningRef.current = {
      enableHover,
      baseIntensity,
      hoverIntensity,
      fps,
      transitionDuration,
      clickEffect,
      sliceSize,
      trigger,
      intro,
      introDuration,
      colorSplit,
    };
  }, [
    enableHover,
    baseIntensity,
    hoverIntensity,
    fps,
    transitionDuration,
    clickEffect,
    sliceSize,
    trigger,
    intro,
    introDuration,
    colorSplit,
  ]);

  useEffect(() => {
    if (!glitchMode) return;
    let startTimer: ReturnType<typeof setTimeout>;
    let endTimer: ReturnType<typeof setTimeout>;
    const schedule = () => {
      startTimer = setTimeout(() => {
        glitchRef.current = true;
        endTimer = setTimeout(() => {
          glitchRef.current = false;
          schedule();
        }, glitchDuration);
      }, glitchInterval);
    };
    schedule();
    return () => {
      clearTimeout(startTimer);
      clearTimeout(endTimer);
      glitchRef.current = false;
    };
  }, [glitchMode, glitchInterval, glitchDuration]);

  useEffect(() => {
    if (!resolvedText) return;
    const canvas = canvasRef.current;
    const ctx = canvas?.getContext('2d');
    const source = document.createElement('canvas');
    const sourceCtx = source.getContext('2d');
    const scratch = document.createElement('canvas');
    const scratchCtx = scratch.getContext('2d');
    const channels = splitOn
      ? [0, 1, 2].map(() => {
          const layer = document.createElement('canvas');
          return { canvas: layer, ctx: layer.getContext('2d') };
        })
      : [];
    if (!canvas || !ctx || !sourceCtx || !scratchCtx || channels.some((c) => !c.ctx)) return;

    const usesInk = followsText(color) && !gradientKey;
    const splitPad = splitOn ? Math.ceil(fuzzRange * 0.5) + 4 : 0;
    const padX = fuzzRange + 20 + (direction === 'vertical' ? 0 : splitPad);
    const padY = direction === 'horizontal' ? 0 : fuzzRange + 10 + (direction === 'vertical' ? splitPad : 0);
    const inset = 5;
    let cancelled = false;
    let built = false;
    let visible = true;
    let frame = 0;
    let resizeFrame = 0;
    let lastFrame = 0;
    let lastInkCheck = 0;
    let clickTimer: ReturnType<typeof setTimeout>;
    let hovering = false;
    let clicking = false;
    let burstAt = 0;
    let eased = tuningRef.current.baseIntensity || 0.35;
    let intensity = eased;
    let coarse = 1;
    let drawn = -1;
    let ink = '';
    let blend: GlobalCompositeOperation = 'lighter';
    let dpr = 1;
    let fontPx = 16;
    let rows = new Int32Array(1);
    let cols = new Int32Array(1);
    let box = { left: 0, ascent: 0, width: 0, height: 0, cssWidth: 0, cssHeight: 0 };

    const family = () =>
      fontFamily === 'inherit' ? getComputedStyle(canvas).fontFamily || 'sans-serif' : fontFamily;
    const font = () => `${fontWeight} ${fontPx}px ${family()}`;
    const resolveInk = () => (usesInk ? getComputedStyle(canvas).color || '#ffffff' : color);
    const pixelRatio = () => Math.min(window.devicePixelRatio || 1, 2);

    const measureFontSize = () => {
      if (typeof fontSize === 'number') return fontSize;
      const probe = document.createElement('span');
      probe.style.fontSize = fontSize;
      (canvas.parentElement || document.body).appendChild(probe);
      const size = parseFloat(getComputedStyle(probe).fontSize);
      probe.remove();
      return Number.isFinite(size) && size > 0 ? size : 16;
    };

    const paintText = (
      target: HTMLCanvasElement,
      targetCtx: CanvasRenderingContext2D,
      tone: (value: string) => string
    ) => {
      target.width = source.width;
      target.height = source.height;
      targetCtx.setTransform(1, 0, 0, 1, 0, 0);
      targetCtx.clearRect(0, 0, target.width, target.height);
      targetCtx.setTransform(dpr, 0, 0, dpr, 0, 0);
      targetCtx.font = font();
      targetCtx.textBaseline = 'alphabetic';
      if (gradientKey) {
        const stops = gradientKey.split('|');
        const fill =
          gradientDirection === 'vertical'
            ? targetCtx.createLinearGradient(0, 0, 0, box.height)
            : targetCtx.createLinearGradient(0, 0, box.width + inset * 2, 0);
        stops.forEach((stop, index) => fill.addColorStop(index / (stops.length - 1), tone(stop)));
        targetCtx.fillStyle = fill;
      } else {
        targetCtx.fillStyle = tone(ink);
      }
      if (letterSpacing !== 0) {
        let x = inset;
        for (const char of resolvedText) {
          targetCtx.fillText(char, x, box.ascent);
          x += targetCtx.measureText(char).width + letterSpacing;
        }
      } else {
        targetCtx.fillText(resolvedText, inset + box.left, box.ascent);
      }
    };

    const paintSource = () => {
      paintText(source, sourceCtx, (value) => value);
      if (!splitOn) return;
      const tones = (gradientKey ? gradientKey.split('|') : [ink]).map(toRgb);
      const light =
        tones.reduce((sum, [r, g, b]) => sum + (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255, 0) /
          tones.length >=
        0.5;
      blend = light ? 'lighter' : 'multiply';
      channels.forEach((channel, index) => {
        if (channel.ctx) {
          paintText(channel.canvas, channel.ctx, (value) => channelColor(toRgb(value), index, light));
        }
      });
    };

    const fuzz = (image: HTMLCanvasElement, shift: number, jitter: number, step: number, amp: number) => {
      const sw = image.width;
      const sh = image.height;
      const ox = Math.round(padX * dpr);
      const oy = Math.round(padY * dpr);
      const sx = direction === 'vertical' ? 0 : shift;
      const sy = direction === 'vertical' ? shift : 0;
      const wobble = () => (jitter ? Math.round((Math.random() - 0.5) * jitter) : 0);
      if (amp < 0.5) {
        ctx.drawImage(image, ox + sx, oy + sy);
        return;
      }
      if (direction === 'vertical') {
        for (let x = 0, index = 0; x < sw; x += step, index++) {
          const w = Math.min(step, sw - x);
          ctx.drawImage(image, x, 0, w, sh, ox + x, oy + cols[index] + wobble() + sy, w, sh);
        }
        return;
      }
      const both = direction === 'both';
      const target = both ? scratchCtx : ctx;
      if (both) scratchCtx.clearRect(0, 0, scratch.width, scratch.height);
      for (let y = 0, index = 0; y < sh; y += step, index++) {
        const h = Math.min(step, sh - y);
        target.drawImage(image, 0, y, sw, h, ox + rows[index] + wobble() + sx, both ? y : oy + y, sw, h);
      }
      if (!both) return;
      const reach = Math.ceil(amp / 2 + Math.abs(sx) + jitter / 2) + 1;
      const from = Math.max(0, Math.floor((ox - reach) / step) * step);
      const to = Math.min(scratch.width, ox + sw + reach);
      for (let x = from; x < to; x += step) {
        const w = Math.min(step, to - x);
        ctx.drawImage(scratch, x, 0, w, sh, x, oy + cols[x / step], w, sh);
      }
    };

    const draw = () => {
      const tuning = tuningRef.current;
      const step = Math.max(1, Math.round(Math.max(1, tuning.sliceSize) * coarse * dpr));
      const amp = intensity * fuzzRange * dpr;
      ctx.setTransform(1, 0, 0, 1, 0, 0);
      ctx.globalCompositeOperation = 'source-over';
      ctx.clearRect(0, 0, canvas.width, canvas.height);
      drawn = intensity;
      if (amp >= 0.5) {
        if (direction === 'vertical') {
          for (let index = 0; index * step < source.width; index++) {
            cols[index] = Math.round((Math.random() - 0.5) * amp);
          }
        } else {
          for (let index = 0; index * step < source.height; index++) {
            rows[index] = Math.round((Math.random() - 0.5) * amp);
          }
          if (direction === 'both') {
            for (let index = 0; index * step < canvas.width; index++) {
              cols[index] = Math.round((Math.random() - 0.5) * amp * 0.5);
            }
          }
        }
      }
      const split = splitOn ? Math.round(tuning.colorSplit * (2 + intensity * fuzzRange * 0.18) * dpr) : 0;
      if (split < 1) {
        fuzz(source, 0, 0, step, amp);
        return;
      }
      const jitter = tuning.colorSplit * amp * 0.2;
      ctx.globalCompositeOperation = blend;
      if (channels[0]?.canvas) fuzz(channels[0].canvas, -split, jitter, step, amp);
      if (channels[1]?.canvas) fuzz(channels[1].canvas, 0, 0, step, amp);
      if (channels[2]?.canvas) fuzz(channels[2].canvas, split, jitter, step, amp);
      ctx.globalCompositeOperation = 'source-over';
    };

    const build = () => {
      dpr = pixelRatio();
      fontPx = measureFontSize();
      sourceCtx.setTransform(1, 0, 0, 1, 0, 0);
      sourceCtx.font = font();
      const metrics = sourceCtx.measureText(resolvedText);
      const left = metrics.actualBoundingBoxLeft ?? 0;
      let width = left + (metrics.actualBoundingBoxRight ?? metrics.width);
      if (letterSpacing !== 0) {
        width = -letterSpacing;
        for (const char of resolvedText) width += sourceCtx.measureText(char).width + letterSpacing;
      }
      const ascent = metrics.actualBoundingBoxAscent ?? fontPx;
      const descent = metrics.actualBoundingBoxDescent ?? fontPx * 0.2;
      const textWidth = Math.max(1, Math.ceil(width));
      const textHeight = Math.max(1, Math.ceil(ascent + descent));
      box = {
        left,
        ascent,
        width: textWidth,
        height: textHeight,
        cssWidth: textWidth + inset * 2 + padX * 2,
        cssHeight: textHeight + padY * 2,
      };
      source.width = Math.ceil((textWidth + inset * 2) * dpr);
      source.height = Math.ceil(textHeight * dpr);
      canvas.width = Math.ceil(box.cssWidth * dpr);
      canvas.height = Math.ceil(box.cssHeight * dpr);
      scratch.width = canvas.width;
      scratch.height = source.height;
      rows = new Int32Array(source.height + 1);
      cols = new Int32Array(canvas.width + 1);
      canvas.style.width = `${box.cssWidth}px`;
      canvas.style.height = `${box.cssHeight}px`;
      ink = resolveInk();
      paintSource();
      built = true;
      draw();
    };

    const tick = (now: number) => {
      frame = 0;
      if (cancelled || !visible) return;
      frame = requestAnimationFrame(tick);
      const tuning = tuningRef.current;
      const interval = 1000 / Math.max(1, tuning.fps);
      if (now - lastFrame < interval - 1) return;
      lastFrame = Math.max(lastFrame + interval, now - interval);
      if (usesInk && now - lastInkCheck > 250) {
        lastInkCheck = now;
        const next = resolveInk();
        if (next !== ink) {
          ink = next;
          paintSource();
          drawn = -1;
        }
      }
      const isHovered = hovering && tuning.enableHover;
      const active =
        tuning.trigger === 'always'
          ? isHovered
            ? Math.max(tuning.hoverIntensity, 0.55)
            : Math.max(tuning.baseIntensity, 0.35)
          : isHovered
            ? tuning.hoverIntensity
            : tuning.baseIntensity;
      const goal = clicking || glitchRef.current ? 1 : active;
      if (tuning.transitionDuration > 0) {
        eased += (goal - eased) * (1 - Math.pow(0.05, 1 / tuning.transitionDuration));
        if (Math.abs(goal - eased) < 0.002) eased = goal;
      } else {
        eased = goal;
      }
      let level = eased;
      let energy = 0;
      if (burstAt) {
        const age = now - burstAt;
        const envelope =
          age < BURST_ATTACK ? 1 - Math.pow(1 - age / BURST_ATTACK, 2) : Math.exp(-(age - BURST_ATTACK) / BURST_DECAY);
        if (age >= BURST_ATTACK && envelope < 0.004) {
          burstAt = 0;
        } else {
          const peak = Math.min(2, 0.6 + tuning.hoverIntensity * 1.4);
          level += (Math.max(peak, level) - level) * envelope;
          energy = envelope;
        }
      }
      const introState = introRef.current;
      if (!introState.done) {
        if (!tuning.intro) {
          introState.done = true;
        } else {
          if (!introState.start) introState.start = now;
          const progress = Math.min(1, (now - introState.start) / Math.max(1, tuning.introDuration));
          const envelope = Math.pow(1 - progress, 2.5);
          level += (INTRO_PEAK - level) * envelope;
          energy = Math.max(energy, envelope);
          if (progress >= 1) introState.done = true;
        }
      }
      intensity = level;
      coarse = 1 + 3 * energy * energy;
      if (intensity === 0 && drawn === 0) return;
      draw();
    };

    const observer =
      typeof IntersectionObserver !== 'undefined'
        ? new IntersectionObserver(([entry]) => {
            visible = entry.isIntersecting;
            if (visible && built && !frame && !cancelled) frame = requestAnimationFrame(tick);
          })
        : null;
    observer?.observe(canvas);

    const isOverText = (event: PointerEvent) => {
      const rect = canvas.getBoundingClientRect();
      if (!built || !rect.width || !rect.height) return false;
      const x = ((event.clientX - rect.left) * box.cssWidth) / rect.width;
      const y = ((event.clientY - rect.top) * box.cssHeight) / rect.height;
      const left = padX + inset;
      return x >= left && x <= left + box.width && y >= padY && y <= padY + box.height;
    };

    const handlePointerMove = (event: PointerEvent) => {
      hovering = isOverText(event);
    };

    const handlePointerUp = (event: PointerEvent) => {
      if (event.pointerType !== 'mouse') hovering = false;
    };

    const handlePointerLeave = () => {
      hovering = false;
    };

    const handleClick = () => {
      const tuning = tuningRef.current;
      if (tuning.trigger === 'click') {
        burstAt = performance.now();
        return;
      }
      if (!tuning.clickEffect) return;
      clicking = true;
      clearTimeout(clickTimer);
      clickTimer = setTimeout(() => {
        clicking = false;
      }, 150);
    };

    const handleResize = () => {
      cancelAnimationFrame(resizeFrame);
      resizeFrame = requestAnimationFrame(() => {
        if (built && (measureFontSize() !== fontPx || pixelRatio() !== dpr)) build();
      });
    };

    canvas.addEventListener('pointermove', handlePointerMove as unknown as EventListener);
    canvas.addEventListener('pointerdown', handlePointerMove as unknown as EventListener);
    canvas.addEventListener('pointerup', handlePointerUp as unknown as EventListener);
    canvas.addEventListener('pointerleave', handlePointerLeave);
    canvas.addEventListener('pointercancel', handlePointerLeave);
    canvas.addEventListener('click', handleClick);
    window.addEventListener('resize', handleResize);

    // Build and start animating immediately without waiting on network webfont resolution
    build();
    if (visible && !frame) frame = requestAnimationFrame(tick);

    document.fonts?.load(font()).then(() => {
      if (!cancelled) build();
    }).catch(() => {});

    return () => {
      cancelled = true;
      cancelAnimationFrame(frame);
      cancelAnimationFrame(resizeFrame);
      clearTimeout(clickTimer);
      observer?.disconnect();
      canvas.removeEventListener('pointermove', handlePointerMove as unknown as EventListener);
      canvas.removeEventListener('pointerdown', handlePointerMove as unknown as EventListener);
      canvas.removeEventListener('pointerup', handlePointerUp as unknown as EventListener);
      canvas.removeEventListener('pointerleave', handlePointerLeave);
      canvas.removeEventListener('pointercancel', handlePointerLeave);
      canvas.removeEventListener('click', handleClick);
      window.removeEventListener('resize', handleResize);
    };
  }, [resolvedText, fontSize, fontWeight, fontFamily, color, gradientKey, letterSpacing, fuzzRange, direction, splitOn, gradientDirection]);

  return (
    <canvas
      ref={canvasRef}
      className={`max-w-full ${className}`}
      style={trigger === 'click' ? { cursor: 'pointer' } : undefined}
      role="img"
      aria-label={resolvedText}
    />
  );
};

export default FuzzyText;
