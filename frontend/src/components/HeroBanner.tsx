import React from 'react';
import type { UserAnalytics } from '../types';
import { AutoCaseLogo } from './AutoCaseLogo';

interface HeroBannerProps {
  analytics?: UserAnalytics | null;
  aiMode?: string;
  aiLive?: boolean;
}

export const HeroBanner: React.FC<HeroBannerProps> = ({ analytics, aiMode = 'STUB', aiLive = false }) => {
  return (
    <section className="hero-banner-card" aria-label="AutoCase overview">
      <div className="hero-content-left">
        <div className="hero-brand-row">
          <AutoCaseLogo size={28} />
          <p className="hero-product-label">Test automation platform</p>
          <div className={`hero-ai-chip ${aiLive ? 'live' : ''}`}>
            <span className="hero-ai-dot" />
            <span>{aiLive ? 'AI connected (OpenAI)' : 'AI stub mode (no API key)'} · {aiMode}</span>
          </div>
        </div>

        <h1 className="hero-title">
          Auto<span className="hero-title-accent">Case</span>
        </h1>
        <h2 className="hero-subtitle">
          Create automated tests from your requirements, then send them to your test repository
        </h2>
        <p className="hero-tagline">
          Built for QA and engineering teams. Review every scenario and file before a pull request is
          opened.
        </p>

        <ol className="hero-pipeline" aria-label="Main workflow">
          <li>
            <span className="hero-pipeline-num">1</span>
            <span>Connect your repositories</span>
          </li>
          <li>
            <span className="hero-pipeline-num">2</span>
            <span>Add requirements</span>
          </li>
          <li>
            <span className="hero-pipeline-num">3</span>
            <span>Generate and review tests</span>
          </li>
          <li>
            <span className="hero-pipeline-num">4</span>
            <span>Send to your test repository</span>
          </li>
        </ol>

        <div className="hero-live-metrics">
          <div className="hero-metric">
            <strong>{analytics?.scenariosGenerated ?? 0}</strong>
            <span>Test scenarios</span>
          </div>
          <div className="hero-metric">
            <strong>{analytics?.codeFilesGenerated ?? 0}</strong>
            <span>Test files</span>
          </div>
          <div className="hero-metric">
            <strong>{analytics?.mergeRequestsDelivered ?? 0}</strong>
            <span>Pull requests sent</span>
          </div>
          <div className="hero-metric">
            <strong>~{analytics?.estimatedMinutesSaved ?? 0}m</strong>
            <span>Time saved</span>
          </div>
        </div>
      </div>
    </section>
  );
};
