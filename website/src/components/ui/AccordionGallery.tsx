'use client';

import React, { useRef, useEffect, useState, useCallback, type CSSProperties, type KeyboardEvent, type MouseEvent } from 'react';
import { gsap } from 'gsap';

export interface AccordionGalleryItem {
  image: string;
  label?: string;
  link?: string;
  alt?: string;
}

export interface AccordionGalleryProps {
  items?: AccordionGalleryItem[];
  defaultIndex?: number;
  accentColor?: string;
  height?: number;
  gap?: number;
  expandRatio?: number;
  orientation?: 'horizontal' | 'vertical';
  duration?: number;
  ease?: string;
  parallax?: number;
  tilt?: number;
  stagger?: number;
  trigger?: 'hover' | 'click';
  showLabels?: boolean;
  archCurve?: number;
  className?: string;
}

const DEFAULT_ITEMS: AccordionGalleryItem[] = [
  { image: '/screenshots/home.png', label: 'Home Screen', alt: 'Dosezy Home Screen' },
  { image: '/screenshots/schedule.png', label: 'Daily Schedule', alt: 'Dosezy Daily Schedule' },
  { image: '/screenshots/medicines.png', label: 'Medicines Cabinet', alt: 'Dosezy Medicines Cabinet' },
  { image: '/screenshots/add-med.png', label: 'Add Medicine', alt: 'Dosezy Add Medicine' },
  { image: '/screenshots/refill.png', label: 'Notification Reliability', alt: 'Dosezy Notification Reliability' },
  { image: '/screenshots/reliability.png', label: 'Customizable Preferences', alt: 'Dosezy Customizable Preferences' }
];

export const AccordionGallery = ({
  items = DEFAULT_ITEMS,
  defaultIndex = 0,
  accentColor = '#38bdf8',
  height = 550,
  gap = 8,
  expandRatio = 0.48,
  orientation = 'horizontal',
  duration = 0.55,
  ease = 'power3.out',
  parallax = 0.35,
  tilt = 6,
  stagger = 0.05,
  trigger = 'hover',
  showLabels = true,
  archCurve = 0,
  className = ''
}: AccordionGalleryProps) => {
  const rootRef = useRef<HTMLDivElement>(null);
  const panelRefs = useRef<(HTMLElement | null)[]>([]);
  const mediaRefs = useRef<(HTMLImageElement | null)[]>([]);
  const labelRefs = useRef<(HTMLDivElement | null)[]>([]);
  const tlRef = useRef<gsap.core.Timeline | null>(null);
  const firstRunRef = useRef(true);

  const vertical = orientation === 'vertical';
  const count = items.length;
  const mid = (count - 1) / 2;
  const [active, setActive] = useState(Math.min(Math.max(defaultIndex, 0), count - 1));

  const prefersReduced =
    typeof window !== 'undefined' && window.matchMedia
      ? window.matchMedia('(prefers-reduced-motion: reduce)').matches
      : false;

  const applyLayout = useCallback(
    (animate: boolean) => {
      const panels = panelRefs.current;
      if (!panels.length) return;

      const r = Math.min(Math.max(expandRatio, 0.16), 0.85);
      const grow = count > 1 ? (r * (count - 1)) / (1 - r) : 1;

      tlRef.current?.kill();
      const dur = animate && !prefersReduced ? duration : 0;
      const tl = gsap.timeline();

      panels.forEach((panel, i) => {
        if (!panel) return;
        const isActive = i === active;
        const media = mediaRefs.current[i];
        const label = labelRefs.current[i];

        const rot = isActive ? 0 : i < active ? tilt : -tilt;
        const rotProp = vertical ? { rotateX: -rot } : { rotateY: rot };

        const isMobileGrid = archCurve > 0 && typeof window !== 'undefined' && window.innerWidth < 640;
        const widthScale = Math.min(1, Math.max(0.32, (rootRef.current?.clientWidth || 1100) / 1050));
        const effCurve = isMobileGrid ? 0 : archCurve * widthScale;
        const archOffset =
          !vertical && effCurve > 0 && mid > 0
            ? Math.pow((i - mid) / mid, 2) * effCurve
            : 0;
        const archTilt =
          !vertical && effCurve > 0 && mid > 0 ? ((i - mid) / mid) * (3.5 * Math.max(0.55, widthScale)) : 0;
        const hoverLift = 10 * Math.max(0.4, widthScale);

        if (archCurve > 0) {
          // Uniform scale on hover preserves exact screenshot aspect ratio with zero border gap
          tl.to(
            panel,
            {
              scale: isMobileGrid ? (isActive ? 1.02 : 1) : isActive ? 1.065 : 1,
              y: isMobileGrid ? 0 : isActive ? archOffset - hoverLift : archOffset,
              rotateZ: isMobileGrid ? 0 : isActive ? archTilt * 0.45 : archTilt,
              borderColor: isActive ? 'rgba(125, 211, 252, 0.6)' : 'rgba(255, 255, 255, 0.16)',
              zIndex: isActive ? 25 : 10,
              duration: dur,
              ease
            },
            0
          );
        } else {
          // Standard accordion layout
          tl.to(
            panel,
            {
              flexGrow: isActive ? grow : 1,
              borderColor: isActive ? 'rgba(125, 211, 252, 0.5)' : 'rgba(255, 255, 255, 0.14)',
              ...rotProp,
              duration: dur,
              ease
            },
            0
          );
        }

        // Keep full-screen screenshots uncropped when archCurve > 0
        if (media) {
          const drift = archCurve > 0 ? 0 : Math.max(-1.5, Math.min(1.5, active - i));
          const shift = drift * parallax * 12;
          tl.to(
            media,
            {
              x: vertical ? 0 : isActive ? 0 : shift,
              y: vertical ? (isActive ? 0 : shift) : 0,
              scale: archCurve > 0 ? 1 : isActive ? 1 : 1.05,
              duration: dur,
              ease
            },
            0
          );
        }

        // Animate squircle label pill reveal on active screenshot
        if (showLabels && label) {
          if (isActive) {
            tl.to(
              label,
              {
                opacity: 1,
                y: 0,
                duration: dur,
                ease,
                delay: prefersReduced ? 0 : stagger
              },
              0
            );
          } else {
            tl.to(
              label,
              {
                opacity: 0,
                y: 6,
                duration: dur * 0.45,
                ease
              },
              0
            );
          }
        }
      });

      tlRef.current = tl;
    },
    [
      active,
      count,
      mid,
      archCurve,
      expandRatio,
      duration,
      ease,
      vertical,
      tilt,
      parallax,
      showLabels,
      stagger,
      prefersReduced
    ]
  );

  useEffect(() => {
    applyLayout(!firstRunRef.current);
    firstRunRef.current = false;
  }, [applyLayout]);

  useEffect(() => {
    if (archCurve <= 0) return;
    const onResize = () => applyLayout(false);
    window.addEventListener('resize', onResize, { passive: true });
    return () => window.removeEventListener('resize', onResize);
  }, [archCurve, applyLayout]);

  useEffect(
    () => () => {
      tlRef.current?.kill();
    },
    []
  );

  const handleEnter = (i: number) => {
    if (trigger === 'hover') setActive(i);
  };

  const handleClick = (i: number, e: MouseEvent) => {
    if (i !== active) {
      e.preventDefault();
      setActive(i);
    }
  };

  const handleKeyDown = (i: number, e: KeyboardEvent) => {
    if (e.key === 'ArrowRight' || e.key === 'ArrowDown') {
      e.preventDefault();
      setActive((i + 1) % count);
    } else if (e.key === 'ArrowLeft' || e.key === 'ArrowUp') {
      e.preventDefault();
      setActive((i - 1 + count) % count);
    }
  };

  const stackRule =
    archCurve > 0
      ? 'grid grid-cols-2 gap-3 max-w-[330px] mx-auto sm:max-w-none sm:flex sm:flex-row sm:items-end sm:justify-center sm:gap-2.5 sm:h-[205px] md:h-[245px] lg:h-[330px] xl:h-[405px]'
      : 'flex max-[540px]:!flex-col max-[540px]:[perspective:none]';

  return (
    <div
      ref={rootRef}
      className={`${archCurve > 0 ? stackRule : `${vertical ? 'flex-col' : 'flex-row'} ${stackRule}`} w-full max-w-full [perspective:1400px] ${className}`}
      style={{
        ...(archCurve > 0
          ? {}
          : {
              gap: `${gap}px`,
              height: vertical ? `${Math.round(height * 1.5)}px` : `${height}px`
            })
      }}
      role="list"
      aria-label="Screenshots showcase gallery"
    >
      {items.map((item, i) => {
        const isActive = i === active;
        const Tag = (item.link ? 'a' : 'div') as 'a';
        return (
          <Tag
            key={i}
            ref={(el: HTMLElement | null) => {
              panelRefs.current[i] = el;
            }}
            className={`group relative block min-w-0 min-h-0 cursor-pointer overflow-hidden rounded-[15px] sm:rounded-[18px] bg-[#0b0f17] no-underline outline-none [transform-style:preserve-3d] [transform-origin:center] transition-colors duration-200 border ${
              isActive
                ? 'border-sky-400/60 shadow-[0_24px_50px_-12px_rgba(0,0,0,0.9),0_0_24px_-6px_rgba(56,189,248,0.28)]'
                : 'border-white/15 hover:border-white/30 shadow-[0_18px_36px_-12px_rgba(0,0,0,0.85)]'
            } ${archCurve > 0 ? 'aspect-[410/914] w-full sm:h-full sm:w-auto sm:flex-none p-[2px] sm:p-[3px]' : 'flex-[1_1_0] max-[540px]:min-h-[80px] max-[540px]:!transform-none'}`}
            style={
              {
                willChange: archCurve > 0 ? 'transform' : 'flex-grow, transform'
              } as CSSProperties
            }
            href={item.link || undefined}
            onClick={e => handleClick(i, e)}
            onMouseEnter={() => handleEnter(i)}
            onFocus={() => setActive(i)}
            onKeyDown={e => handleKeyDown(i, e)}
            role="listitem"
            tabIndex={0}
            aria-current={isActive ? 'true' : undefined}
            aria-label={item.label}
          >
            {/* Full-Color Tight-Fitted Screenshot Image Surface */}
            <div className={`relative w-full h-full overflow-hidden ${archCurve > 0 ? 'rounded-[12px] sm:rounded-[15px] bg-[#06080d]' : ''}`}>
              <img
                ref={(el: HTMLImageElement | null) => {
                  mediaRefs.current[i] = el;
                }}
                src={item.image}
                alt={item.alt || item.label || ''}
                draggable={false}
                className="w-full h-full object-cover select-none pointer-events-none [-webkit-user-drag:none] opacity-100"
                style={{
                  willChange: 'transform'
                }}
              />

              {/* Subtle Top Specular Reflection */}
              <div
                className={`absolute inset-0 bg-gradient-to-tr from-transparent via-white/[0.04] to-transparent pointer-events-none transition-opacity duration-200 ${
                  isActive ? 'opacity-100' : 'opacity-0'
                }`}
              />
            </div>

            {/* Vertically Centered Squircle Caption Badge */}
            {showLabels && item.label && (
              <div
                className="pointer-events-none absolute inset-0 z-30 flex items-center justify-center px-1.5 sm:px-2"
                aria-hidden="true"
              >
                <div
                  ref={(el: HTMLDivElement | null) => {
                    labelRefs.current[i] = el;
                  }}
                  className="flex items-center justify-center max-w-full px-1.5 sm:px-2.5 py-0.5 sm:py-1 rounded-[7px] sm:rounded-[9px] bg-[#06080d]/95 backdrop-blur-md border border-white/[0.16] shadow-xl opacity-0"
                >
                  <span className="truncate sm:overflow-visible sm:whitespace-nowrap text-[9px] sm:text-[11px] font-semibold tracking-wide text-neutral-100 text-center">
                    {item.label}
                  </span>
                </div>
              </div>
            )}
          </Tag>
        );
      })}
    </div>
  );
};

export default AccordionGallery;
