import React, { useRef, useState } from 'react';
import { motion, AnimatePresence, useScroll, useMotionValueEvent, useReducedMotion } from 'motion/react';
import { Phone } from '../ui/Phone';
import { Tilt } from '../motion/Tilt';
import { ease } from '../../lib/motion';

interface FeatureStep {
  id: string;
  stepNum: string;
  eyebrow: string;
  title: string;
  description: string;
  bullets: string[];
  imageSrc: string;
  imageAlt: string;
}

const FEATURE_STEPS: FeatureStep[] = [
  {
    id: 'workspace',
    stepNum: '01',
    eyebrow: 'Agents & Code',
    title: 'Builds and runs code on your phone',
    description:
      'Give BIT a task in plain words. It plans steps, writes files, and runs commands inside its Linux PRoot space.',
    bullets: [
      'Streams code blocks with syntax highlighting and live token speed.',
      'Uses tool approvals and shadow-git checkpoints before workspace edits.',
    ],
    imageSrc: '/img/shot_chat.png',
    imageAlt: 'BIT chat streaming Python code output',
  },
  {
    id: 'models',
    stepNum: '02',
    eyebrow: 'Model Store',
    title: 'Local weights or your own cloud key',
    description:
      'Download GGUF, 1-bit BitNet, vision, and image models from the Model Store. You can also connect your own API key.',
    bullets: [
      'Checks the SHA-256 hash on every downloaded model file.',
      'Supports Qwen 3.5, Gemma 4, Bonsai 1-bit, and Liquid LFM2.5.',
    ],
    imageSrc: '/img/shot_store.png',
    imageAlt: 'BIT Model Store screen with Liquid Glass bottom bar',
  },
  {
    id: 'voice',
    stepNum: '03',
    eyebrow: 'Offline Voice',
    title: 'Talk hands-free without internet',
    description:
      'Cactus Whistle turns your voice into text on the phone. Kokoro and Piper read replies back with zero audio upload.',
    bullets: [
      'Cactus Whistle STT runs locally in 16.9 MB across 7 languages.',
      'Select Kokoro multi-voice neural speech or Piper US Amy TTS.',
    ],
    imageSrc: '/img/shot_voice.png',
    imageAlt: 'BIT Voice settings showing Piper and Kokoro TTS',
  },
  {
    id: 'memory',
    stepNum: '04',
    eyebrow: 'Memory, Skills & Updates',
    title: 'Keeps notes and updates cleanly',
    description:
      'BIT saves project facts to MEMORY.md and cleans old notes with Auto Dream. Manage skills, MCP servers, offline mode, and updates in Settings.',
    bullets: [
      'Stores memory in plain Markdown files that you can inspect and edit.',
      'APK installs check GitHub Releases for simple in-app update prompts.',
    ],
    imageSrc: '/img/shot_settings.png',
    imageAlt: 'BIT Settings screen showing operating mode, skills, MCP servers, and GitHub',
  },
];

export const PinnedFeatureScroll: React.FC = () => {
  const containerRef = useRef<HTMLDivElement>(null);
  const shouldReduceMotion = useReducedMotion();
  const [activeStep, setActiveStep] = useState(0);

  const { scrollYProgress } = useScroll({
    target: containerRef,
    offset: ['start start', 'end end'],
  });

  useMotionValueEvent(scrollYProgress, 'change', (latest) => {
    if (typeof window !== 'undefined' && window.innerWidth >= 1024) {
      if (latest < 0.25) {
        setActiveStep(0);
      } else if (latest < 0.5) {
        setActiveStep(1);
      } else if (latest < 0.75) {
        setActiveStep(2);
      } else {
        setActiveStep(3);
      }
    }
  });

  const handleStepClick = (idx: number) => {
    setActiveStep(idx);
    if (containerRef.current && typeof window !== 'undefined' && window.innerWidth >= 1024) {
      const rect = containerRef.current.getBoundingClientRect();
      const scrollTop = window.pageYOffset || document.documentElement.scrollTop;
      const containerTop = rect.top + scrollTop;
      const totalScrollable = containerRef.current.offsetHeight - window.innerHeight;
      const targetProgress = idx === 0 ? 0.05 : idx === 1 ? 0.37 : idx === 2 ? 0.62 : 0.92;
      const targetScroll = containerTop + targetProgress * totalScrollable;
      window.scrollTo({ top: targetScroll, behavior: 'smooth' });
    }
  };

  const current = FEATURE_STEPS[activeStep];

  return (
    <section
      ref={containerRef}
      id="features"
      className="relative w-full bg-white lg:h-[300vh] py-16 sm:py-20 lg:py-0 border-t border-[var(--line)]"
    >
      <div className="lg:sticky lg:top-0 lg:h-screen flex items-center justify-center">
        <div className="container w-full">
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-10 lg:gap-16 items-center">
            <div className="flex flex-col justify-center text-left">
              <div className="flex items-center justify-between mb-6">
                <span className="text-xs font-mono font-medium tracking-wider uppercase text-[#0a0a0a]">
                  {current.stepNum} {current.eyebrow}
                </span>

                <div className="flex items-center gap-1.5">
                  {FEATURE_STEPS.map((step, idx) => (
                    <button
                      key={step.id}
                      onClick={() => handleStepClick(idx)}
                      aria-label={`Switch to ${step.title}`}
                      className={`h-1.5 rounded-full transition-all duration-300 cursor-pointer ${
                        activeStep === idx
                          ? 'w-6 bg-[#0a0a0a]'
                          : 'w-2 bg-[var(--line-strong)] hover:bg-[#6b6b6b]'
                      }`}
                    />
                  ))}
                </div>
              </div>

              <AnimatePresence mode="wait">
                <motion.div
                  key={current.id}
                  initial={shouldReduceMotion ? { opacity: 1 } : { opacity: 0, y: 12 }}
                  animate={{ opacity: 1, y: 0 }}
                  exit={shouldReduceMotion ? { opacity: 0 } : { opacity: 0, y: -12 }}
                  transition={{ duration: 0.3, ease }}
                >
                  <h2
                    className="section-title text-[#0a0a0a] text-balance mb-6"
                    style={{ fontSize: 'clamp(2.8rem, 5.6vw, 5.2rem)', lineHeight: 0.92 }}
                  >
                    {current.title}
                  </h2>

                  <p className="text-[17px] text-[#6b6b6b] leading-relaxed mb-8">
                    {current.description}
                  </p>

                  <div className="space-y-3.5">
                    {current.bullets.map((bullet, idx) => (
                      <div key={idx} className="flex items-start gap-3">
                        <span
                          className="w-1.5 h-1.5 rounded-full bg-[#0a0a0a] shrink-0 mt-2"
                          aria-hidden="true"
                        />
                        <span className="text-[16px] sm:text-[17px] text-[#44403C] leading-snug">
                          {bullet}
                        </span>
                      </div>
                    ))}
                  </div>
                </motion.div>
              </AnimatePresence>

              <div className="hidden lg:flex items-center gap-2 pt-10">
                {FEATURE_STEPS.map((_, idx) => (
                  <div
                    key={idx}
                    className={`h-1 rounded-full transition-all duration-300 ${
                      activeStep === idx
                        ? 'w-8 bg-[#0a0a0a]'
                        : 'w-2 bg-[var(--line-strong)]'
                    }`}
                  />
                ))}
                <span className="text-[11px] font-mono text-[#a3a3a3] ml-2">
                  Scroll or tap dots to inspect screens
                </span>
              </div>
            </div>

            <div className="flex justify-center items-center">
              <Tilt maxTilt={4} className="relative">
                <Phone variant="static" size="lg">
                  <AnimatePresence mode="wait">
                    <motion.div
                      key={current.id}
                      initial={shouldReduceMotion ? false : { opacity: 0 }}
                      animate={{ opacity: 1 }}
                      exit={{ opacity: 0 }}
                      transition={{ duration: 0.25 }}
                      className="w-full h-full"
                    >
                      <img
                        src={current.imageSrc}
                        alt={current.imageAlt}
                        className="w-full h-full object-cover object-top"
                      />
                    </motion.div>
                  </AnimatePresence>
                </Phone>
              </Tilt>
            </div>
          </div>
        </div>
      </div>
    </section>
  );
};
