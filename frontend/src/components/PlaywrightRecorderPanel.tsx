import React, { useEffect, useMemo, useRef, useState } from 'react';
import { BackToHome } from './BackToHome';
import type { ProjectItem } from '../types';

type RecordedElement = {
  id: string;
  name: string;
  selectorType: string;
  selector: string;
  action: string;
  value: string;
  notes: string;
};

type GenerateResult = {
  generationId: number;
  status: string;
  scenarios: Array<{ title: string; steps: string[]; expectedResult: string }>;
  artifacts: Array<{
    id: number;
    language: string;
    framework: string;
    fileName: string;
    content: string;
  }>;
};

type PlaywrightRecorderPanelProps = {
  projects: ProjectItem[];
  onBackHome?: () => void;
};

type SessionPayload = {
  flowName: string;
  targetUrl: string;
  elements: RecordedElement[];
  script: string;
};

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

export const PlaywrightRecorderPanel: React.FC<PlaywrightRecorderPanelProps> = ({
  projects,
  onBackHome,
}) => {
  const [flowName, setFlowName] = useState('Recorded flow');
  const [targetUrl, setTargetUrl] = useState('https://jay-gow.github.io/Portfolio/');
  const [elements, setElements] = useState<RecordedElement[]>([]);
  const [liveScript, setLiveScript] = useState(() =>
    buildLivePlaywrightScript('https://jay-gow.github.io/Portfolio/', 'Recorded flow', [])
  );
  const [codegenPaste, setCodegenPaste] = useState('');
  const [projectId, setProjectId] = useState('');
  const [saveToHistory, setSaveToHistory] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [info, setInfo] = useState<string | null>(null);
  const [result, setResult] = useState<GenerateResult | null>(null);
  const [activeArtifact, setActiveArtifact] = useState(0);
  const [sessionOpen, setSessionOpen] = useState(false);
  const [importOpen, setImportOpen] = useState(false);
  const popupRef = useRef<Window | null>(null);

  const previewScript = useMemo(() => {
    if (elements.length || sessionOpen) return liveScript;
    return buildLivePlaywrightScript(targetUrl, flowName, elements);
  }, [elements, sessionOpen, liveScript, targetUrl, flowName]);

  useEffect(() => {
    const onMessage = (event: MessageEvent) => {
      if (event.origin !== window.location.origin) return;
      const data = event.data;
      if (!data || data.source !== 'autocase-pw-session') return;

      const payload = data as SessionPayload & { type: string };
      if (payload.flowName) setFlowName(payload.flowName);
      if (payload.targetUrl) setTargetUrl(payload.targetUrl);
      if (Array.isArray(payload.elements)) setElements(payload.elements);
      if (typeof payload.script === 'string') setLiveScript(payload.script);

      if (payload.type === 'done' || payload.type === 'closed') {
        setSessionOpen(false);
        popupRef.current = null;
        if (payload.type === 'done') {
          setInfo(
            `Recording finished · ${payload.elements?.length ?? 0} step${
              (payload.elements?.length ?? 0) === 1 ? '' : 's'
            }. Review and generate suites below.`
          );
        }
      } else {
        setSessionOpen(true);
      }
    };

    window.addEventListener('message', onMessage);
    return () => window.removeEventListener('message', onMessage);
  }, []);

  useEffect(() => {
    const timer = window.setInterval(() => {
      if (popupRef.current && popupRef.current.closed) {
        popupRef.current = null;
        setSessionOpen(false);
      }
    }, 800);
    return () => window.clearInterval(timer);
  }, []);

  const normalizeUrl = (raw: string) => {
    let url = raw.trim();
    if (!url) return '';
    if (!/^https?:\/\//i.test(url)) url = `https://${url}`;
    return url;
  };

  const openRecorderPopup = () => {
    setError(null);
    setInfo(null);
    setResult(null);

    const url = normalizeUrl(targetUrl);
    if (!url) {
      setError('Enter a URL to open in the recorder.');
      return;
    }
    setTargetUrl(url);

    const qs = new URLSearchParams({
      pwRecord: '1',
      url,
      flow: flowName || 'Recorded flow',
    });
    const features = [
      'popup=yes',
      `width=${Math.max(1024, window.screen.availWidth)}`,
      `height=${Math.max(700, window.screen.availHeight)}`,
      'left=0',
      'top=0',
      'menubar=no',
      'toolbar=no',
      'location=yes',
      'status=no',
      'resizable=yes',
      'scrollbars=yes',
    ].join(',');

    const win = window.open(`${window.location.origin}/?${qs.toString()}`, 'autocase-pw-recorder', features);
    if (!win) {
      setError('Popup blocked. Allow popups for AutoCase, then try again.');
      return;
    }

    try {
      win.focus();
      win.moveTo(0, 0);
      win.resizeTo(window.screen.availWidth, window.screen.availHeight);
    } catch {
      /* some browsers restrict move/resize */
    }

    popupRef.current = win;
    setSessionOpen(true);
    setElements([]);
    setLiveScript(buildLivePlaywrightScript(url, flowName, []));
    setInfo('Recorder opened in a fullscreen window. Interact with the site there — script syncs back here.');
  };

  const focusPopup = () => {
    if (popupRef.current && !popupRef.current.closed) {
      popupRef.current.focus();
      return;
    }
    openRecorderPopup();
  };

  const parseCodegen = async () => {
    setBusy(true);
    setError(null);
    setInfo(null);
    try {
      const res = await fetch('/api/playwright/parse-codegen', {
        method: 'POST',
        credentials: 'include',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          codegenScript: codegenPaste,
          defaultUrl: normalizeUrl(targetUrl) || undefined,
        }),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) throw new Error(data.error || 'Could not parse codegen script');

      const parsed = (data.elements || []) as RecordedElement[];
      const withIds = parsed.map((el) => ({ ...el, id: el.id || crypto.randomUUID() }));
      setElements(withIds);
      if (data.targetUrl) setTargetUrl(String(data.targetUrl));
      const url = data.targetUrl ? String(data.targetUrl) : normalizeUrl(targetUrl);
      setLiveScript(buildLivePlaywrightScript(url, flowName, withIds));
      setInfo(`Imported ${withIds.length} step${withIds.length === 1 ? '' : 's'} from Playwright codegen.`);
      setImportOpen(false);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Parse failed');
    } finally {
      setBusy(false);
    }
  };

  const generate = async () => {
    setBusy(true);
    setError(null);
    setInfo(null);
    setResult(null);
    try {
      const url = normalizeUrl(targetUrl);
      const res = await fetch('/api/playwright/generate', {
        method: 'POST',
        credentials: 'include',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          flowName: flowName.trim() || 'Recorded flow',
          targetUrl: url || undefined,
          projectId: projectId ? Number(projectId) : undefined,
          saveToHistory,
          elements: elements.map(({ id: _id, ...rest }) => rest),
        }),
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) throw new Error(data.error || 'Generation failed');
      setResult(data as GenerateResult);
      setActiveArtifact(0);
      setInfo(
        saveToHistory
          ? `Saved generation #${data.generationId} · ${data.artifacts?.length || 0} artifact(s).`
          : `Generated ${data.artifacts?.length || 0} suite file(s). Enable history to persist.`
      );
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Generation failed');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="pw-launch">
      <div className="pw-launch-top">
        {onBackHome && <BackToHome onBack={onBackHome} />}
        <div className="pw-launch-heading">
          <p className="eyebrow">Playwright</p>
          <h2>Record in a fullscreen window</h2>
          <p>
            Start opens a dedicated recorder popup — full page, live script, and inspector — like Playwright
            Codegen. Steps sync back here when you finish.
          </p>
        </div>
      </div>

      <div className="pw-launch-grid">
        <section className="pw-launch-card">
          <label>
            Flow name
            <input value={flowName} onChange={(e) => setFlowName(e.target.value)} />
          </label>
          <label>
            Site URL
            <input
              value={targetUrl}
              onChange={(e) => setTargetUrl(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter') openRecorderPopup();
              }}
              placeholder="https://app.example.com/login"
              spellCheck={false}
            />
          </label>

          <div className="pw-launch-cta-row">
            {sessionOpen ? (
              <>
                <button type="button" className="pw-launch-start is-live" onClick={focusPopup}>
                  <span className="pw-launch-pulse" />
                  Recorder is open — focus window
                </button>
                <button
                  type="button"
                  className="pw-launch-secondary"
                  onClick={() => {
                    popupRef.current?.close();
                    popupRef.current = null;
                    setSessionOpen(false);
                  }}
                >
                  Close recorder
                </button>
              </>
            ) : (
              <button type="button" className="pw-launch-start" onClick={openRecorderPopup}>
                <span className="pw-launch-rec" />
                Start recording
              </button>
            )}
            <button type="button" className="pw-launch-secondary" onClick={() => setImportOpen((v) => !v)}>
              {importOpen ? 'Hide codegen import' : 'Import codegen'}
            </button>
          </div>

          {importOpen && (
            <div className="pw-launch-import">
              <textarea
                value={codegenPaste}
                onChange={(e) => setCodegenPaste(e.target.value)}
                placeholder="Paste output from `npx playwright codegen`…"
                rows={8}
              />
              <button type="button" disabled={busy || !codegenPaste.trim()} onClick={() => void parseCodegen()}>
                Parse into steps
              </button>
            </div>
          )}

          <div className="pw-launch-meta">
            <label>
              Project
              <select value={projectId} onChange={(e) => setProjectId(e.target.value)}>
                <option value="">No project</option>
                {projects.map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.name}
                  </option>
                ))}
              </select>
            </label>
            <label className="pw-launch-check">
              <input
                type="checkbox"
                checked={saveToHistory}
                onChange={(e) => setSaveToHistory(e.target.checked)}
              />
              Save generation to history
            </label>
          </div>

          {error && <div className="error-banner">{error}</div>}
          {info && <div className="success-banner">{info}</div>}
        </section>

        <section className="pw-launch-preview">
          <div className="pw-launch-preview-bar">
            <strong>Live script preview</strong>
            <span>
              {elements.length} step{elements.length === 1 ? '' : 's'}
              {sessionOpen ? ' · recording…' : ''}
            </span>
          </div>
          <pre>{previewScript}</pre>
          {elements.length > 0 && (
            <div className="pw-launch-steps">
              {elements.map((el, idx) => (
                <div key={el.id} className="pw-launch-step">
                  <span>{idx + 1}</span>
                  <div>
                    <strong>
                      {actionLabel(el.action)}
                      {el.action === 'fill' && el.value ? ` “${el.value}”` : ''}
                    </strong>
                    <code>{el.selector}</code>
                  </div>
                </div>
              ))}
            </div>
          )}
          <button
            type="button"
            className="pw-launch-generate"
            disabled={busy || elements.length === 0}
            onClick={() => void generate()}
          >
            {busy ? 'Generating…' : 'Generate Playwright suites'}
          </button>
        </section>
      </div>

      {result && (
        <section className="pw-launch-result">
          <div className="pw-launch-result-head">
            <h3>Generated artifacts</h3>
            <span>
              #{result.generationId} · {result.status}
            </span>
          </div>
          <div className="pw-artifact-tabs">
            {result.artifacts.map((art, idx) => (
              <button
                key={art.id}
                type="button"
                className={idx === activeArtifact ? 'active' : ''}
                onClick={() => setActiveArtifact(idx)}
              >
                {art.fileName}
              </button>
            ))}
          </div>
          {result.artifacts[activeArtifact] && (
            <pre className="code-block">{result.artifacts[activeArtifact].content}</pre>
          )}
        </section>
      )}
    </div>
  );
};
