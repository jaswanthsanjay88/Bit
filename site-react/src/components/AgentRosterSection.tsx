import React, { useEffect, useState } from 'react';
import { motion, useReducedMotion } from 'motion/react';
import { RevealText } from './motion/RevealText';
import { Reveal } from './motion/Reveal';
import { LiveBitBot, type BotExpression } from './LiveBitBot';
import { ease } from '../lib/motion';

interface AgentRole {
  index: string;
  id: string;
  work: string;
  agent: string;
  summary: string;
  tools: string;
  expression: BotExpression;
}

const AGENT_ROLES: AgentRole[] = [
  {
    index: '01',
    id: 'planner',
    work: 'For task breakdown',
    agent: 'Planner Agent',
    summary: 'Splits a big request into clear steps before any file changes.',
    tools: 'Plan mode · Ask user · Step list',
    expression: 'thinking',
  },
  {
    index: '02',
    id: 'research',
    work: 'For web lookup',
    agent: 'Research Agent',
    summary: 'Searches the web, reads pages, and checks facts with dates.',
    tools: 'Web search · Page fetch · Citations',
    expression: 'searching',
  },
  {
    index: '03',
    id: 'code',
    work: 'For code & builds',
    agent: 'Code Agent',
    summary: 'Reads files, applies edits, and runs commands in the Linux space.',
    tools: 'File editor · PRoot Linux · Git',
    expression: 'coding',
  },
  {
    index: '04',
    id: 'review',
    work: 'For verification',
    agent: 'Review Agent',
    summary: 'Checks code diffs, runs tests, and flags issues early.',
    tools: 'Git diff · Test runner · Checks',
    expression: 'reviewing',
  },
  {
    index: '05',
    id: 'memory',
    work: 'For long-term notes',
    agent: 'Memory Agent',
    summary: 'Writes notes to MEMORY.md and cleans old notes in the background.',
    tools: 'Markdown vault · Auto Dream · RAG',
    expression: 'memory',
  },
  {
    index: '06',
    id: 'voice',
    work: 'For spoken dialogue',
    agent: 'Voice Agent',
    summary: 'Hears speech with Cactus Whistle and speaks replies with Kokoro or Piper.',
    tools: 'Cactus Whistle · Kokoro · Piper',
    expression: 'listening',
  },
];

const AgentPreview: React.FC<{ id: string; tick: number }> = ({ id, tick }) => {
  const step = tick % 3;
  if (id === 'planner') {
    const items = ['Read repo', 'Write plan', 'Check tests'];
    return (
      <div className="flex flex-wrap gap-1.5 mt-4 font-mono text-[11px]">
        {items.map((label, i) => (
          <span
            key={label}
            className={`px-2 py-0.5 rounded-full border transition-colors duration-200 ${
              i <= step
                ? 'bg-[#0a0a0a] text-white border-[#0a0a0a]'
                : 'bg-white text-[#4a4a4e] border-[var(--line-strong)]'
            }`}
          >
            {i <= step ? '✓ ' : '· '}
            {label}
          </span>
        ))}
      </div>
    );
  }
  if (id === 'research') {
    const chips = ['docs', 'github', 'sources'];
    return (
      <div className="flex flex-wrap gap-1.5 mt-4 font-mono text-[11px]">
        {chips.map((c, i) => (
          <span
            key={c}
            className={`px-2 py-0.5 rounded border transition-all duration-200 ${
              i === step
                ? 'border-[#0a0a0a] text-[#0a0a0a] bg-[#f4f4f5]'
                : 'border-[var(--line)] text-[#4a4a4e] bg-white'
            }`}
          >
            [{i + 1}] {c}
          </span>
        ))}
      </div>
    );
  }
  if (id === 'code') {
    const lines = ['+ write main.py', '$ pytest -q', '✓ 12 passed'];
    return (
      <div className="mt-4 px-2.5 py-1.5 rounded bg-[#0a0a0a] text-white font-mono text-[11px] truncate">
        {lines[step]}
      </div>
    );
  }
  if (id === 'review') {
    const checks = ['diff clean', 'types ok', 'ready'];
    return (
      <div className="flex items-center gap-2 mt-4 font-mono text-[11px] text-[#0a0a0a]">
        <span className="inline-block w-1.5 h-1.5 rounded-full bg-emerald-600" />
        <span>{checks[step]}</span>
      </div>
    );
  }
  if (id === 'memory') {
    const states = ['MEMORY.md updated', '2 stale merged', 'Index synced'];
    return (
      <div className="flex items-center gap-2 mt-4 font-mono text-[11px] text-[#4a4a4e]">
        <span className="px-2 py-0.5 rounded bg-[#f4f4f5] border border-[var(--line)] text-[#0a0a0a]">
          {states[step]}
        </span>
      </div>
    );
  }
  return (
    <div className="flex items-end gap-1 h-5 mt-4" aria-hidden="true">
      {[0, 1, 2, 3, 4].map((i) => {
        const heights = ['35%', '75%', '100%', '60%', '40%'];
        const active = (step + i) % 3 === 0;
        return (
          <span
            key={i}
            className={`w-1 rounded-full transition-all duration-300 ${
              active ? 'bg-[#0a0a0a]' : 'bg-[#0a0a0a]/30'
            }`}
            style={{ height: active ? heights[i] : '30%' }}
          />
        );
      })}
      <span className="ml-2 text-[11px] font-mono text-[#4a4a4e]">16.9 MB local</span>
    </div>
  );
};

export const AgentRosterSection: React.FC = () => {
  const shouldReduceMotion = useReducedMotion();
  const [tick, setTick] = useState(0);

  useEffect(() => {
    if (shouldReduceMotion) return;
    const id = window.setInterval(() => setTick((t) => t + 1), 1150);
    return () => window.clearInterval(id);
  }, [shouldReduceMotion]);

  return (
    <section id="agents" className="w-full bg-white section-rhythm border-t border-[var(--line)]">
      <div className="container">
        <div className="text-center max-w-2xl mx-auto mb-14">
          <RevealText
            text="Right Agent. Right Job."
            as="h2"
            className="section-title text-[#0a0a0a] mb-6 text-balance text-center"
          />
          <Reveal delay={0.1}>
            <p className="text-[17px] text-[#4a4a4e] leading-relaxed mx-auto text-pretty">
              You give BIT one task. BIT assigns each part to a focused agent and runs separate jobs in parallel.
            </p>
          </Reveal>
          <div className="mt-4 inline-flex items-center gap-2 px-3 py-1 rounded-full border border-[var(--line-strong)] text-xs font-mono text-[#0a0a0a]">
            <span className="w-1.5 h-1.5 rounded-full bg-emerald-600 animate-pulse" />
            <span>Up to 3 sub-agents running in parallel</span>
          </div>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 border-t border-l border-[var(--line)]">
          {AGENT_ROLES.map((item, idx) => (
            <motion.div
              key={item.index}
              initial={shouldReduceMotion ? false : { opacity: 0, y: 14 }}
              whileInView={{ opacity: 1, y: 0 }}
              viewport={{ once: true, amount: 0.2 }}
              transition={{ duration: 0.45, delay: idx * 0.05, ease }}
              className="p-6 sm:p-8 border-r border-b border-[var(--line)] bg-white hover:bg-[#fafafa] transition-colors flex flex-col justify-between text-left"
            >
              <div>
                <div className="flex items-center justify-between gap-3 mb-4">
                  <span className="text-xs font-mono uppercase tracking-wider text-[#4a4a4e]">
                    {item.work}
                  </span>
                  <LiveBitBot expression={item.expression} size={28} trackCursor={false} />
                </div>

                <h3 className="text-xl font-semibold text-[#0a0a0a] tracking-tight mb-2.5">
                  {item.agent}
                </h3>

                <p className="text-[15.5px] text-[#4a4a4e] leading-relaxed">
                  {item.summary}
                </p>

                <AgentPreview id={item.id} tick={tick} />
              </div>

              <div className="mt-6 pt-4 border-t border-[var(--line)] text-xs font-mono text-[#4a4a4e]">
                {item.tools}
              </div>
            </motion.div>
          ))}
        </div>
      </div>
    </section>
  );
};
