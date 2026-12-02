import React, { useEffect, useMemo, useRef, useState } from 'react';
import { AutoCaseLogo } from './AutoCaseLogo';

type RecordedElement = {
  id: string;
  name: string;
  selectorType: string;
  selector: string;
  action: string;
  value: string;
  notes: string;
};

type DockTab = 'script' | 'inspector';

function escapePlaywrightString(value: string): string {
  return value.replace(/\\/g, '\\\\').replace(/'/g, "\\'");
}

function locatorExpr(el: RecordedElement): string {
  const sel = escapePlaywrightString(el.selector);
  switch (el.selectorType) {
    case 'role':
      return `page.getByRole('${sel}')`;
    case 'text':
      return `page.getByText('${sel}')`;
    case 'label':
      return `page.getByLabel('${sel}')`;
    case 'placeholder':
      return `page.getByPlaceholder('${sel}')`;
    case 'testid':
      return `page.getByTestId('${sel}')`;
    default:
      return `page.locator('${sel}')`;
  }
}

function stepLine(el: RecordedElement): string {
  const loc = locatorExpr(el);
  switch (el.action) {
    case 'fill':
      return `  await ${loc}.fill('${escapePlaywrightString(el.value || '')}');`;
    case 'check':
      return `  await ${loc}.check();`;
    case 'select':
      return `  await ${loc}.selectOption('${escapePlaywrightString(el.value || '')}');`;
    case 'hover':
      return `  await ${loc}.hover();`;
    case 'assertVisible':
      return `  await expect(${loc}).toBeVisible();`;
    case 'assertText':
      return `  await expect(${loc}).toContainText('${escapePlaywrightString(el.value || '')}');`;
    default:
      return `  await ${loc}.click();`;
  }
}

function buildLivePlaywrightScript(url: string, flowName: string, elements: RecordedElement[]): string {
  const safeName = (flowName || 'recorded_flow').replace(/[^a-zA-Z0-9_]+/g, '_').toLowerCase() || 'recorded_flow';
  const lines = elements.map(stepLine);
  return [
    "import { test, expect } from '@playwright/test';",
    '',
    `test('${escapePlaywrightString(flowName || 'Recorded flow')}', async ({ page }) => {`,
    `  await page.goto('${escapePlaywrightString(url)}');`,
    ...(lines.length ? ['', ...lines] : ['', '  // Interact with the page — steps appear here']),
    '});',
    '',
    `// AutoCase · ${safeName} · ${elements.length} step${elements.length === 1 ? '' : 's'}`,
  ].join('\n');
}

function actionLabel(action: string): string {
  switch (action) {
    case 'fill':
      return 'Fill';
    case 'check':
      return 'Check';
    case 'select':
      return 'Select';
    case 'hover':
      return 'Hover';
    case 'assertVisible':
      return 'Assert';
    case 'assertText':
      return 'Assert text';
    default:
      return 'Click';
  }
}

/**
 * Fullscreen popup session: live site + Playwright inspector/script.
 * Opened via /?pwRecord=1&url=...&flow=...
 */
export const PlaywrightRecorderSession: React.FC = () => {
  const params = useMemo(() => new URLSearchParams(window.location.search), []);
  const initialUrl = params.get('url') || 'https://example.com';
  const initialFlow = params.get('flow') || 'Recorded flow';

  const [targetUrl, setTargetUrl] = useState(initialUrl);
  const [flowName, setFlowName] = useState(initialFlow);
  const [elements, setElements] = useState<RecordedElement[]>([]);
  const [recording, setRecording] = useState(true);
  const [dockTab, setDockTab] = useState<DockTab>('script');
  const [dockCollapsed, setDockCollapsed] = useState(false);
  const [urlDraft, setUrlDraft] = useState(initialUrl);
  const [copied, setCopied] = useState(false);
  const scriptEndRef = useRef<HTMLPreElement>(null);

  const proxySrc = `/api/playwright/proxy?url=${encodeURIComponent(targetUrl)}`;

  const liveScript = useMemo(
    () => buildLivePlaywrightScript(targetUrl, flowName, elements),
    [targetUrl, flowName, elements]
  );

  useEffect(() => {
    document.title = `Recording · ${flowName} · AutoCase`;
    const el = document.documentElement;
    const requestFs = async () => {
      try {
        if (!document.fullscreenElement) {
          await el.requestFullscreen();
        }
      } catch {
        /* browser may block — window is already sized fullscreen-ish */
      }
    };
    void requestFs();
  }, [flowName]);

  useEffect(() => {
    scriptEndRef.current?.scrollTo({ top: scriptEndRef.current.scrollHeight, behavior: 'smooth' });
  }, [liveScript]);

  useEffect(() => {
    if (!recording) return;

    const onMessage = (event: MessageEvent) => {
      const data = event.data;
      if (!data || data.source !== 'autocase-recorder') return;

      const action = String(data.action || 'click');
      const selector = String(data.selector || '').trim();
      if (!selector) return;

      const next: RecordedElement = {
        id: crypto.randomUUID(),
        name: String(data.name || selector).slice(0, 80),
        selectorType: String(data.selectorType || 'css'),
        selector,
        action: action === 'uncheck' ? 'check' : action,
        value: String(data.value || ''),
        notes: 'Live recording',
      };

      setElements((prev) => {
        if (next.action === 'fill' && prev.length) {
          const last = prev[prev.length - 1];
          if (
            last.action === 'fill' &&
            last.selector === next.selector &&
            last.selectorType === next.selectorType
          ) {
            const copy = [...prev];
            copy[copy.length - 1] = { ...last, value: next.value, name: next.name };
            return copy;
          }
        }
        if (next.action === 'click' && prev.length) {
          const last = prev[prev.length - 1];
          if (last.action === 'click' && last.selector === next.selector) return prev;
        }
        return [...prev, next];
      });
      setDockTab('script');
    };

    window.addEventListener('message', onMessage);
    return () => window.removeEventListener('message', onMessage);
  }, [recording]);

  const notifyOpener = (type: 'update' | 'done' | 'closed') => {
    try {
      window.opener?.postMessage(
        {
          source: 'autocase-pw-session',
          type,
          flowName,
          targetUrl,
          elements,
          script: liveScript,
        },
        window.location.origin
      );
    } catch {
      /* opener may be gone */
    }
  };

  useEffect(() => {
    notifyOpener('update');
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [elements, liveScript, flowName, targetUrl]);

  useEffect(() => {
    const onUnload = () => notifyOpener('closed');
    window.addEventListener('beforeunload', onUnload);
    return () => window.removeEventListener('beforeunload', onUnload);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [elements, liveScript, flowName, targetUrl]);

  const navigate = (raw: string) => {
    let url = raw.trim();
    if (!url) return;
    if (!/^https?:\/\//i.test(url)) url = `https://${url}`;
    setTargetUrl(url);
    setUrlDraft(url);
    setElements([]);
    setRecording(true);
  };

  const copyScript = async () => {
    await navigator.clipboard.writeText(liveScript);
    setCopied(true);
    window.setTimeout(() => setCopied(false), 1600);
  };

  const finish = () => {
    notifyOpener('done');
    if (document.fullscreenElement) {
      void document.exitFullscreen().catch(() => undefined);
    }
    window.close();
  };

  return (
    <div className="pw-popup">
      <header className="pw-popup-chrome">
        <div className="pw-popup-brand">
          <AutoCaseLogo size={22} dark />
          <span>
            Auto<span className="brand-case">Case</span>
            <em> Recorder</em>
          </span>
        </div>

        <div className="pw-popup-url">
          <span className={`pw-popup-rec-dot ${recording ? 'is-live' : ''}`} />
          <input
            value={urlDraft}
            onChange={(e) => setUrlDraft(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter') navigate(urlDraft);
            }}
            spellCheck={false}
            aria-label="Recording URL"
          />
          <button type="button" className="pw-popup-go" onClick={() => navigate(urlDraft)}>
            Go
          </button>
        </div>

        <div className="pw-popup-actions">
          <input
            className="pw-popup-flow"
            value={flowName}
            onChange={(e) => setFlowName(e.target.value)}
            aria-label="Flow name"
          />
          <button
            type="button"
            className={`pw-popup-btn ${recording ? 'is-stop' : 'is-start'}`}
            onClick={() => setRecording((v) => !v)}
          >
            {recording ? 'Stop' : 'Resume'}
          </button>
          <button type="button" className="pw-popup-btn is-ghost" onClick={() => setElements([])}>
            Clear
          </button>
          <button type="button" className="pw-popup-btn is-primary" onClick={finish}>
            Done
          </button>
        </div>
      </header>

      <div className={`pw-popup-stage ${dockCollapsed ? 'dock-collapsed' : ''}`}>
        <div className="pw-popup-viewport">
          <iframe
            key={proxySrc}
            title="Recording target"
            src={proxySrc}
            className="pw-popup-frame"
            sandbox="allow-same-origin allow-scripts allow-forms allow-popups allow-popups-to-escape-sandbox allow-downloads"
          />
          {!recording && (
            <div className="pw-popup-paused">
              <p>Recording paused</p>
              <button type="button" onClick={() => setRecording(true)}>
                Resume
              </button>
            </div>
          )}
        </div>

        <aside className={`pw-popup-dock ${dockCollapsed ? 'is-collapsed' : ''}`}>
          <div className="pw-popup-dock-bar">
            <div className="pw-popup-dock-tabs">
              <button
                type="button"
                className={dockTab === 'script' ? 'active' : ''}
                onClick={() => setDockTab('script')}
              >
                Script
              </button>
              <button
                type="button"
                className={dockTab === 'inspector' ? 'active' : ''}
                onClick={() => setDockTab('inspector')}
              >
                Inspector
                <span>{elements.length}</span>
              </button>
            </div>
            <div className="pw-popup-dock-tools">
              <button type="button" onClick={() => void copyScript()}>
                {copied ? 'Copied' : 'Copy'}
              </button>
              <button type="button" onClick={() => setDockCollapsed((v) => !v)}>
                {dockCollapsed ? 'Expand' : 'Collapse'}
              </button>
            </div>
          </div>

          {!dockCollapsed && dockTab === 'script' && (
            <pre className="pw-popup-script" ref={scriptEndRef}>
              {liveScript}
            </pre>
          )}

          {!dockCollapsed && dockTab === 'inspector' && (
            <div className="pw-popup-inspector">
              {elements.length === 0 ? (
                <p className="pw-popup-empty">Click and type on the page to capture steps.</p>
              ) : (
                elements.map((el, idx) => (
                  <div key={el.id} className="pw-popup-step">
                    <span className="pw-popup-step-idx">{idx + 1}</span>
                    <div>
                      <strong>
                        {actionLabel(el.action)}
                        {el.action === 'fill' && el.value ? ` “${el.value}”` : ''}
                      </strong>
                      <code>{el.selector}</code>
                    </div>
                    <button
                      type="button"
                      aria-label="Remove step"
                      onClick={() => setElements((prev) => prev.filter((x) => x.id !== el.id))}
                    >
                      ×
                    </button>
                  </div>
                ))
              )}
            </div>
          )}
        </aside>
      </div>
    </div>
  );
};
