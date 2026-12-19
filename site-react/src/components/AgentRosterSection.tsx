import React from 'react';
import { motion, useReducedMotion } from 'motion/react';
import { RevealText } from './motion/RevealText';
import { Reveal } from './motion/Reveal';
import { ease } from '../lib/motion';

interface AgentRole {
  index: string;
  work: string;
  agent: string;
  summary: string;
  tools: string;
}

const AGENT_ROLES: AgentRole[] = [
  {
    index: '01',
    work: 'For task breakdown',
    agent: 'Planner Agent',
    summary: 'Splits a big request into clear steps before any file changes.',
    tools: 'Plan mode · Ask user · Step list',
  },
  {
    index: '02',
    work: 'For web lookup',
    agent: 'Research Agent',
    summary: 'Searches the web, reads pages, and checks facts with dates.',
    tools: 'Web search · Page fetch · Citations',
  },
  {
    index: '03',
    work: 'For code & builds',
    agent: 'Code Agent',
    summary: 'Reads files, applies edits, and runs commands in the Linux space.',
    tools: 'File editor · PRoot Linux · Git',
  },
  {
    index: '04',
    work: 'For verification',
    agent: 'Review Agent',
    summary: 'Checks code diffs, runs tests, and flags issues early.',
    tools: 'Git diff · Test runner · Checks',
  },
  {
    index: '05',
    work: 'For long-term notes',
    agent: 'Memory Agent',
    summary: 'Writes notes to MEMORY.md and cleans old notes in the background.',
    tools: 'Markdown vault · Auto Dream · RAG',
  },
  {
    index: '06',
    work: 'For spoken dialogue',
    agent: 'Voice Agent',
    summary: 'Hears speech with Cactus Whistle and speaks replies with Kokoro or Piper.',
    tools: 'Cactus Whistle · Kokoro · Piper',
  },
];

export const AgentRosterSection: React.FC = () => {
  const shouldReduceMotion = useReducedMotion();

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
            <p className="text-[17px] text-[#6b6b6b] leading-relaxed mx-auto text-pretty">
              You give BIT one task. BIT assigns each part to a focused agent and runs separate jobs in parallel.
            </p>
          </Reveal>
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
                  <span className="text-xs font-mono uppercase tracking-wider text-[#6b6b6b]">
                    {item.work}
                  </span>
                  <span className="text-xs font-mono text-[#a3a3a3]">
                    {item.index}
                  </span>
                </div>

                <h3 className="text-xl font-semibold text-[#0a0a0a] tracking-tight mb-2.5">
                  {item.agent}
                </h3>

                <p className="text-[15.5px] text-[#6b6b6b] leading-relaxed">
                  {item.summary}
                </p>
              </div>

              <div className="mt-6 pt-4 border-t border-[var(--line)] text-xs font-mono text-[#6b6b6b]">
                {item.tools}
              </div>
            </motion.div>
          ))}
        </div>
      </div>
    </section>
  );
};
