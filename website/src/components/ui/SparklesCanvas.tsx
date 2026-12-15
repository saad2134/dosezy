import React, { useEffect, useRef } from 'react';

interface SparklesCanvasProps {
  className?: string;
  particleCount?: number;
  minRadius?: number;
  maxRadius?: number;
}

export const SparklesCanvas: React.FC<SparklesCanvasProps> = ({
  className = '',
  particleCount = 34,
  minRadius = 0.6,
  maxRadius = 1.5,
}) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);

  useEffect(() => {
    const canvas = canvasRef.current;
    const ctx = canvas?.getContext('2d');
    if (!canvas || !ctx) return;

    const reduceMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;
    let rafId = 0;
    let width = 0;
    let height = 0;
    const dpr = Math.min(window.devicePixelRatio || 1, 2);

    const particles = Array.from({ length: particleCount }, () => ({
      x: Math.random(),
      y: Math.random(),
      r: minRadius + Math.random() * (maxRadius - minRadius),
      phase: Math.random() * Math.PI * 2,
      speed: 0.4 + Math.random() * 0.9,
      vx: (Math.random() - 0.5) * 0.00018,
      vy: -(0.00008 + Math.random() * 0.00022),
      sky: Math.random() > 0.65,
    }));

    const resize = () => {
      const parent = canvas.parentElement;
      width = parent ? parent.clientWidth : window.innerWidth;
      height = parent ? parent.clientHeight : window.innerHeight;
      canvas.width = Math.max(1, Math.floor(width * dpr));
      canvas.height = Math.max(1, Math.floor(height * dpr));
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    };

    resize();
    const ro = typeof ResizeObserver !== 'undefined' ? new ResizeObserver(resize) : null;
    if (canvas.parentElement) ro?.observe(canvas.parentElement);

    const drawFrame = (now: number) => {
      ctx.clearRect(0, 0, width, height);
      const t = now * 0.001;

      for (const p of particles) {
        if (!reduceMotion) {
          p.x = (p.x + p.vx + 1) % 1;
          p.y = (p.y + p.vy + 1) % 1;
        }
        const alpha = 0.16 + 0.5 * (0.5 + 0.5 * Math.sin(t * p.speed + p.phase));
        ctx.fillStyle = p.sky
          ? `rgba(125, 211, 252, ${alpha.toFixed(3)})`
          : `rgba(255, 255, 255, ${(alpha * 0.85).toFixed(3)})`;
        ctx.beginPath();
        ctx.arc(p.x * width, p.y * height, p.r, 0, Math.PI * 2);
        ctx.fill();
      }

      if (!reduceMotion) {
        rafId = requestAnimationFrame(drawFrame);
      }
    };

    if (reduceMotion) {
      drawFrame(0);
    } else {
      rafId = requestAnimationFrame(drawFrame);
    }

    return () => {
      cancelAnimationFrame(rafId);
      ro?.disconnect();
    };
  }, [particleCount, minRadius, maxRadius]);

  return (
    <canvas
      ref={canvasRef}
      aria-hidden="true"
      className={`pointer-events-none absolute inset-0 w-full h-full ${className}`}
    />
  );
};

export default SparklesCanvas;
