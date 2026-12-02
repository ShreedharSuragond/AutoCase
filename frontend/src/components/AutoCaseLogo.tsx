import React, { useId } from 'react';

interface AutoCaseLogoProps {
  size?: number;
  className?: string;
  withWordmark?: boolean;
  wordmarkClassName?: string;
  /** Dark text for light backgrounds (auth card). */
  dark?: boolean;
  /** Optional short tagline under the name */
  tagline?: string;
}

/**
 * AutoCase brand mark: “AC” monogram + check —
 * Auto (automation) + Case (test case).
 */
export const AutoCaseLogo: React.FC<AutoCaseLogoProps> = ({
  size = 32,
  className = '',
  withWordmark = false,
  wordmarkClassName = '',
  dark = false,
  tagline,
}) => {
  const uid = useId().replace(/:/g, '');
  const bgId = `acBg-${uid}`;
  const titleColor = dark ? '#0f172a' : '#ffffff';
  const mutedColor = dark ? '#64748b' : '#99f6e4';
  const caseAccent = dark ? '#0d9488' : '#5eead4';
  const showTag = tagline !== undefined ? tagline : withWordmark ? 'Test automation' : '';

  return (
    <div className={`autocase-logo ${className}`.trim()}>
      <svg
        width={size}
        height={size}
        viewBox="0 0 40 40"
        fill="none"
        xmlns="http://www.w3.org/2000/svg"
        aria-hidden="true"
        className="autocase-logo-mark"
      >
        <defs>
          <linearGradient id={bgId} x1="2" y1="2" x2="38" y2="38" gradientUnits="userSpaceOnUse">
            <stop stopColor="#0ea5e9" />
            <stop offset="0.45" stopColor="#0d9488" />
            <stop offset="1" stopColor="#0f766e" />
          </linearGradient>
        </defs>

        <rect x="1" y="1" width="38" height="38" rx="10" fill={`url(#${bgId})`} />
        <rect x="1.5" y="1.5" width="37" height="37" rx="9.5" stroke="rgba(255,255,255,0.22)" />

        {/* AC monogram */}
        <text
          x="11.2"
          y="25.2"
          fill="#ffffff"
          fontFamily="Inter, system-ui, sans-serif"
          fontWeight="800"
          fontSize="15.5"
          letterSpacing="-0.06em"
        >
          AC
        </text>

        {/* check badge — “case passed” */}
        <circle cx="29.2" cy="12.2" r="6.2" fill="#042f2e" fillOpacity="0.35" />
        <circle cx="29.2" cy="12.2" r="6.2" stroke="rgba(255,255,255,0.35)" />
        <path
          d="M26.4 12.15l1.7 1.7 3.55-3.7"
          stroke="#a7f3d0"
          strokeWidth="1.7"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </svg>

      {withWordmark && (
        <div className={`autocase-wordmark ${wordmarkClassName}`.trim()}>
          <span className="autocase-wordmark-title" style={{ color: titleColor, fontSize: Math.max(16, size * 0.48) }}>
            Auto<span style={{ color: caseAccent }}>Case</span>
          </span>
          {showTag ? (
            <span className="autocase-wordmark-sub" style={{ color: mutedColor, fontSize: Math.max(9, size * 0.26) }}>
              {showTag}
            </span>
          ) : null}
        </div>
      )}
    </div>
  );
};
