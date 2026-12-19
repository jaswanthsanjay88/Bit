import React, { useEffect, useState } from 'react';
import { MotionConfig } from 'motion/react';
import { Navbar } from './components/Navbar';
import { IntroSequence } from './components/IntroSequence';
import { Hero } from './components/Hero';
import { TrustRow } from './components/TrustRow';
import { ModelLogosRow } from './components/ModelLogosRow';
import { AgentRosterSection } from './components/AgentRosterSection';
import { FeatureStories } from './components/FeatureStories';
import { UserPainComparison } from './components/UserPainComparison';
import { SimpleHowItWorks } from './components/SimpleHowItWorks';
import { FaqSection } from './components/FaqSection';
import { FinalCta } from './components/FinalCta';
import { Footer } from './components/Footer';
import { LiveBitBot, type BotExpression } from './components/LiveBitBot';
import { CustomCursor } from './components/motion/CustomCursor';
import { ScrollProgress } from './components/motion/ScrollProgress';
import { useLenis } from './lib/useLenis';

const MOOD_LABELS: Record<BotExpression, string> = {
  neutral: 'Ready',
  thinking: 'Planner',
  searching: 'Research',
  coding: 'Code',
  reviewing: 'Review',
  memory: 'Memory',
  listening: 'Listening',
  happy: 'Done',
};

export function App() {
  useLenis();
  const [scrollMood, setScrollMood] = useState<BotExpression>('neutral');
  const [showFloatingBot, setShowFloatingBot] = useState(false);

  useEffect(() => {
    document.documentElement.classList.remove('dark');
  }, []);

  useEffect(() => {
    const onScroll = () => {
      const y = window.scrollY;
      setShowFloatingBot(y > 520);

      const sections: Array<{ id: string; mood: BotExpression }> = [
        { id: 'download', mood: 'happy' },
        { id: 'faq', mood: 'searching' },
        { id: 'how-it-works', mood: 'thinking' },
        { id: 'comparison', mood: 'reviewing' },
        { id: 'features', mood: 'coding' },
        { id: 'agents', mood: 'thinking' },
      ];

      for (const s of sections) {
        const el = document.getElementById(s.id);
        if (el) {
          const rect = el.getBoundingClientRect();
          if (rect.top <= window.innerHeight * 0.45 && rect.bottom >= 120) {
            setScrollMood(s.mood);
            return;
          }
        }
      }
      setScrollMood('neutral');
    };

    window.addEventListener('scroll', onScroll, { passive: true });
    onScroll();
    return () => window.removeEventListener('scroll', onScroll);
  }, []);

  return (
    <MotionConfig reducedMotion="user">
      <div className="min-h-screen bg-white text-[#0a0a0a] font-sans antialiased selection:bg-[#0a0a0a] selection:text-white flex flex-col">
        <IntroSequence />
        <CustomCursor />
        <ScrollProgress />
        <Navbar />

        <main className="flex-grow">
          <Hero />
          <TrustRow />
          <ModelLogosRow />
          <AgentRosterSection />
          <FeatureStories />
          <UserPainComparison />
          <SimpleHowItWorks />
          <FaqSection />
          <FinalCta />
        </main>

        <Footer />

        {showFloatingBot && (
          <a
            href="#"
            aria-label={`BIT Bot mood: ${MOOD_LABELS[scrollMood]}. Back to top.`}
            className="hidden sm:inline-flex items-center gap-2 fixed bottom-5 right-5 z-40 pl-1.5 pr-3.5 py-1.5 rounded-full bg-white/95 backdrop-blur border border-[var(--line-strong)] shadow-lg hover:bg-[#fafafa] transition-colors"
          >
            <LiveBitBot expression={scrollMood} size={28} trackCursor={true} />
            <span className="text-xs font-mono text-[#0a0a0a]">
              {MOOD_LABELS[scrollMood]}
            </span>
          </a>
        )}
      </div>
    </MotionConfig>
  );
}

export default App;
