import React, { useState } from 'react';
import { motion, useReducedMotion } from 'motion/react';
import { Plane, Wifi } from 'lucide-react';
import { RevealText } from './motion/RevealText';
import { Reveal } from './motion/Reveal';
import { ease, spring } from '../lib/motion';

interface ComparisonRow {
  dimension: string;
  cloudText: string;
  bitText: string;
  strikethrough?: boolean;
}

const COMPARISON_ROWS: ComparisonRow[] = [
  {
    dimension: 'Privacy',
    cloudText: 'Sends every prompt, file, and audio clip to remote servers.',
    bitText: 'Runs offline mode on device with zero outbound traffic. Optional cloud calls go directly to your chosen provider.',
  },
  {
    dimension: 'Workspace & Tools',
    cloudText: 'Gives you chat text without local file or Linux tools.',
    bitText: 'Edits project files, runs Git and PRoot Linux commands, and dispatches specialist sub-agents on your phone.',
  },
  {
    dimension: 'Updates & Models',
    cloudText: 'Locks model access behind vendor accounts and fixed apps.',
    bitText: 'Runs verified GGUF and 1-bit models locally, or connects your own API key. Updates cleanly via Play or GitHub.',
  },
  {
    dimension: 'Cost',
    cloudText: '$20 or more each month for a subscription.',
    bitText: '$0 for the app. Free and open source under Apache 2.0.',
    strikethrough: true,
  },
];

export const UserPainComparison: React.FC = () => {
  const shouldReduceMotion = useReducedMotion();
  const [hoveredIdx, setHoveredIdx] = useState<number | null>(null);
  const [airplaneMode, setAirplaneMode] = useState(false);

  return (
    <section id="comparison" className="w-full bg-white section-rhythm border-t border-[var(--line)]">
      <div className="container">
        <div className="text-center max-w-2xl mx-auto mb-10">
          <RevealText
            text="Cloud vs. BIT"
            as="h2"
            className="section-title text-[#0a0a0a] mb-6 text-balance text-center"
          />
          <Reveal delay={0.1}>
            <p className="text-[17px] text-[#4a4a4e] leading-relaxed mx-auto text-pretty">
              Flip Airplane Mode to see what happens when the network drops.
            </p>
          </Reveal>
        </div>

        <div className="flex items-center justify-center mb-10">
          <button
            type="button"
            role="switch"
            aria-checked={airplaneMode}
            onClick={() => setAirplaneMode((v) => !v)}
            className={`inline-flex items-center gap-3 px-4 py-2 rounded-full border transition-colors duration-200 cursor-pointer focus-ring ${
              airplaneMode
                ? 'bg-[#0a0a0a] text-white border-[#0a0a0a]'
                : 'bg-white text-[#0a0a0a] border-[var(--line-strong)] hover:bg-[#fafafa]'
            }`}
          >
            {airplaneMode ? (
              <Plane className="w-4 h-4 rotate-45" />
            ) : (
              <Wifi className="w-4 h-4" />
            )}
            <span className="text-sm font-medium">
              {airplaneMode ? 'Airplane Mode: ON' : 'Airplane Mode: OFF'}
            </span>
            <span
              className={`relative w-10 h-5 rounded-full transition-colors duration-200 flex items-center px-0.5 ${
                airplaneMode ? 'bg-white/25' : 'bg-black/15'
              }`}
            >
              <motion.span
                layout
                transition={spring}
                className={`w-4 h-4 rounded-full bg-white shadow-sm ${
                  airplaneMode ? 'ml-auto' : 'ml-0'
                }`}
              />
            </span>
          </button>
        </div>

        <div className="w-full overflow-hidden border-t border-[var(--line)]">
          <div className="grid grid-cols-1 md:grid-cols-2 pb-4 pt-2 border-b border-[var(--line)]">
            <div className="px-5 sm:px-8 py-2 text-xs uppercase tracking-wider text-[#4a4a4e] font-medium font-mono flex items-center justify-between">
              <span>Cloud Chat Apps</span>
              <span
                className={`text-[11px] font-mono ${
                  airplaneMode ? 'text-red-600 font-semibold' : 'text-[#4a4a4e]'
                }`}
              >
                {airplaneMode ? 'No connection · Stopped' : 'Needs internet'}
              </span>
            </div>
            <div className="px-5 sm:px-8 py-2 text-xs uppercase tracking-wider text-[#0a0a0a] font-semibold flex items-center justify-between font-mono">
              <span>BIT on Android</span>
              <span className="text-[11px] font-mono inline-flex items-center gap-1.5 text-emerald-700">
                <span className="w-1.5 h-1.5 rounded-full bg-emerald-600" />
                {airplaneMode ? 'Running offline · 0 B sent' : 'Local + BYOK'}
              </span>
            </div>
          </div>

          <div className="divide-y divide-[var(--line)] border-b border-[var(--line)]">
            {COMPARISON_ROWS.map((row, idx) => {
              const isHovered = hoveredIdx === idx;

              return (
                <motion.div
                  key={idx}
                  initial={shouldReduceMotion ? false : { opacity: 0, y: 16 }}
                  whileInView={{ opacity: 1, y: 0 }}
                  viewport={{ once: true, amount: 0.3 }}
                  transition={{ duration: 0.5, delay: idx * 0.09, ease }}
                  onMouseEnter={() => setHoveredIdx(idx)}
                  onMouseLeave={() => setHoveredIdx(null)}
                  className="grid grid-cols-1 md:grid-cols-2 relative group items-stretch"
                >
                  <div
                    className={`p-5 sm:p-8 flex flex-col justify-start text-left transition-all duration-300 ${
                      airplaneMode ? 'opacity-40 bg-[#fafafa]' : 'opacity-100 bg-white'
                    }`}
                  >
                    <div className="text-xs uppercase tracking-wider text-[#4a4a4e] font-medium mb-2">
                      {row.dimension}
                    </div>
                    <div className="flex items-start gap-3">
                      <span className="text-[#4a4a4e] text-sm font-mono mt-0.5 shrink-0">
                        ✕
                      </span>
                      <div className="text-[16px] text-[#4a4a4e] leading-relaxed">
                        {airplaneMode ? (
                          <span className="line-through decoration-red-500/70">
                            {row.cloudText}
                          </span>
                        ) : row.strikethrough ? (
                          <span className="line-through decoration-[#6b6b70] decoration-1">
                            {row.cloudText}
                          </span>
                        ) : (
                          row.cloudText
                        )}
                      </div>
                    </div>
                  </div>

                  <motion.div
                    animate={{
                      backgroundColor: airplaneMode || isHovered ? '#fafafa' : '#ffffff',
                    }}
                    transition={{ duration: 0.2 }}
                    className="p-5 sm:p-8 flex flex-col justify-start text-left border-t md:border-t-0 md:border-l border-[var(--line)] relative"
                  >
                    <div className="text-xs uppercase tracking-wider text-[#4a4a4e] font-medium mb-2">
                      {row.dimension}
                    </div>
                    <div className="flex items-start gap-3">
                      <motion.span
                        animate={{
                          scale: (isHovered || airplaneMode) && !shouldReduceMotion ? 1.15 : 1,
                        }}
                        transition={spring}
                        className="text-[#0a0a0a] text-sm font-mono mt-0.5 shrink-0"
                      >
                        ✓
                      </motion.span>
                      <div className="text-[16px] text-[#0a0a0a] font-medium leading-relaxed">
                        {row.bitText}
                      </div>
                    </div>
                  </motion.div>
                </motion.div>
              );
            })}
          </div>
        </div>
      </div>
    </section>
  );
};
