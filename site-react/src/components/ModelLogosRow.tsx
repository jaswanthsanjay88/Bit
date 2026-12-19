import React from 'react';
import { useReducedMotion } from 'motion/react';

export const DeepSeekIcon: React.FC<{ className?: string }> = ({ className = 'w-6 h-6' }) => (
  <svg viewBox="0 0 24 24" className={className} fill="none" xmlns="http://www.w3.org/2000/svg" aria-label="DeepSeek">
    <path
      d="M23.748 4.482c-.254-.124-.364.113-.512.234-.051.039-.094.09-.137.136-.372.397-.806.657-1.373.626-.829-.046-1.537.214-2.163.848-.133-.782-.575-1.248-1.247-1.548-.352-.156-.708-.311-.955-.65-.172-.241-.219-.51-.305-.774-.055-.16-.11-.323-.293-.35-.2-.031-.278.136-.356.276-.313.572-.434 1.202-.422 1.84.027 1.436.633 2.58 1.838 3.393.137.093.172.187.129.323-.082.28-.18.552-.266.833-.055.179-.137.217-.329.14a5.526 5.526 0 01-1.736-1.18c-.857-.828-1.631-1.742-2.597-2.458a11.365 11.365 0 00-.689-.471c-.985-.957.13-1.743.388-1.836.27-.098.093-.432-.779-.428-.872.004-1.67.295-2.687.684a3.055 3.055 0 01-.465.137 9.597 9.597 0 00-2.883-.102c-1.885.21-3.39 1.102-4.497 2.623C.082 8.606-.231 10.684.152 12.85c.403 2.284 1.569 4.175 3.36 5.653 1.858 1.533 3.997 2.284 6.438 2.14 1.482-.085 3.133-.284 4.994-1.86.47.234.962.327 1.78.397.63.059 1.236-.03 1.705-.128.735-.156.684-.837.419-.961-2.155-1.004-1.682-.595-2.113-.926 1.096-1.296 2.746-2.642 3.392-7.003.05-.347.007-.565 0-.845-.004-.17.035-.237.23-.256a4.173 4.173 0 001.545-.475c1.396-.763 1.96-2.015 2.093-3.517.02-.23-.004-.467-.247-.588z"
      fill="currentColor"
    />
  </svg>
);

export const QwenIcon: React.FC<{ className?: string }> = ({ className = 'w-6 h-6' }) => (
  <svg viewBox="0 0 24 24" className={className} xmlns="http://www.w3.org/2000/svg" aria-label="Qwen">
    <path
      d="M12.604 1.34c.393.69.784 1.382 1.174 2.075a.18.18 0 00.157.091h5.552c.174 0 .322.11.446.327l1.454 2.57c.19.337.24.478.024.837-.26.43-.513.864-.76 1.3l-.367.658c-.106.196-.223.28-.04.512l2.652 4.637c.172.301.111.494-.043.77-.437.785-.882 1.564-1.335 2.34-.159.272-.352.375-.68.37-.777-.016-1.552-.01-2.327.016a.099.099 0 00-.081.05 575.097 575.097 0 01-2.705 4.74c-.169.293-.38.363-.725.364-.997.003-2.002.004-3.017.002a.537.537 0 01-.465-.271l-1.335-2.323a.09.09 0 00-.083-.049H4.982c-.285.03-.553-.001-.805-.092l-1.603-2.77a.543.543 0 01-.002-.54l1.207-2.12a.198.198 0 000-.197 550.951 550.951 0 01-1.875-3.272l-.79-1.395c-.16-.31-.173-.496.095-.965.465-.813.927-1.625 1.387-2.436.132-.234.304-.334.584-.335a338.3 338.3 0 012.589-.001.124.124 0 00.107-.063l2.806-4.895a.488.488 0 01.422-.246c.524-.001 1.053 0 1.583-.006L11.704 1c.341-.003.724.032.9.34zm-3.432.403a.06.06 0 00-.052.03L6.254 6.788a.157.157 0 01-.135.078H3.253c-.056 0-.07.025-.041.074l5.81 10.156c.025.042.013.062-.034.063l-2.795.015a.218.218 0 00-.2.116l-1.32 2.31c-.044.078-.021.118.068.118l5.716.008c.046 0 .08.02.104.061l1.403 2.454c.046.081.092.082.139 0l5.006-8.76.783-1.382a.055.055 0 01.096 0l1.424 2.53a.122.122 0 00.107.062l2.763-.02a.04.04 0 00.035-.02.041.041 0 000-.04l-2.9-5.086a.108.108 0 010-.113l.293-.507 1.12-1.977c.024-.041.012-.062-.035-.062H9.2c-.059 0-.073-.026-.043-.077l1.434-2.505a.107.107 0 000-.114L9.225 1.774a.06.06 0 00-.053-.031zm6.29 8.02c.046 0 .058.02.034.06l-.832 1.465-2.613 4.585a.056.056 0 01-.05.029.058.058 0 01-.05-.029L8.498 9.841c-.02-.034-.01-.052.028-.054l.216-.012 6.722-.012z"
      fill="currentColor"
    />
  </svg>
);

export const MicrosoftPhiIcon: React.FC<{ className?: string }> = ({ className = 'w-6 h-6' }) => (
  <svg viewBox="0 0 24 24" className={className} xmlns="http://www.w3.org/2000/svg" aria-label="Microsoft Phi">
    <path d="M11.49 2H2v9.492h9.492V2h-.002z" fill="currentColor" />
    <path d="M22 2h-9.492v9.492H22V2z" fill="currentColor" />
    <path d="M11.49 12.508H2V22h9.492v-9.492h-.002z" fill="currentColor" />
    <path d="M22 12.508h-9.492V22H22v-9.492z" fill="currentColor" />
  </svg>
);

export const MetaIcon: React.FC<{ className?: string }> = ({ className = 'w-6 h-6' }) => (
  <svg viewBox="0 0 24 24" className={className} xmlns="http://www.w3.org/2000/svg" aria-label="Meta">
    <path
      d="M6.897 4C4.95 4 3.247 5.258 2.02 7.17 1.2 8.447.598 9.995.274 11.664.097 12.582.002 13.515 0 14.45c0 1.02.15 1.98.43 2.75.56 1.56 1.62 2.8 3.926 2.8 1.963 0 3.374-.928 5.884-5.33l1.766-3.13 1.396 2.336c1.071 1.728 1.753 2.798 2.303 3.44.637.682 1.246 1.105 1.937 1.337.449.153.927.222 1.46.222.492 0 .943-.073 1.352-.215.62-.25 1.12-.7 1.48-1.3.42-.72.64-1.66.64-2.82 0-3.47-1.27-6.57-3.06-8.4C18.58 4.63 17.31 4 15.95 4c-1.43 0-2.64.79-3.72 1.94-.38.41-.75.87-1.12 1.36C9.99 5.5 8.53 4 6.897 4zm-.024 2.615c1.04 0 2.05.78 3.44 3.04l.39.63-1.49 2.63C7.72 15.56 6.72 17.38 4.46 17.38c-.97 0-1.63-.64-1.85-1.84-.09-.47-.14-1-.14-1.56 0-1.24.28-2.61.82-3.93.64-1.56 1.74-3.435 3.583-3.435zm9.077 0c1.49 0 2.9 1.4 3.84 3.23.62 1.21.97 2.58.97 3.98 0 1.42-.38 2.65-1.21 3.19-.25.16-.54.24-.88.24-.66 0-1.25-.44-1.99-1.45-.72-.98-1.52-2.29-2.54-3.95l-1.35-2.2c.92-1.35 1.95-3.04 3.16-3.04z"
      fill="currentColor"
    />
  </svg>
);

export const MistralIcon: React.FC<{ className?: string }> = ({ className = 'w-6 h-6' }) => (
  <svg viewBox="0 0 24 24" className={className} xmlns="http://www.w3.org/2000/svg" aria-label="Mistral">
    <path d="M3.428 3.4h3.429v3.428H3.428V3.4zm13.714 0h3.43v3.428h-3.43V3.4z" fill="currentColor" />
    <path d="M3.428 6.828h6.857v3.429H3.429V6.828zm10.286 0h6.857v3.429h-6.857V6.828z" fill="currentColor" />
    <path d="M3.428 10.258h17.144v3.428H3.428v-3.428z" fill="currentColor" />
    <path d="M3.428 13.686h3.429v3.428H3.428v-3.428zm6.858 0h3.429v3.428h-3.429v-3.428zm6.856 0h3.43v3.428h-3.43v-3.428z" fill="currentColor" />
    <path d="M0 17.114h10.286v3.429H0v-3.429zm13.714 0H24v3.429H13.714v-3.429z" fill="currentColor" />
  </svg>
);

export const GemmaIcon: React.FC<{ className?: string }> = ({ className = 'w-6 h-6' }) => (
  <svg viewBox="0 0 24 24" className={className} xmlns="http://www.w3.org/2000/svg" aria-label="Google Gemma">
    <path
      fill="currentColor"
      d="M23.745 12.27c0-.7-.06-1.4-.19-2.07H12v4.51h6.6c-.29 1.52-1.14 2.82-2.4 3.68v3.05h3.88c2.27-2.09 3.66-5.17 3.66-9.17zM12 24c3.24 0 6-1.07 8-2.91l-3.88-3.05c-1.08.72-2.46 1.16-4.12 1.16-3.13 0-5.78-2.11-6.73-4.96H1.24v3.15C3.26 21.36 7.34 24 12 24zM5.27 14.24c-.25-.72-.38-1.49-.38-2.24s.13-1.52.38-2.24V6.61H1.24C.45 8.18 0 9.95 0 12c0 2.05.45 3.82 1.24 5.39l4.03-3.15zM12 4.75c1.77 0 3.35.61 4.6 1.8l3.42-3.42C17.96 1.19 15.24 0 12 0 7.34 0 3.26 2.64 1.24 6.61l4.03 3.15c.95-2.85 3.6-4.96 6.73-4.96z"
    />
  </svg>
);

interface ModelBrand {
  name: string;
  label: string;
  component: React.FC<{ className?: string }>;
}

const BRANDS: ModelBrand[] = [
  { name: 'DeepSeek', label: 'DeepSeek', component: DeepSeekIcon },
  { name: 'Qwen', label: 'Qwen', component: QwenIcon },
  { name: 'Microsoft Phi', label: 'Microsoft Phi', component: MicrosoftPhiIcon },
  { name: 'Meta Llama', label: 'Meta Llama', component: MetaIcon },
  { name: 'Mistral AI', label: 'Mistral AI', component: MistralIcon },
  { name: 'Google Gemma', label: 'Gemma', component: GemmaIcon },
];

export const ModelLogosRow: React.FC = () => {
  const shouldReduceMotion = useReducedMotion();
  const track = shouldReduceMotion ? BRANDS : [...BRANDS, ...BRANDS];

  return (
    <section className="relative w-full bg-white border-b border-[var(--line)] py-12 sm:py-14 overflow-hidden">
      <div className="container mb-8 text-center">
        <span className="text-xs font-mono font-medium tracking-[0.2em] text-[#4a4a4e] uppercase select-none">
          Runs Open-Weight Models Locally
        </span>
      </div>

      <div className="relative overflow-hidden">
        <div
          className="pointer-events-none absolute inset-y-0 left-0 w-16 sm:w-28 z-10"
          style={{ background: 'linear-gradient(to right, #ffffff, transparent)' }}
        />
        <div
          className="pointer-events-none absolute inset-y-0 right-0 w-16 sm:w-28 z-10"
          style={{ background: 'linear-gradient(to left, #ffffff, transparent)' }}
        />

        <div
          className={
            shouldReduceMotion
              ? 'flex flex-wrap items-center justify-center gap-8 px-4'
              : 'animate-logo-marquee items-center'
          }
        >
          {track.map((brand, idx) => {
            const IconComp = brand.component;
            return (
              <div
                key={`${brand.name}-${idx}`}
                className="flex items-center gap-2.5 px-7 sm:px-10 text-[#0a0a0a] opacity-60 hover:opacity-100 transition-opacity duration-200 shrink-0 select-none"
                title={brand.name}
              >
                <IconComp className="w-5 h-5 sm:w-6 sm:h-6 shrink-0" />
                <span className="font-semibold text-[14px] sm:text-[15px] tracking-tight">
                  {brand.label}
                </span>
              </div>
            );
          })}
        </div>
      </div>
    </section>
  );
};

export default ModelLogosRow;
