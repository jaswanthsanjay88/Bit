import React, { useRef } from 'react';
import { motion, useScroll, useTransform, useReducedMotion } from 'motion/react';
import { Download } from 'lucide-react';
import { PlayStoreIcon } from './PlayStoreIcon';
import { GithubIcon } from './GithubIcon';
import { Button } from './ui/Button';
import { Phone } from './ui/Phone';
import { Magnetic } from './motion/Magnetic';
import { Tilt } from './motion/Tilt';
import { ease } from '../lib/motion';

export const Hero: React.FC = () => {
  const shouldReduceMotion = useReducedMotion();
  const heroRef = useRef<HTMLElement>(null);

  const hasSeenIntro = (() => {
    try {
      return !!sessionStorage.getItem('bit-intro-seen');
    } catch {
      return false;
    }
  })();
  const skipMotionInitial = shouldReduceMotion || !hasSeenIntro;

  const { scrollYProgress } = useScroll({
    target: heroRef,
    offset: ['start start', 'end start'],
  });

  const phoneY = useTransform(scrollYProgress, [0, 1], [0, 48]);
  const phoneScale = useTransform(scrollYProgress, [0, 0.8], [1, 0.97]);

  const renderInteractiveWords = (text: string) => {
    return text.split(' ').map((word, wordIdx, arr) => (
      <span key={wordIdx} className="inline-block whitespace-nowrap">
        {word.split('').map((char, charIdx) => (
          <span key={charIdx} className="letter-interactive select-none">
            {char}
          </span>
        ))}
        {wordIdx < arr.length - 1 && <span className="inline-block">&nbsp;</span>}
      </span>
    ));
  };

  return (
    <section
      ref={heroRef}
      className="relative w-full bg-white pt-28 sm:pt-36 md:pt-40 pb-0 overflow-hidden text-center"
    >
      <div className="container">
        <div className="w-full flex flex-col items-center justify-center relative z-10">
          <div className="overflow-hidden w-full flex justify-center">
            <motion.div
              data-hero-line
              initial={skipMotionInitial ? false : { y: '110%' }}
              animate={{ y: '0%' }}
              transition={{ duration: 0.85, delay: 0.1, ease }}
              className="display tracking-[-0.02em] text-[#0a0a0a] text-center"
            >
              {renderInteractiveWords('AN AGENT THAT LIVES')}
            </motion.div>
          </div>

          <div className="overflow-hidden w-full flex justify-center mt-1 sm:mt-2">
            <motion.div
              data-hero-line
              initial={skipMotionInitial ? false : { y: '110%' }}
              animate={{ y: '0%' }}
              transition={{ duration: 0.85, delay: 0.18, ease }}
              className="display tracking-[-0.02em] text-[#0a0a0a] text-center"
            >
              {renderInteractiveWords('ON YOUR PHONE.')}
            </motion.div>
          </div>
        </div>

        <motion.p
          data-hero-fade
          initial={skipMotionInitial ? false : { opacity: 0, y: 12 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.55, delay: 0.35, ease }}
          className="text-[1.15rem] sm:text-[1.25rem] text-[#6b6b6b] leading-relaxed max-w-2xl mx-auto mt-6 sm:mt-8 mb-8 sm:mb-10 text-balance font-normal"
        >
          Give BIT a task and it works step by step. Run local models on your device, or connect your own cloud API key.
        </motion.p>

        <motion.div
          data-hero-fade
          initial={skipMotionInitial ? false : { opacity: 0, y: 12 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.55, delay: 0.45, ease }}
          className="flex flex-col sm:flex-row items-center justify-center gap-3 sm:gap-4 mb-12 sm:mb-16 relative z-30"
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
              icon={<Download className="w-4 h-4 text-[#6b6b6b]" />}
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
              icon={<GithubIcon className="w-4 h-4 text-[#6b6b6b]" />}
              className="w-full sm:w-auto"
            >
              GitHub
            </Button>
          </Magnetic>
        </motion.div>

        <motion.div
          data-hero-phone
          initial={skipMotionInitial ? false : { opacity: 0, y: 80 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.9, delay: 0.55, ease }}
          style={shouldReduceMotion ? {} : { y: phoneY, scale: phoneScale }}
          className="relative flex justify-center items-center -mb-24 sm:-mb-28 md:-mb-32 z-20"
        >
          <Tilt maxTilt={4} className="relative">
            <Phone
              variant="static"
              size="hero"
              priority={true}
              src="/img/shot_new_chat.png"
              alt="BIT new chat screen with Bit-Bot logo"
            />
          </Tilt>
        </motion.div>
      </div>
    </section>
  );
};
