import React from 'react';

interface BitLogoProps {
  className?: string;
}

export const BitLogo: React.FC<BitLogoProps> = ({ className = 'w-6 h-6' }) => {
  return (
    <svg
      viewBox="0 0 256 256"
      className={className}
      fill="currentColor"
      xmlns="http://www.w3.org/2000/svg"
      aria-label="BIT Logo"
    >
      <path
        fillRule="evenodd"
        clipRule="evenodd"
        d="M 128,36.16 A 91.84,91.84 0 1,0 128,219.84 A 91.84,91.84 0 1,0 128,36.16 Z M 82.08,92.16 C 89.5,92.16 95.52,98.18 95.52,105.6 L 95.52,150.4 C 95.52,157.82 89.5,163.84 82.08,163.84 C 74.66,163.84 68.64,157.82 68.64,150.4 L 68.64,105.6 C 68.64,98.18 74.66,92.16 82.08,92.16 Z M 149.28,89.92 C 151.0,111.4 165.8,126.2 187.36,128.0 C 165.8,129.8 151.0,144.6 149.28,166.08 C 147.56,144.6 132.76,129.8 111.2,128.0 C 132.76,126.2 147.56,111.4 149.28,89.92 Z"
      />
    </svg>
  );
};
