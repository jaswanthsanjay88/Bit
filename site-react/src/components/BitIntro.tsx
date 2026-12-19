"use client";

// BIT intro: the Bit Bot drops in, bounces, looks around and double blinks while the story
// plays, then does a little jump-flip into the nav logo as the curtain lifts and the hero reveals.
//
// - Plays on every full page load by default. Set oncePerSession: true to play it only
//   once per browser tab (then /?intro=1 replays it, for testing).
// - respectReducedMotion (below): false = everyone sees the full animation. true = visitors
//   whose system has "reduce motion" on get a calm fade-only version instead.
// - It renders nothing on the server and nothing until the browser has hydrated, so if
//   client JS ever fails the site stays usable and can never be stuck behind a black curtain.
// Hooks into markup via: data-nav-logo, data-hero-line, data-hero-fade, data-hero-phone.
// Phone check: open the site with ?introdebug=1 and a yellow badge shows for 8s if this
// component is running at all (no badge = JS is not running on that device).
//
// RULE: never put inline `transform` styles on anything GSAP animates here. GSAP converts
// them into pixel values and they stack on top of its own xPercent/yPercent.

import { useEffect, useLayoutEffect, useRef, useState } from "react";
import gsap from "gsap";

const useIsoLayoutEffect = typeof window !== "undefined" ? useLayoutEffect : useEffect;

const STORY = [
  "This website was made by me",
  "inside an Android phone",
  "using Inbuild Free Models",
];

const C = {
  oncePerSession: false, // false = every page load, true = once per tab session
  respectReducedMotion: false, // false = full animation for everyone, true = calm fades when "reduce motion" is on
  curtain: "#000", // intro background
  text: "#fff", // story text
  paper: "#fff", // bot body while it is on the curtain
  ink: "#000", // bot eyes while it is on the curtain
  landedBody: "#000", // bot body once it lands (matches nav logo)
  landedEye: "#fff", // bot eyes once it lands (matches nav logo)
  size: 112, // bot box size in px
  bodyRatio: 0.7175, // bot circle diameter / box size (183.68 / 256 in the SVG)
  firstLineAt: 1.1, // seconds until the first story line starts
  step: 1.7, // seconds between story lines
  bounceHeight: 52, // px the bot bounces up after landing
  lookAmount: 14, // how far the eyes slide when looking around (SVG units, max about 20)
  hopHeight: 18, // px the bot hops when each new story line appears
  seenKey: "bit-intro-seen",
};

export default function BitIntro() {
  const [phase, setPhase] = useState<"idle" | "play" | "done">("idle");
  const curtain = useRef<HTMLDivElement>(null);
  const bot = useRef<HTMLDivElement>(null); // position, flight, scale
  const squash = useRef<HTMLDivElement>(null); // squash, stretch, tilt (pivots at the bottom)
  const body = useRef<SVGCircleElement>(null);
  const eyesG = useRef<SVGGElement>(null); // both eyes together, for looking around
  const pill = useRef<SVGRectElement>(null);
  const star = useRef<SVGPathElement>(null);
  const skip = useRef<HTMLButtonElement>(null);
  const linesRef = useRef<(HTMLSpanElement | null)[]>([]);
  const tlRef = useRef<gsap.core.Timeline | null>(null);

  // 1. Client only: decide whether the intro should play.
  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const force = params.has("intro");
    if (params.has("introdebug")) {
      const visibleLogos = Array.from(document.querySelectorAll<HTMLElement>("[data-nav-logo]")).filter(
        (el) => el.getBoundingClientRect().width > 0
      ).length;
      const badge = document.createElement("div");
      badge.textContent =
        `BitIntro v5 | JS running | screen ${window.innerWidth}x${window.innerHeight} | ` +
        `reduce motion ${window.matchMedia("(prefers-reduced-motion: reduce)").matches ? "ON" : "off"} | ` +
        `visible nav logos ${visibleLogos}`;
      badge.style.cssText =
        "position:fixed;left:8px;right:8px;top:8px;z-index:10001;padding:8px 10px;border-radius:8px;" +
        "background:#ff0;color:#000;font:12px/1.4 monospace;pointer-events:none";
      document.body.appendChild(badge);
      window.setTimeout(() => badge.remove(), 8000);
    }
    let seen = false;
    if (C.oncePerSession && !force) {
      try {
        seen = !!sessionStorage.getItem(C.seenKey);
      } catch {}
    }
    setPhase(seen ? "done" : "play");
  }, []);

  // 2. Build the timeline before the overlay's first paint.
  useIsoLayoutEffect(() => {
    if (phase !== "play") return;

    const html = document.documentElement;
    // Phones often have a different nav logo element: use the one that is actually visible.
    const logo =
      Array.from(document.querySelectorAll<HTMLElement>("[data-nav-logo]")).find(
        (el) => el.getBoundingClientRect().width > 0
      ) ?? null;
    const lines = linesRef.current.filter((el): el is HTMLSpanElement => !!el);
    const systemReduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    const reduced = C.respectReducedMotion && systemReduced;
    console.info(
      `[BitIntro v5] playing the ${reduced ? "calm fade-only version" : "full animation"}` +
        (systemReduced ? " (this system has reduce motion on)" : "")
    );
    let ctx: gsap.Context | undefined;
    let timer: number | undefined;

    const unlock = () => {
      html.style.overflow = "";
    };
    const finish = () => {
      window.clearTimeout(timer);
      unlock();
      try {
        sessionStorage.setItem(C.seenKey, "1");
      } catch {}
      setPhase("done");
    };
    // Any failure or stall: undo every GSAP change, unlock scroll, remove the overlay.
    const bail = () => {
      ctx?.revert();
      finish();
    };

    // Where the nav logo sits, relative to the centred bot.
    const target = () => {
      const r = logo?.getBoundingClientRect();
      if (!r || r.width === 0) return { x: 0, y: -window.innerHeight * 0.4, s: 0.3 };
      return {
        x: r.left + r.width / 2 - window.innerWidth / 2,
        y: r.top + r.height / 2 - window.innerHeight / 2,
        s: r.width / (C.size * C.bodyRatio),
      };
    };

    try {
      html.style.overflow = "hidden";

      ctx = gsap.context(() => {
        gsap.set(pill.current, { transformOrigin: "50% 50%", scale: reduced ? 1 : 0 });
        gsap.set(star.current, { transformOrigin: "50% 50%", scale: reduced ? 1 : 0, rotate: reduced ? 0 : -90 });
        gsap.set(lines, reduced ? { opacity: 0 } : { yPercent: 110 });
        if (logo) gsap.set(logo, { opacity: 0 });

        const eyes = [pill.current, star.current];
        const tl = gsap.timeline({ defaults: { ease: "power3.out" }, onComplete: finish });
        tlRef.current = tl;

        if (reduced) {
          // Calm version: fades only, no movement.
          gsap.set(bot.current, { scale: 1, opacity: 0 });
          tl.to(bot.current, { opacity: 1, duration: 0.6, ease: "power1.inOut" });
          lines.forEach((el, i) => {
            const at = 0.5 + i * C.step;
            tl.to(el, { opacity: 1, duration: 0.5, ease: "power1.inOut" }, at);
            tl.to(el, { opacity: 0, duration: 0.4, ease: "power1.inOut" }, at + C.step - 0.5);
          });
          const end = 0.5 + lines.length * C.step;
          tl.to(skip.current, { opacity: 0, duration: 0.2 }, end)
            .to([curtain.current, bot.current], { opacity: 0, duration: 0.8, ease: "power1.inOut" }, end)
            .add(() => {
              unlock();
              if (logo) gsap.set(logo, { opacity: 1 });
            })
            .from(
              "[data-hero-line], [data-hero-fade], [data-hero-phone]",
              { opacity: 0, duration: 0.8, ease: "power1.inOut" },
              end + 0.2
            );
        } else {
          // The bot starts above the screen, stretched like it is falling.
          gsap.set(bot.current, { scale: 1, opacity: 1, y: -(window.innerHeight / 2 + C.size) });
          gsap.set(squash.current, { transformOrigin: "50% 100%", scaleX: 0.9, scaleY: 1.15 });

          // 1. Drops in, squashes, bounces, lands again, eyes pop open.
          tl.to(bot.current, { y: 0, duration: 0.45, ease: "power2.in" }, 0)
            .to(squash.current, { scaleX: 1.3, scaleY: 0.7, duration: 0.08, ease: "power1.out" }, 0.45)
            .to(pill.current, { scale: 1, duration: 0.3, ease: "back.out(3)" }, 0.5)
            .to(star.current, { scale: 1, rotate: 0, duration: 0.45, ease: "back.out(2.5)" }, 0.55)
            .to(bot.current, { y: -C.bounceHeight, duration: 0.2, ease: "power2.out" }, 0.53)
            .to(squash.current, { scaleX: 0.92, scaleY: 1.1, duration: 0.2, ease: "power2.out" }, 0.53)
            .to(bot.current, { y: 0, duration: 0.2, ease: "power2.in" }, 0.73)
            .to(squash.current, { scaleX: 1.15, scaleY: 0.85, duration: 0.07 }, 0.93)
            .to(squash.current, { scaleX: 1, scaleY: 1, duration: 0.55, ease: "elastic.out(1, 0.35)" }, 1.0);

          // 2. Looks left, looks right, back to the centre, then double blinks.
          tl.to(eyesG.current, { x: -C.lookAmount, duration: 0.25, ease: "power2.inOut" }, 1.45)
            .to(squash.current, { rotate: -6, duration: 0.3, ease: "power2.out" }, 1.45)
            .to(eyesG.current, { x: C.lookAmount, duration: 0.35, ease: "power2.inOut" }, 1.95)
            .to(squash.current, { rotate: 6, duration: 0.35, ease: "power2.inOut" }, 1.95)
            .to(eyesG.current, { x: 0, duration: 0.25, ease: "power2.inOut" }, 2.55)
            .to(squash.current, { rotate: 0, duration: 0.4, ease: "back.out(2)" }, 2.55)
            .to(eyes, { scaleY: 0.08, duration: 0.08, yoyo: true, repeat: 1, ease: "power2.inOut" }, 3.0)
            .to(eyes, { scaleY: 0.08, duration: 0.08, yoyo: true, repeat: 1, ease: "power2.inOut" }, 3.22);

          // 3. The story: each line slides up through a mask, then leaves upward.
          //    The bot hops when the second and third lines arrive.
          lines.forEach((el, i) => {
            const at = C.firstLineAt + i * C.step;
            tl.to(el, { yPercent: 0, duration: 0.55, ease: "expo.out" }, at);
            if (i < lines.length - 1) {
              tl.to(el, { yPercent: -110, duration: 0.35, ease: "expo.in" }, at + C.step - 0.15);
            }
            if (i > 0) {
              tl.to(bot.current, { y: -C.hopHeight, duration: 0.14, ease: "power2.out" }, at).to(
                bot.current,
                { y: 0, duration: 0.45, ease: "bounce.out" },
                at + 0.14
              );
            }
          });
          tl.addLabel("fly", C.firstLineAt + Math.max(lines.length - 1, 0) * C.step + 1.3);
          if (lines.length) {
            tl.to(lines[lines.length - 1], { yPercent: -110, duration: 0.35, ease: "expo.in" }, "fly");
          }

          // 4. Crouches, jumps with a flip into the nav logo while the curtain lifts.
          tl.to(skip.current, { opacity: 0, duration: 0.2 }, "fly")
            .to(squash.current, { scaleX: 1.18, scaleY: 0.78, duration: 0.16, ease: "power2.out" }, "fly")
            .to(squash.current, { scaleX: 0.86, scaleY: 1.22, duration: 0.25, ease: "power2.out" }, "fly+=0.16")
            .to(squash.current, { scaleX: 1, scaleY: 1, duration: 0.5, ease: "power2.inOut" }, "fly+=0.41")
            .to(body.current, { fill: C.landedBody, duration: 0.6, ease: "none" }, "fly+=0.18")
            .to(eyes, { fill: C.landedEye, duration: 0.6, ease: "none" }, "fly+=0.18")
            .to(curtain.current, { clipPath: "inset(0% 0% 100% 0%)", duration: 0.9, ease: "expo.inOut" }, "fly+=0.18")
            .to(
              bot.current,
              {
                x: () => target().x,
                y: () => target().y,
                scale: () => target().s,
                rotate: 360,
                duration: 0.9,
                ease: "expo.inOut",
              },
              "fly+=0.18"
            )
            .add(() => {
              // Hand off: the real logo takes over from the flying bot, with a little boing.
              unlock();
              if (logo) {
                gsap.set(logo, { opacity: 1 });
                gsap.fromTo(
                  logo,
                  { scale: 0.6 },
                  { scale: 1, duration: 0.6, ease: "elastic.out(1, 0.4)", clearProps: "transform" }
                );
              }
              gsap.set(bot.current, { opacity: 0 });
            })
            // 5. The hero reveals.
            .from("[data-hero-line]", { yPercent: 110, duration: 0.9, stagger: 0.09, ease: "expo.out" }, "fly+=0.63")
            .from("[data-hero-fade]", { y: 24, opacity: 0, duration: 0.8, stagger: 0.08 }, "<0.3")
            .from("[data-hero-phone]", { y: 90, opacity: 0, scale: 0.96, duration: 1.1, ease: "expo.out" }, "<0.1");
        }

        // Failsafe: if the timeline ever stalls, the overlay is still removed.
        timer = window.setTimeout(bail, (tl.duration() + 3) * 1000);
      });
    } catch (err) {
      console.error("BitIntro failed, skipping the intro:", err);
      bail();
    }

    return () => {
      window.clearTimeout(timer);
      ctx?.revert();
      unlock();
    };
  }, [phase]);

  if (phase !== "play") return null;

  const half = -C.size / 2;

  return (
    <>
      <div
        ref={curtain}
        aria-hidden
        style={{ position: "fixed", inset: 0, zIndex: 9998, background: C.curtain, clipPath: "inset(0% 0% 0% 0%)", touchAction: "none" }}
      />
      <div
        ref={bot}
        aria-hidden
        style={{
          position: "fixed",
          left: "50%",
          top: "50%",
          marginLeft: half,
          marginTop: half,
          width: C.size,
          height: C.size,
          zIndex: 9999,
          pointerEvents: "none",
        }}
      >
        <div ref={squash} style={{ width: "100%", height: "100%" }}>
          <svg viewBox="0 0 256 256" width="100%" height="100%" style={{ display: "block" }}>
            <circle ref={body} cx="128" cy="128" r="91.84" style={{ fill: C.paper }} />
            <g ref={eyesG}>
              <rect ref={pill} x="68.64" y="92.16" width="26.88" height="71.68" rx="13.44" style={{ fill: C.ink }} />
              <path
                ref={star}
                d="M 149.28,89.92 C 151.0,111.4 165.8,126.2 187.36,128.0 C 165.8,129.8 151.0,144.6 149.28,166.08 C 147.56,144.6 132.76,129.8 111.2,128.0 C 132.76,126.2 147.56,111.4 149.28,89.92 Z"
                style={{ fill: C.ink }}
              />
            </g>
          </svg>
        </div>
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
          <div key={text} style={{ gridArea: "1 / 1", overflow: "hidden", lineHeight: 1.5 }}>
            <span
              ref={(el) => {
                linesRef.current[i] = el;
              }}
              style={{ display: "block", color: C.text, fontSize: "clamp(18px, 2.6vw, 26px)", fontWeight: 500 }}
            >
              {text}
            </span>
          </div>
        ))}
      </div>
      <button
        ref={skip}
        type="button"
        onClick={() => tlRef.current?.timeScale(6)}
        style={{
          position: "fixed",
          right: 8,
          bottom: "calc(8px + env(safe-area-inset-bottom, 0px))",
          padding: "14px 18px",
          zIndex: 10000,
          background: "none",
          border: 0,
          color: "#8a8a8a",
          font: "inherit",
          fontSize: 14,
          cursor: "pointer",
        }}
      >
        Skip
      </button>
    </>
  );
}
