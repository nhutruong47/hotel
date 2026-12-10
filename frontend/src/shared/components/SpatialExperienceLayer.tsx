'use client';

import { useEffect, useState } from 'react';
import { motion, useScroll, useSpring } from 'framer-motion';

/**
 * Global 3D Spatial & Kinetic Experience Layer across the entire app:
 * - Laser-thin golden/emerald scroll progress bar (spring physics)
 * - Volumetric cursor light aura (desktop pointer only, GPU translate3d)
 * - Discreet Cyber-Luxury Telemetry HUD with 1-click 3D Motion toggle
 */
export function SpatialExperienceLayer() {
  const { scrollYProgress } = useScroll();
  const smoothProgress = useSpring(scrollYProgress, {
    stiffness: 180,
    damping: 28,
    restDelta: 0.001,
  });

  const [kineticEnabled, setKineticEnabled] = useState(true);
  const [scrollPct, setScrollPct] = useState(0);
  const [cursor, setCursor] = useState({ x: -400, y: -400, visible: false });

  useEffect(() => {
    const saved = typeof window !== 'undefined' ? window.localStorage.getItem('nhu_kinetic_3d') : null;
    if (saved === 'off') {
      setKineticEnabled(false);
      document.documentElement.classList.add('kinetic-reduced');
    }

    const unsubscribe = scrollYProgress.on('change', (v) => {
      setScrollPct(Math.round(v * 100));
    });

    const isFinePointer = window.matchMedia('(pointer: fine)').matches;
    const prefersReduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

    let rafId = 0;
    const onPointerMove = (e: PointerEvent) => {
      if (!isFinePointer || prefersReduced) return;
      cancelAnimationFrame(rafId);
      rafId = requestAnimationFrame(() => {
        setCursor({ x: e.clientX, y: e.clientY, visible: true });
      });
    };

    if (isFinePointer && !prefersReduced) {
      window.addEventListener('pointermove', onPointerMove, { passive: true });
    }

    return () => {
      unsubscribe();
      cancelAnimationFrame(rafId);
      window.removeEventListener('pointermove', onPointerMove);
    };
  }, [scrollYProgress]);

  const toggleKinetic = () => {
    setKineticEnabled((prev) => {
      const next = !prev;
      window.localStorage.setItem('nhu_kinetic_3d', next ? 'on' : 'off');
      document.documentElement.classList.toggle('kinetic-reduced', !next);
      return next;
    });
  };

  return (
    <>
      {/* 1. Kinetic Scroll Progress Bar */}
      <motion.div
        aria-hidden="true"
        style={{ scaleX: smoothProgress, transformOrigin: '0% 50%' }}
        className="pointer-events-none fixed left-0 right-0 top-0 z-[90] h-[2px] bg-brand-gold"
      />

      {/* 2. Volumetric Cursor Spotlight (Desktop only) */}
      {kineticEnabled && cursor.visible && (
        <div
          aria-hidden="true"
          className="pointer-events-none fixed left-0 top-0 z-[45] hidden h-[420px] w-[420px] rounded-full opacity-25 mix-blend-soft-light transition-opacity duration-500 lg:block"
          style={{
            transform: `translate3d(${cursor.x - 210}px, ${cursor.y - 210}px, 0)`,
            background:
              'radial-gradient(circle, rgba(196,154,87,0.45) 0%, rgba(40,72,59,0.18) 45%, transparent 72%)',
          }}
        />
      )}

      {/* 3. Subtle Luxury Spatial HUD Pill (Bottom-Left) */}
      <div className="fixed bottom-4 left-4 z-[60] hidden items-center gap-2.5 rounded-full border border-white/15 bg-brand-forest-deep/90 px-3.5 py-1.5 font-mono text-[0.7rem] text-brand-paper/90 shadow-lg backdrop-blur-xl md:flex">
        <span className="inline-block h-1.5 w-1.5 rounded-full bg-amber-300" />
        <span className="text-amber-200/90">1,520m</span>
        <span className="text-white/30">·</span>
        <span className="tabular-nums text-white/80">{String(scrollPct).padStart(2, '0')}%</span>
        <span className="text-white/30">·</span>
        <button
          type="button"
          onClick={toggleKinetic}
          title="Bật/tắt chế độ chuyển động 3D"
          className="rounded-full border border-white/15 bg-white/10 px-2 py-0.5 text-[0.65rem] font-medium text-amber-200 transition-colors hover:bg-amber-200 hover:text-brand-forest-deep"
        >
          3D {kineticEnabled ? 'On' : 'Calm'}
        </button>
      </div>
    </>
  );
}
