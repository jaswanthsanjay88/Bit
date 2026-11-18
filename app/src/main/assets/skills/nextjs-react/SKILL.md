---
name: nextjs-react
description: Next.js App Router, React 19, TypeScript, server and client components, Tailwind CSS, and web application bundling.
category: web
---

# Next.js & React Web Application Development Guide

## When to Use
- Developing modern full-stack web applications with Next.js (App Router) or React in the workspace.
- Writing reusable TypeScript React components with Tailwind CSS or CSS Modules.
- Structuring Server Components vs Client Components (`"use client"`).
- Running local web development servers (e.g., Vite, Next.js, Remix) and verifying pages via `browser` preview.

## When NOT to Use
- Native Android Compose screens (use `android-compose`).
- Standalone C++ or Python scripts with no web UI frontend.
- Legacy WordPress or non-React web applications.

## Step-by-Step Procedure
1. **Project Scaffolding & Setup**:
   - Verify Node.js and npm/pnpm exist: `node -v && npm -v`.
   - Initialize project or verify `package.json`, `tsconfig.json`, and `next.config.js`.
   - Install dependencies with lockfile fidelity: `npm install` or `npm ci`.
2. **Component Architecture (Server vs Client)**:
   - Default to React Server Components (RSC) for data fetching, static layout, and heavy markdown rendering.
   - Mark interactive components with `"use client"` at the top of the file when using hooks (`useState`, `useEffect`, `useCallback`) or event listeners (`onClick`, `onChange`).
   - Keep client component boundaries small and pushed to the leaf nodes of the component tree.
3. **State Management & Routing**:
   - Use URL search parameters (`useSearchParams`) for shareable filter/pagination state.
   - Leverage React Context or lightweight stores (e.g., Zustand) for global client state.
   - Place routes in `app/[route]/page.tsx` and shared layouts in `app/[route]/layout.tsx`.
4. **Build & Dev Server Verification**:
   - Start the development server: `npm run dev -- --port 3000` or build for production: `npm run build`.
   - Verify that there are zero TypeScript compile errors (`npx tsc --noEmit`).
   - Test endpoints and page rendering with `curl -I http://localhost:3000` or the embedded browser tool.

## Common Pitfalls
- **Hydration Mismatches**: Rendering server-side content that depends on `window`, `localStorage`, or random numbers causes hydration errors. Defer browser-only logic to `useEffect` or use `suppressHydrationWarning`.
- **Accidental Client Waterfall**: Fetching data sequentially inside nested client components causes slow loading. Fetch concurrently on the server or in parallel.
- **Port Conflicts**: Multiple dev servers bound to `localhost:3000` collide. Always check running processes with `ps aux` or specify a dedicated port.

## Verification Step
Execute the Next.js build or type check and verify exit code 0:
```bash
npx tsc --noEmit && npm run build
```
Verify that the output reports valid page routes and no compilation errors.
