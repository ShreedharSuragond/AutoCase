import React from 'react';
import { ArrowLeft, Home } from 'lucide-react';

interface BackToHomeProps {
  onBack: () => void;
  label?: string;
}

export const BackToHome: React.FC<BackToHomeProps> = ({ onBack, label = 'Back to Home' }) => {
  return (
    <button type="button" className="back-to-home-btn" onClick={onBack} aria-label={label}>
      <ArrowLeft size={16} strokeWidth={2.25} />
      <Home size={15} strokeWidth={2.25} />
      <span>{label}</span>
    </button>
  );
};
