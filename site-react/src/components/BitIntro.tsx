"use client";

// BIT intro: the Bit Bot wakes up on a black screen and tells how this site was made,
// then flies into the nav logo while the curtain lifts and the hero text reveals.
// Plays once per session (about 5s, with a Skip button).
// Hooks into markup via data attributes: data-nav-logo, data-hero-line, data-hero-fade, data-hero-phone.

import { useEffect, useRef, useState } from "react";
import gsap from "gsap";

const STORY = [
  "This website was made by BIT",
  "inside an Android phone",
  "using ChatGPT 6.3 Astra",
];

const C = {
  curtain: "#000", // intro background
  text: "#fff", // story text
  paper: "#fff", // bot body while it is on the curtain
  ink: "#000", // bot eyes while it is on the curtain
  landedBody: "#000", // bot body once it lands (matches nav logo)
  landedEye: "#fff", // bot eyes once it lands (matches nav logo)
  size: 112,
  firstLineAt: 1.5, // seconds until the first story line starts
  step: 2.2, // seconds between story lines
  lineHeight: 48, // pixel height for each text line mask
  seenKey: "bit-intro-seen",
};

export default function BitIntro() {
  const [active, setActive] = useState(true);
  const curtain = useRef<HTMLDivElement>(null);
  const bot = useRef<HTMLDivElement>(null);
  const body = useRef<SVGCircleElement>(null);
  const pill = useRef<SVGRectElement>(null);
  const star = useRef<SVGPathElement>(null);
  const skip = useRef<HTMLButtonElement>(null);
  const linesRef = useRef<(HTMLSpanElement | null)[]>([]);
  const tlRef = useRef<gsap.core.Timeline | null>(null);

  useEffect(() => {
    let seen = false;
    try {
      seen = !!sessionStorage.getItem(C.seenKey);
    } catch {}
    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (seen || reduced) {
      setActive(false);
      return;
    }

    const html = document.documentElement;
    const unlock = () => {
      html.style.overflow = "";
    };
    const finish = () => {
      unlock();
      try {
        sessionStorage.setItem(C.seenKey, "1");
      } catch {}
      setActive(false);
    };

    try {
      const logo = document.querySelector<HTMLElement>("[data-nav-logo]");
      const lines = linesRef.current.filter((el): el is HTMLSpanElement => !!el);
      html.style.overflow = "hidden";

      // Where the nav logo sits, relative to the centred bot.
      const target = () => {
        if (!logo) return { x: 0, y: -window.innerHeight * 0.4, s: 0.3 };
        const r = logo.getBoundingClientRect();
        return {
          x: r.left + r.width / 2 - window.innerWidth / 2,
          y: r.top + r.height / 2 - window.innerHeight / 2,
          s: r.width / C.size,
        };
      };

      const ctx = gsap.context(() => {
        gsap.set(bot.current, { xPercent: -50, yPercent: -50, scale: 0.6, opacity: 0 });
        gsap.set(pill.current, { transformOrigin: "50% 50%", scale: 0 });
        gsap.set(star.current, { transformOrigin: "50% 50%", scale: 0, rotate: -90 });
        gsap.set(lines, { yPercent: 110 });
        if (logo) gsap.set(logo, { opacity: 0 });

        const eyes = [pill.current, star.current];
        const tl = gsap.timeline({ defaults: { ease: "power3.out" }, onComplete: finish });
        tlRef.current = tl;

        // 1. The bot wakes up.
        tl.to(bot.current, { scale: 1, opacity: 1, duration: 0.5, ease: "back.out(1.8)" })
          .to(pill.current, { scale: 1, duration: 0.3, ease: "back.out(3)" }, "-=0.05")
          .to(star.current, { scale: 1, rotate: 0, duration: 0.5, ease: "back.out(2.5)" }, "<0.08")
          .to(eyes, { scaleY: 0.08, duration: 0.09, yoyo: true, repeat: 1, ease: "power2.inOut" }, "+=0.2");

        // 2. The story: each line slides up through a mask, then leaves upward.
        lines.forEach((el, i) => {
          const at = C.firstLineAt + i * C.step;
          tl.to(el, { yPercent: 0, duration: 0.55, ease: "expo.out" }, at);
          if (i < lines.length - 1) {
            tl.to(el, { yPercent: -110, duration: 0.35, ease: "expo.in" }, at + C.step - 0.15);
          }
        });
        const flyAt = C.firstLineAt + Math.max(lines.length - 1, 0) * C.step + 1.3;
        tl.addLabel("fly", flyAt);
        if (lines.length) {
          tl.to(lines[lines.length - 1], { yPercent: -110, duration: 0.35, ease: "expo.in" }, "fly");
        }

        // 3. The bot flies into the nav logo while the curtain lifts.
        tl.to(skip.current, { opacity: 0, duration: 0.2 }, "fly")
          .to(body.current, { fill: C.landedBody, duration: 0.6, ease: "none" }, "fly")
          .to(eyes, { fill: C.landedEye, duration: 0.6, ease: "none" }, "fly")
          .to(curtain.current, { clipPath: "inset(0% 0% 100% 0%)", duration: 0.9, ease: "expo.inOut" }, "fly")
          .to(
            bot.current,
            { x: () => target().x, y: () => target().y, scale: () => target().s, duration: 0.9, ease: "expo.inOut" },
            "fly"
          )
          .add(() => {
            // Hand off: the real logo takes over from the flying bot.
            unlock();
            if (logo) gsap.set(logo, { opacity: 1 });
            gsap.set(bot.current, { opacity: 0 });
          })
          // 4. The hero reveals.
          .from("[data-hero-line]", { yPercent: 110, duration: 0.9, stagger: 0.09, ease: "expo.out" }, "fly+=0.45")
          .from("[data-hero-fade]", { y: 24, opacity: 0, duration: 0.8, stagger: 0.08 }, "<0.3")
          .from("[data-hero-phone]", { y: 90, opacity: 0, scale: 0.96, duration: 1.1, ease: "expo.out" }, "<0.1");
      });

      return () => {
        ctx.revert();
        unlock();
      };
    } catch (err) {
      console.error("BitIntro runtime error:", err);
      unlock();
      const logo = document.querySelector<HTMLElement>("[data-nav-logo]");
      if (logo) logo.style.opacity = "1";
      setActive(false);
    }
  }, []);

  if (!active) return null;

  return (
    <>
      <style>{`
        @keyframes bit-intro-failsafe {
          0% { opacity: 1; visibility: visible; }
          85% { opacity: 1; visibility: visible; }
          100% { opacity: 0; visibility: hidden; pointer-events: none; }
        }
        .bit-intro-container {
          animation: bit-intro-failsafe 9s cubic-bezier(0.16, 1, 0.3, 1) forwards;
        }
      `}</style>
      <div className="bit-intro-container" style={{ position: "fixed", inset: 0, zIndex: 9997, pointerEvents: "auto" }}>
        <div
          ref={curtain}
          aria-hidden
          style={{ position: "fixed", inset: 0, zIndex: 9998, background: C.curtain, clipPath: "inset(0% 0% 0% 0%)" }}
        />
        <div
          ref={bot}
          aria-hidden
          style={{
            position: "fixed",
            left: "50%",
            top: "50%",
            width: C.size,
            height: C.size,
            zIndex: 9999,
            pointerEvents: "none",
            transform: "translate(-50%, -50%) scale(0.6)",
            opacity: 0,
          }}
        >
          <svg viewBox="0 0 256 256" width="100%" height="100%">
            <circle ref={body} cx="128" cy="128" r="91.84" style={{ fill: C.paper }} />
            <rect ref={pill} x="68.64" y="92.16" width="26.88" height="71.68" rx="13.44" style={{ fill: C.ink, transform: "scale(0)", transformOrigin: "50% 50%" }} />
            <path
              ref={star}
              d="M 149.28,89.92 C 151.0,111.4 165.8,126.2 187.36,128.0 C 165.8,129.8 151.0,144.6 149.28,166.08 C 147.56,144.6 132.76,129.8 111.2,128.0 C 132.76,126.2 147.56,111.4 149.28,89.92 Z"
              style={{ fill: C.ink, transform: "scale(0) rotate(-90deg)", transformOrigin: "50% 50%" }}
            />
          </svg>
        </div>
        <div
          aria-hidden
          style={{
            position: "fixed",
            left: "50%",
            top: "calc(50% + 92px)",
            transform: "translateX(-50%)",
            width: "90vw",
            zIndex: 9999,
            display: "grid",
            justifyItems: "center",
            textAlign: "center",
            pointerEvents: "none",
          }}
        >
          {STORY.map((text, i) => (
            <div key={text} style={{ gridArea: "1 / 1", overflow: "hidden", lineHeight: 1.5, height: C.lineHeight }}>
              <span
                ref={(el) => {
                  linesRef.current[i] = el;
                }}
                style={{ display: "block", color: C.text, fontSize: "clamp(18px, 2.6vw, 26px)", fontWeight: 500, transform: "translateY(110%)" }}
              >
                {text}
              </span>
            </div>
          ))}
        </div>
        <button
          ref={skip}
          type="button"
          onClick={() => {
            if (tlRef.current) {
              tlRef.current.timeScale(6);
            } else {
              setActive(false);
              document.documentElement.style.overflow = "";
            }
          }}
          style={{
            position: "fixed",
            right: 24,
            bottom: 24,
            zIndex: 10000,
            background: "none",
            border: 0,
            color: "#8a8a8a",
            font: "inherit",
            fontSize: 13,
            cursor: "pointer",
          }}
        >
          Skip
        </button>
      </div>
    </>
  );
}
