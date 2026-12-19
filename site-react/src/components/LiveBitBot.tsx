import React, { useEffect, useId, useRef, useState } from 'react';
import { motion, useReducedMotion } from 'motion/react';

export type BotExpression =
  | 'neutral'
  | 'thinking'
  | 'searching'
  | 'coding'
  | 'reviewing'
  | 'memory'
  | 'listening'
  | 'happy';

interface LiveBitBotProps {
  expression?: BotExpression;
  size?: number;
  className?: string;
  bodyColor?: string;
  eyeColor?: string;
  trackCursor?: boolean;
  onClick?: () => void;
  title?: string;
}

const STAR_PATH =
  'M 0,-1 C 0.08,-0.33 0.33,-0.08 1,0 C 0.33,0.08 0.08,0.33 0,1 C -0.08,0.33 -0.33,0.08 -1,0 C -0.33,-0.08 -0.08,-0.33 0,-1 Z';

export const LiveBitBot: React.FC<LiveBitBotProps> = ({
  expression = 'neutral',
  size = 44,
  className = '',
  bodyColor = '#0A0A0A',
  eyeColor = '#FFFFFF',
  trackCursor = true,
  onClick,
  title,
}) => {
  const maskId = useId();
  const shouldReduceMotion = useReducedMotion();
  const svgRef = useRef<SVGSVGElement>(null);
  const [gaze, setGaze] = useState({ x: 0, y: 0 });
  const [blinking, setBlinking] = useState(false);

  useEffect(() => {
    if (!trackCursor || shouldReduceMotion) {
      setGaze({ x: 0, y: 0 });
      return;
    }

    const handleMove = (e: PointerEvent) => {
      const el = svgRef.current;
      if (!el) return;
      const rect = el.getBoundingClientRect();
      const cx = rect.left + rect.width / 2;
      const cy = rect.top + rect.height / 2;
      const dx = e.clientX - cx;
      const dy = e.clientY - cy;
      const dist = Math.hypot(dx, dy) || 1;
      const clamp = Math.min(dist / 260, 1);
      setGaze({
        x: (dx / dist) * 14 * clamp,
        y: (dy / dist) * 10 * clamp,
      });
    };

    window.addEventListener('pointermove', handleMove, { passive: true });
    return () => window.removeEventListener('pointermove', handleMove);
  }, [trackCursor, shouldReduceMotion]);

  useEffect(() => {
    if (shouldReduceMotion || expression === 'listening' || expression === 'thinking') {
      setBlinking(false);
      return;
    }
    let timeoutId: number;
    let openId: number;
    const schedule = () => {
      timeoutId = window.setTimeout(() => {
        setBlinking(true);
        openId = window.setTimeout(() => {
          setBlinking(false);
          schedule();
        }, 140);
      }, 2400 + Math.random() * 2800);
    };
    schedule();
    return () => {
      window.clearTimeout(timeoutId);
      window.clearTimeout(openId);
    };
  }, [expression, shouldReduceMotion]);

  const exprOffset =
    expression === 'searching'
      ? { x: 8, y: -3 }
      : expression === 'coding'
      ? { x: 5, y: 5 }
      : expression === 'memory'
      ? { x: -4, y: -5 }
      : expression === 'reviewing'
      ? { x: 6, y: 2 }
      : { x: 0, y: 0 };

  const eyeX = trackCursor ? gaze.x * 0.65 + exprOffset.x * 0.5 : exprOffset.x;
  const eyeY = trackCursor ? gaze.y * 0.65 + exprOffset.y * 0.5 : exprOffset.y;

  const pillHeight = blinking ? 8 : expression === 'happy' ? 42 : expression === 'reviewing' ? 62 : 71.68;
  const pillY = 128 - pillHeight / 2;
  const starScaleY = blinking ? 0.12 : expression === 'happy' ? 0.85 : 1;
  const starRotate =
    expression === 'happy' ? 12 : expression === 'coding' ? 45 : expression === 'searching' ? 20 : 0;
  const starRadius = expression === 'reviewing' ? 34 : expression === 'memory' ? 42 : 38.08;

  const statusColor =
    expression === 'listening'
      ? '#22C55E'
      : expression === 'searching'
      ? '#3B82F6'
      : expression === 'coding'
      ? '#F59E0B'
      : null;

  return (
    <motion.svg
      ref={svgRef}
      width={size}
      height={size}
      viewBox="0 0 256 256"
      className={`select-none ${onClick ? 'cursor-pointer' : ''} ${className}`}
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      role="img"
      aria-label={`BIT Bot (${expression})`}
      onClick={onClick}
      whileHover={onClick && !shouldReduceMotion ? { scale: 1.06 } : undefined}
      whileTap={onClick && !shouldReduceMotion ? { scale: 0.94 } : undefined}
    >
      {title ? <title>{title}</title> : null}
      <defs>
        <mask id={maskId}>
          <rect width="256" height="256" fill="white" />
          {expression === 'thinking' ? (
            <>
              {[0, 1, 2].map((i) => (
                <motion.circle
                  key={i}
                  cx={92 + i * 36}
                  cy={128}
                  r={12}
                  fill="black"
                  initial={{ cy: 128 }}
                  animate={
                    shouldReduceMotion
                      ? { cy: 128 }
                      : { cy: [128, 114, 128] }
                  }
                  transition={{
                    duration: 0.9,
                    repeat: Infinity,
                    delay: i * 0.16,
                    ease: 'easeInOut',
                  }}
                />
              ))}
            </>
          ) : expression === 'listening' ? (
            <>
              {[0, 1, 2, 3, 4].map((i) => {
                const base = i === 2 ? 76 : i % 2 === 0 ? 54 : 38;
                return (
                  <motion.rect
                    key={i}
                    x={128 + (i - 2) * 24 - 6}
                    y={128 - base / 2}
                    width={12}
                    height={base / 2}
                    rx={6}
                    fill="black"
                    initial={{ y: 128 - base / 2, height: base / 2 }}
                    animate={
                      shouldReduceMotion
                        ? { y: 128 - base / 2, height: base }
                        : {
                            y: [128 - base / 4, 128 - base / 2, 128 - base / 4],
                            height: [base / 2, base, base / 2],
                          }
                    }
                    transition={{
                      duration: 0.72,
                      repeat: Infinity,
                      delay: i * 0.11,
                      ease: 'easeInOut',
                    }}
                  />
                );
              })}
            </>
          ) : (
            <motion.g
              animate={{ x: eyeX, y: eyeY }}
              transition={
                shouldReduceMotion
                  ? { duration: 0.05 }
                  : { type: 'spring', stiffness: 260, damping: 24 }
              }
            >
              <motion.rect
                x={68.64}
                y={pillY}
                width={26.88}
                height={pillHeight}
                rx={13.44}
                fill="black"
                initial={{ y: pillY, height: pillHeight }}
                animate={{ y: pillY, height: pillHeight }}
                transition={{ duration: shouldReduceMotion ? 0.05 : 0.12 }}
              />
              <motion.g
                transform="translate(149.28, 128)"
                animate={{
                  rotate: starRotate,
                  scaleX: 1,
                  scaleY: starScaleY,
                }}
                transition={{
                  type: 'spring',
                  stiffness: 240,
                  damping: 20,
                }}
              >
                <path d={STAR_PATH} fill="black" transform={`scale(${starRadius})`} />
              </motion.g>
            </motion.g>
          )}
        </mask>
      </defs>

      <circle
        cx="128"
        cy="128"
        r="91.84"
        fill={bodyColor}
        mask={eyeColor === '#FFFFFF' ? `url(#${maskId})` : undefined}
      />

      {eyeColor !== '#FFFFFF' && expression !== 'thinking' && expression !== 'listening' && (
        <motion.g
          animate={{ x: eyeX, y: eyeY }}
          transition={{ type: 'spring', stiffness: 260, damping: 24 }}
        >
          <rect
            x={68.64}
            y={pillY}
            width={26.88}
            height={pillHeight}
            rx={13.44}
            fill={eyeColor}
          />
          <g transform={`translate(149.28, 128) rotate(${starRotate}) scale(${starRadius}, ${starRadius * starScaleY})`}>
            <path d={STAR_PATH} fill={eyeColor} />
          </g>
        </motion.g>
      )}

      {statusColor && (
        <circle cx="192" cy="64" r="14" fill={statusColor} stroke={bodyColor} strokeWidth="6" />
      )}
    </motion.svg>
  );
};
