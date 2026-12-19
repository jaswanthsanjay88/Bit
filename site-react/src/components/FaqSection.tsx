import React, { useState } from 'react';
import { motion, AnimatePresence, useReducedMotion } from 'motion/react';
import { RevealText } from './motion/RevealText';
import { Reveal } from './motion/Reveal';
import { ease, spring } from '../lib/motion';

interface FaqItem {
  id: string;
  question: string;
  answer: string;
}

const FAQS: FaqItem[] = [
  {
    id: 'offline',
    question: 'Does any data leave my phone?',
    answer:
      'When Offline Mode is on, BIT blocks all outbound network calls. Your prompts, files, memory notes, and voice audio stay on your phone. If you connect your own cloud API key, requests go directly from your device to that provider over HTTPS.',
  },
  {
    id: 'devices',
    question: 'Which Android phones work with BIT?',
    answer:
      'Any phone running Android 10 (API level 29) or newer with a 64-bit ARM64 processor works. Phones with 4 GB RAM run small models such as Bonsai 1.7B or Qwen 3.5 0.8B. Phones with 8 GB to 12 GB RAM run 4B to 9B models smoothly.',
  },
  {
    id: 'agents',
    question: 'How do multiple agents do different jobs?',
    answer:
      'BIT routes each task to the right agent role. One agent breaks tasks into steps, a research agent searches the web, a code agent edits files and runs Linux tools, and a review agent checks the changes.',
  },
  {
    id: 'models',
    question: 'Which models and voice engines are included?',
    answer:
      'BIT runs GGUF models with llama.cpp, 1-bit BitNet models with bitnet.cpp, and vision models with mmproj. Voice mode uses Cactus Whistle (16.9 MB) for offline speech recognition and Kokoro or Piper for offline neural speech.',
  },
  {
    id: 'updates',
    question: 'How do app updates and open source work?',
    answer:
      'BIT is free and open source under Apache 2.0 on GitHub with zero ads or tracking. Google Play installs update through the Play Store. APK installs from GitHub Releases open an in-app update sheet when a new version is ready.',
  },
];

export const FaqSection: React.FC = () => {
  const [openId, setOpenId] = useState<string | null>('offline');
  const [hoveredId, setHoveredId] = useState<string | null>(null);
  const shouldReduceMotion = useReducedMotion();

  const toggleFaq = (id: string) => {
    setOpenId((prev) => (prev === id ? null : id));
  };

  return (
    <section id="faq" className="w-full bg-white section-rhythm border-t border-[var(--line)]">
      <div className="container--narrow text-left">
        <div className="mb-6 w-full">
          <RevealText
            text="Frequently asked questions"
            as="h2"
            className="section-title text-[#0a0a0a] block w-full"
            style={{ fontSize: 'clamp(3rem, 7vw, 5.5rem)', lineHeight: 0.92 }}
          />
        </div>
        <Reveal delay={0.1}>
          <p className="text-[17px] text-[#6b6b6b] leading-relaxed mb-8">
            Plain answers about local models, agents, hardware limits, and privacy.
          </p>
        </Reveal>

        <div className="border-t border-[var(--line)]">
          {FAQS.map((faq) => {
            const isOpen = openId === faq.id;
            const isHovered = hoveredId === faq.id;

            return (
              <div
                key={faq.id}
                onMouseEnter={() => setHoveredId(faq.id)}
                onMouseLeave={() => setHoveredId(null)}
                className={`border-b transition-colors duration-200 ${
                  isHovered ? 'border-[var(--line-strong)]' : 'border-[var(--line)]'
                }`}
              >
                <button
                  type="button"
                  onClick={() => toggleFaq(faq.id)}
                  aria-expanded={isOpen}
                  aria-controls={`faq-answer-${faq.id}`}
                  id={`faq-btn-${faq.id}`}
                  className="w-full py-6 sm:py-7 text-left flex items-center justify-between gap-6 group cursor-pointer focus-ring rounded"
                >
                  <motion.span
                    animate={{
                      x: isHovered && !shouldReduceMotion ? 4 : 0,
                    }}
                    transition={{ duration: 0.18, ease }}
                    className="text-lg sm:text-[20px] font-medium text-[#0a0a0a] group-hover:text-black transition-colors leading-snug"
                  >
                    {faq.question}
                  </motion.span>

                  <div className="relative w-6 h-6 shrink-0 flex items-center justify-center text-[#0a0a0a]">
                    <span className="absolute w-3.5 h-[1.5px] bg-[#0a0a0a] rounded-full" />
                    <motion.span
                      animate={{
                        rotate: isOpen ? 90 : 0,
                        opacity: isOpen ? 0 : 1,
                      }}
                      transition={spring}
                      className="absolute w-[1.5px] h-3.5 bg-[#0a0a0a] rounded-full"
                    />
                  </div>
                </button>

                <AnimatePresence initial={false}>
                  {isOpen && (
                    <motion.div
                      id={`faq-answer-${faq.id}`}
                      role="region"
                      aria-labelledby={`faq-btn-${faq.id}`}
                      initial={{ height: 0, opacity: 0 }}
                      animate={{ height: 'auto', opacity: 1 }}
                      exit={{ height: 0, opacity: 0 }}
                      transition={{ duration: 0.35, ease }}
                      className="overflow-hidden"
                    >
                      <motion.div
                        initial={shouldReduceMotion ? false : { y: 6, opacity: 0 }}
                        animate={{ y: 0, opacity: 1 }}
                        transition={{ duration: 0.3, delay: 0.06, ease }}
                        className="pb-7 pr-8 sm:pr-12 text-[16px] sm:text-[17px] text-[#6b6b6b] leading-relaxed"
                      >
                        {faq.answer}
                      </motion.div>
                    </motion.div>
                  )}
                </AnimatePresence>
              </div>
            );
          })}
        </div>
      </div>
    </section>
  );
};
