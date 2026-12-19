import React, { useEffect, useRef, useState } from 'react';
import { motion, useScroll, useTransform, useReducedMotion } from 'motion/react';
import { Download, Star } from 'lucide-react';
import { PlayStoreIcon } from './PlayStoreIcon';
import { GithubIcon } from './GithubIcon';
import { LiveBitBot, type BotExpression } from './LiveBitBot';
import { Button } from './ui/Button';
import { Phone } from './ui/Phone';
import { Magnetic } from './motion/Magnetic';
import { Tilt } from './motion/Tilt';
import { ease } from '../lib/motion';

const HERO_MOODS: BotExpression[] = ['neutral', 'thinking', 'searching', 'coding', 'listening', 'happy'];

export const Hero: React.FC = () => {
  const shouldReduceMotion = useReducedMotion();
  const heroRef = useRef<HTMLElement>(null);
  const [moodIdx, setMoodIdx] = useState(0);
  const [stars, setStars] = useState<number | null>(null);

  const { scrollYProgress } = useScroll({
    target: heroRef,
    offset: ['start start', 'end start'],
  });

  const phoneY = useTransform(scrollYProgress, [0, 1], [0, 48]);
  const phoneScale = useTransform(scrollYProgress, [0, 0.8], [1, 0.97]);

  useEffect(() => {
    let active = true;
    fetch('https://api.github.com/repos/jaswanthsanjay88/Bit')
      .then((r) => (r.ok ? r.json() : null))
      .then((data) => {
        if (active && data && typeof data.stargazers_count === 'number') {
          setStars(data.stargazers_count);
        }
      })
      .catch(() => {
        // silent fallback: omit count when offline
      });
    return () => {
      active = false;
    };
  }, []);

  const currentMood = HERO_MOODS[moodIdx];

  const renderInteractiveWords = (text: string) =>
    text.split(' ').map((word, wordIdx, arr) => (
      <span key={wordIdx} className="inline-block whitespace-nowrap">
        {word.split('').map((char, charIdx) => (
          <span key={charIdx} className="letter-interactive select-none">
            {char}
          </span>
        ))}
        {wordIdx < arr.length - 1 && <span className="inline-block">&nbsp;</span>}
      </span>
    ));

  return (
    <section
      ref={heroRef}
      className="relative w-full bg-white pt-24 sm:pt-32 md:pt-36 pb-0 overflow-hidden text-center"
    >
      <div className="container">
        <motion.div
          initial={shouldReduceMotion ? false : { opacity: 0, scale: 0.85 }}
          animate={{ opacity: 1, scale: 1 }}
          transition={{ duration: 0.5, delay: 0.08, ease }}
          className="flex flex-col items-center justify-center mb-5 sm:mb-6"
        >
          <LiveBitBot
            expression={currentMood}
            size={64}
            trackCursor={true}
            onClick={() => setMoodIdx((i) => (i + 1) % HERO_MOODS.length)}
            title="Click to cycle BIT Bot expression"
          />
          <span className="mt-2 text-[11px] font-mono uppercase tracking-[0.16em] text-[#4a4a4e] select-none">
            {currentMood === 'neutral' ? 'Tap bot · Eyes follow cursor' : `Mood: ${currentMood}`}
          </span>
        </motion.div>

        <div className="w-full flex flex-col items-center justify-center relative z-10">
          <div className="overflow-hidden w-full flex justify-center">
            <motion.div
              initial={shouldReduceMotion ? false : { y: '110%' }}
              animate={{ y: '0%' }}
              transition={{ duration: 0.85, delay: 0.14, ease }}
              className="display tracking-[-0.02em] text-[#0a0a0a] text-center"
            >
              {renderInteractiveWords('AN AGENT THAT LIVES')}
            </motion.div>
          </div>

          <div className="overflow-hidden w-full flex justify-center mt-1 sm:mt-2">
            <motion.div
              initial={shouldReduceMotion ? false : { y: '110%' }}
              animate={{ y: '0%' }}
              transition={{ duration: 0.85, delay: 0.22, ease }}
              className="display tracking-[-0.02em] text-[#0a0a0a] text-center"
            >
              {renderInteractiveWords('ON YOUR PHONE.')}
            </motion.div>
          </div>
        </div>

        <motion.p
          initial={shouldReduceMotion ? false : { opacity: 0, y: 12 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.55, delay: 0.36, ease }}
          className="text-[1.15rem] sm:text-[1.25rem] text-[#4a4a4e] leading-relaxed max-w-2xl mx-auto mt-6 sm:mt-8 mb-7 sm:mb-8 text-balance font-normal"
        >
          Give BIT a task and it works step by step. Run local models on your device, or connect your own cloud API key.
        </motion.p>

        <motion.div
          initial={shouldReduceMotion ? false : { opacity: 0, y: 12 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.55, delay: 0.44, ease }}
          className="flex flex-col sm:flex-row items-center justify-center gap-3 sm:gap-4 mb-6 relative z-30"
        >
          <Magnetic maxDistance={6} radius={70}>
            <Button
              variant="primary"
              size="md"
              href="https://play.google.com/store/apps/details?id=com.bit.agent"
              target="_blank"
              rel="noreferrer"
              icon={<PlayStoreIcon className="w-4 h-4" />}
              className="w-full sm:w-auto shadow-sm"
            >
              Get it on Google Play
            </Button>
          </Magnetic>

          <Magnetic maxDistance={6} radius={70}>
            <Button
              variant="ghost"
              size="md"
              href="#download"
              icon={<Download className="w-4 h-4 text-[#4a4a4e]" />}
              className="w-full sm:w-auto"
            >
              Download APK
            </Button>
          </Magnetic>

          <Magnetic maxDistance={6} radius={70}>
            <Button
              variant="ghost"
              size="md"
              href="https://github.com/jaswanthsanjay88/Bit"
              target="_blank"
              rel="noreferrer"
              icon={<GithubIcon className="w-4 h-4 text-[#4a4a4e]" />}
              className="w-full sm:w-auto"
            >
              GitHub
            </Button>
          </Magnetic>
        </motion.div>

        <motion.div
          initial={shouldReduceMotion ? false : { opacity: 0, y: 8 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.45, delay: 0.52, ease }}
          className="flex flex-wrap items-center justify-center gap-x-4 gap-y-2 text-xs font-mono text-[#4a4a4e] mb-12 sm:mb-14"
        >
          <a
            href="https://play.google.com/store/apps/details?id=com.bit.agent"
            target="_blank"
            rel="noreferrer"
            className="inline-flex items-center gap-1.5 hover:text-[#0a0a0a] transition-colors"
          >
            <span className="w-1.5 h-1.5 rounded-full bg-emerald-600" />
            <span>Live on Google Play</span>
          </a>
          <span className="text-black/20">&bull;</span>
          <a
            href="https://github.com/jaswanthsanjay88/Bit/releases/latest"
            target="_blank"
            rel="noreferrer"
            className="hover:text-[#0a0a0a] transition-colors"
          >
            v2.2.2
          </a>
          {stars !== null && (
            <>
              <span className="text-black/20">&bull;</span>
              <a
                href="https://github.com/jaswanthsanjay88/Bit"
                target="_blank"
                rel="noreferrer"
                className="inline-flex items-center gap-1 hover:text-[#0a0a0a] transition-colors tabular-nums"
              >
                <Star className="w-3.5 h-3.5 fill-current" />
                <span>{stars.toLocaleString()} stars on GitHub</span>
              </a>
            </>
          )}
          <span className="text-black/20">&bull;</span>
          <span>Apache 2.0</span>
        </motion.div>

        <motion.div
          initial={shouldReduceMotion ? false : { opacity: 0, y: 80 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.9, delay: 0.58, ease }}
          style={shouldReduceMotion ? {} : { y: phoneY, scale: phoneScale }}
          className="relative flex justify-center items-center -mb-24 sm:-mb-28 md:-mb-32 z-20"
        >
          <div
            aria-hidden="true"
            className="pointer-events-none absolute -inset-x-10 top-6 bottom-12 mx-auto max-w-[420px] rounded-full blur-3xl opacity-35"
            style={{
              background:
                'radial-gradient(circle, rgba(10,10,10,0.22) 0%, rgba(10,10,10,0.06) 55%, rgba(255,255,255,0) 75%)',
            }}
          />
          <Tilt maxTilt={4} className="relative">
            <Phone variant="static" size="hero" priority={true}>
              <video
                src="/videos/hero_chat.mp4"
                poster="/img/shot_new_chat.png"
                autoPlay
                loop
                muted
                playsInline
                className="w-full h-full object-cover object-top"
              />
            </Phone>
          </Tilt>
        </motion.div>
      </div>
    </section>
  );
};
