import React, { useEffect } from 'react';
import { MotionConfig } from 'motion/react';
import { Navbar } from './components/Navbar';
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
import { CustomCursor } from './components/motion/CustomCursor';
import { ScrollProgress } from './components/motion/ScrollProgress';
import { useLenis } from './lib/useLenis';

export function App() {
  useLenis();

  useEffect(() => {
    document.documentElement.classList.remove('dark');
  }, []);

  return (
    <MotionConfig reducedMotion="user">
      <div className="min-h-screen bg-white text-[#0a0a0a] font-sans antialiased selection:bg-[#0a0a0a] selection:text-white flex flex-col">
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
      </div>
    </MotionConfig>
  );
}

export default App;
