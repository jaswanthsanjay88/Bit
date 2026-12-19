import React, { useState } from 'react';
import { motion, useReducedMotion } from 'motion/react';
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

  return (
    <section id="comparison" className="w-full bg-white section-rhythm border-t border-[var(--line)]">
      <div className="container">
        <div className="text-center max-w-2xl mx-auto mb-16">
          <RevealText
            text="Cloud vs. BIT"
            as="h2"
            className="section-title text-[#0a0a0a] mb-6 text-balance text-center"
          />
          <Reveal delay={0.1}>
            <p className="text-[17px] text-[#6b6b6b] leading-relaxed mx-auto text-pretty">
              Why one local phone agent replaces server lock-in.
            </p>
          </Reveal>
        </div>

        <div className="w-full overflow-hidden border-t border-[var(--line)]">
          <div className="grid grid-cols-1 md:grid-cols-2 pb-4 pt-2 border-b border-[var(--line)]">
            <div className="px-5 sm:px-8 py-2 text-xs uppercase tracking-wider text-[#6b6b6b] font-medium font-mono">
              Cloud Chat Apps
            </div>
            <div className="px-5 sm:px-8 py-2 text-xs uppercase tracking-wider text-[#0a0a0a] font-semibold flex items-center justify-between font-mono">
              <span>BIT on Android</span>
              <span className="text-[12px] text-[#6b6b6b]">Local + BYOK</span>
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
                  <div className="p-5 sm:p-8 flex flex-col justify-start text-left">
                    <div className="text-xs uppercase tracking-wider text-[#6b6b6b] font-medium mb-2">
                      {row.dimension}
                    </div>
                    <div className="flex items-start gap-3">
                      <span className="text-[#6b6b6b] text-sm font-mono mt-0.5 shrink-0 opacity-80">
                        ✕
                      </span>
                      <div className="text-[16px] text-[#6b6b6b] leading-relaxed">
                        {row.strikethrough ? (
                          <span className="line-through decoration-[#a3a3a3] decoration-1">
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
                      backgroundColor: isHovered ? '#fafafa' : '#ffffff',
                    }}
                    transition={{ duration: 0.2 }}
                    className="p-5 sm:p-8 flex flex-col justify-start text-left border-t md:border-t-0 md:border-l border-[var(--line)] relative"
                  >
                    <div className="text-xs uppercase tracking-wider text-[#6b6b6b] font-medium mb-2">
                      {row.dimension}
                    </div>
                    <div className="flex items-start gap-3">
                      <motion.span
                        animate={{
                          scale: isHovered && !shouldReduceMotion ? 1.2 : 1,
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
