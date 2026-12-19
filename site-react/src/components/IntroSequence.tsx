import React, { useEffect, useState } from 'react';
import { motion, AnimatePresence, useReducedMotion } from 'motion/react';

const SESSION_KEY = 'bit_intro_seen_v1';

interface IntroSequenceProps {
  onComplete?: () => void;
}

export const IntroSequence: React.FC<IntroSequenceProps> = ({ onComplete }) => {
  const shouldReduceMotion = useReducedMotion();
  const [phase, setPhase] = useState<'idle' | 'blink' | 'spark' | 'fly' | 'done'>('idle');
  const [visible, setVisible] = useState(() => {
    if (typeof window === 'undefined') return false;
    if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return false;
    try {
      return sessionStorage.getItem(SESSION_KEY) !== '1';
    } catch {
      return false;
    }
  });

  const finish = () => {
    try {
      sessionStorage.setItem(SESSION_KEY, '1');
    } catch {
      // ignore storage errors
    }
    setPhase('done');
    setVisible(false);
    onComplete?.();
  };

  useEffect(() => {
    if (!visible || shouldReduceMotion) {
      if (visible) finish();
      return;
    }

    const t1 = window.setTimeout(() => setPhase('blink'), 260);
    const t2 = window.setTimeout(() => setPhase('spark'), 720);
    const t3 = window.setTimeout(() => setPhase('fly'), 1320);
    const t4 = window.setTimeout(() => finish(), 1960);

    return () => {
      window.clearTimeout(t1);
      window.clearTimeout(t2);
      window.clearTimeout(t3);
      window.clearTimeout(t4);
    };
  }, [visible, shouldReduceMotion]);

  return (
    <AnimatePresence>
      {visible && (
        <motion.div
          key="bit-intro"
          initial={{ opacity: 1 }}
          animate={{ opacity: phase === 'fly' ? 0 : 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: phase === 'fly' ? 0.58 : 0.25, ease: [0.22, 1, 0.36, 1] }}
          className="fixed inset-0 z-[100] bg-[#0A0A0A] flex items-center justify-center pointer-events-auto"
          aria-label="BIT intro animation"
        >
          <motion.div
            initial={{ scale: 0.72, x: 0, y: 0 }}
            animate={
              phase === 'fly'
                ? { scale: 0.16, x: '-36vw', y: '-42vh', opacity: 0.25 }
                : { scale: 1, x: 0, y: 0, opacity: 1 }
            }
            transition={{ duration: 0.56, ease: [0.22, 1, 0.36, 1] }}
            className="w-36 h-36 sm:w-44 sm:h-44 flex items-center justify-center"
          >
            <svg viewBox="0 0 256 256" className="w-full h-full" xmlns="http://www.w3.org/2000/svg">
              <defs>
                <mask id="intro-bot-mask">
                  <rect width="256" height="256" fill="white" />
                  <motion.rect
                    x={68.64}
                    width={26.88}
                    rx={13.44}
                    fill="black"
                    initial={{ y: 124, height: 8 }}
                    animate={
                      phase === 'idle'
                        ? { y: 124, height: 8 }
                        : { y: 92.16, height: 71.68 }
                    }
                    transition={{ type: 'spring', stiffness: 320, damping: 22 }}
                  />
                  <motion.g
                    transform="translate(149.28, 128)"
                    initial={{ scale: 0, rotate: -45 }}
                    animate={
                      phase === 'spark' || phase === 'fly'
                        ? { scale: 38.08, rotate: 0 }
                        : { scale: 0, rotate: -45 }
                    }
                    transition={{ type: 'spring', stiffness: 280, damping: 18 }}
                  >
                    <path
                      d="M 0,-1 C 0.08,-0.33 0.33,-0.08 1,0 C 0.33,0.08 0.08,0.33 0,1 C -0.08,0.33 -0.33,0.08 -1,0 C -0.33,-0.08 -0.08,-0.33 0,-1 Z"
                      fill="black"
                    />
                  </motion.g>
                </mask>
              </defs>
              <circle cx="128" cy="128" r="91.84" fill="#FFFFFF" mask="url(#intro-bot-mask)" />
            </svg>
          </motion.div>

          <button
            type="button"
            onClick={finish}
            className="absolute bottom-8 right-8 px-4 py-1.5 rounded-full border border-white/20 text-white/80 hover:text-white hover:border-white/50 text-xs font-mono uppercase tracking-wider transition-colors cursor-pointer"
          >
            Skip
          </button>
        </motion.div>
      )}
    </AnimatePresence>
  );
};
