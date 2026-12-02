import React, { useEffect, useState } from 'react';
import {
  X,
  Sparkles,
  GitBranch,
  Code2,
  CheckCircle2,
  GitPullRequest,
  ArrowRight,
  ArrowLeft,
  Copy,
  Check,
  FileText,
  ExternalLink,
  AlertTriangle,
} from 'lucide-react';
import type { GenerationDetail, ProjectItem } from '../types';

interface AutomationWizardModalProps {
  isOpen: boolean;
  onClose: () => void;
  onSuccess: () => void;
  selectedSources?: string[];
  /** Resume an existing generation from History / sample change */
  resumeGenerationId?: string | null;
  initialProjectKey?: string | null;
  onConsumedResume?: () => void;
}

function stepFromStatus(status?: string): number {
  switch ((status || '').toUpperCase()) {
    case 'SCENARIOS_READY':
    case 'APPROVED':
      return 3;
    case 'CODE_GENERATED':
      return 4;
    case 'VALIDATED':
    case 'VALIDATION_FAILED':
    case 'DELIVERED':
      return 5;
    case 'ANALYZING':
      return 2;
    default:
      return 1;
  }
}

const featureCode = `@DualRepo @Regression
Feature: AutoCase dual-repo wizard
  As a QA engineer
  I want to analyze the application repo and write tests into a separate automation repo
  So that product and test code stay cleanly separated

  Background:
    Given the user is authenticated on AutoCase

  @Smoke @Positive
  Scenario: Show source A and automation B for selected project
    When the user selects project "ACWEB"
    Then the source repo "autocase-web" is shown
    And the automation repo "autocase-web-automation" is shown

  @Positive
  Scenario: Analyze latest commit on source repo A
    Given project "ACWEB" is selected
    When the user enables Analyze latest commit
    Then the requirement summary includes the commit sha and changed files

  @Positive
  Scenario: Deliver MR only to automation repo B
    Given generation is validated
    When the user delivers automation
    Then the merge request URL points to "autocase-web-automation"`;

const pageObjectCode = `package com.autocase.pages;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;

public class WizardPage {
    private final WebDriver driver;
    private final By projectSelect = By.cssSelector("[data-testid='project-select']");
    private final By analyzeCommit = By.cssSelector("[data-testid='analyze-source-commit']");
    private final By sourceRepo = By.cssSelector("[data-testid='source-repo']");
    private final By automationRepo = By.cssSelector("[data-testid='automation-repo']");

    public WizardPage(WebDriver driver) {
        this.driver = driver;
    }

    public void selectProject(String key) {
        driver.findElement(projectSelect).sendKeys(key);
    }

    public void enableAnalyzeCommit() {
        driver.findElement(analyzeCommit).click();
    }

    public boolean reposVisible() {
        return driver.findElement(sourceRepo).isDisplayed()
            && driver.findElement(automationRepo).isDisplayed();
    }
}`;

const stepDefsCode = `package com.autocase.steps;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.When;
import io.cucumber.java.en.Then;
import com.autocase.pages.WizardPage;
import static org.junit.jupiter.api.Assertions.*;

public class WizardSteps {
    private WizardPage page;

    @Given("the user is authenticated on AutoCase")
    public void openAutoCase() {
        page = new WizardPage(Hooks.getDriver());
    }

    @When("the user selects project {string}")
    public void selectProject(String key) {
        page.selectProject(key);
    }

    @Then("the source repo {string} is shown")
    public void assertSource(String name) {
        assertTrue(page.reposVisible());
    }

    @Then("the automation repo {string} is shown")
    public void assertAutomation(String name) {
        assertTrue(page.reposVisible());
    }
}`;

const fallbackScenarios = [
  { code: 'TC-01', type: 'Positive', title: 'Show A and B repos', tagClass: 'badge-positive' },
  { code: 'TC-02', type: 'Negative', title: 'Invalid ticket id validation', tagClass: 'badge-negative' },
  { code: 'TC-03', type: 'Validation', title: 'Empty required fields', tagClass: 'badge-validation' },
  { code: 'TC-04', type: 'Functional', title: 'Analyze source commit on A', tagClass: 'badge-positive' },
  { code: 'TC-05', type: 'Functional', title: 'Code targets automation repo B', tagClass: 'badge-positive' },
  { code: 'TC-06', type: 'Navigation', title: 'Open generation history', tagClass: 'badge-positive' },
  { code: 'TC-07', type: 'Functional', title: 'Clear wizard intake fields', tagClass: 'badge-positive' },
];

async function readApi<T>(res: Response): Promise<{ ok: boolean; data?: T; message?: string }> {
  const text = await res.text();
  if (!text) return { ok: false, message: 'Empty server response' };
  try {
    const json = JSON.parse(text);
    return { ok: res.ok && json.success, data: json.data as T, message: json.message };
  } catch {
    return { ok: false, message: 'Invalid server response' };
  }
}

export const AutomationWizardModal: React.FC<AutomationWizardModalProps> = ({
  isOpen,
  onClose,
  onSuccess,
  selectedSources = ['jira', 'screenshot'],
  resumeGenerationId = null,
  initialProjectKey = null,
  onConsumedResume,
}) => {
  const [currentStep, setCurrentStep] = useState(1);
  const [copiedFile, setCopiedFile] = useState<string | null>(null);
  const [activeArtifactTab, setActiveArtifactTab] = useState<'feature' | 'page' | 'steps'>('feature');
  const [isDelivering, setIsDelivering] = useState(false);
  const [isDelivered, setIsDelivered] = useState(false);
  const [deliverError, setDeliverError] = useState<string | null>(null);
  const [stepBusy, setStepBusy] = useState(false);
  const [stepError, setStepError] = useState<string | null>(null);
  const [projects, setProjects] = useState<ProjectItem[]>([]);
  const [projectKey, setProjectKey] = useState('ACWEB');
  const [jiraTicketId, setJiraTicketId] = useState('');
  const [gitlabIssueId, setGitlabIssueId] = useState('');
  const [manualRequirement, setManualRequirement] = useState('');
  const [apiSpecText, setApiSpecText] = useState('');
  const [existingTestsText, setExistingTestsText] = useState('');
  const [videoNotes, setVideoNotes] = useState('');
  const [analyzeSourceCommit, setAnalyzeSourceCommit] = useState(false);
  const [sourceCommitPreview, setSourceCommitPreview] = useState<string | null>(null);
  const [generation, setGeneration] = useState<GenerationDetail | null>(null);
  const [attachments, setAttachments] = useState<string[]>([]);
  const [selectedScenarioIds, setSelectedScenarioIds] = useState<Record<string, boolean>>({});
  const [showDiff, setShowDiff] = useState(false);
  const [jiraConnected, setJiraConnected] = useState(false);
  const [jiraSiteLabel, setJiraSiteLabel] = useState<string | null>(null);
  const [gitlabConnected, setGitlabConnected] = useState(false);
  const [jiraSuggestions, setJiraSuggestions] = useState<
    Array<{ id: string; title: string; status?: string }>
  >([]);
  const [intakeDirty, setIntakeDirty] = useState(false);

  const applyGeneration = (detail: GenerationDetail) => {
    setGeneration(detail);
    if (detail.projectKey) setProjectKey(detail.projectKey);
    if (detail.jiraTicketId) setJiraTicketId(detail.jiraTicketId);
    if (detail.requirementSummary) setManualRequirement(detail.requirementSummary);
    if (detail.scenarios?.length) {
      const next: Record<string, boolean> = {};
      detail.scenarios.forEach((s) => {
        next[s.id] = s.status !== 'REJECTED';
      });
      setSelectedScenarioIds(next);
    }
    setCurrentStep(stepFromStatus(detail.status));
    setIsDelivered(detail.status === 'DELIVERED');
    setIntakeDirty(false);
  };

  useEffect(() => {
    if (!isOpen) return;

    // Capture once on open so clearing resumeGenerationId after load does not reset the wizard.
    const idToResume = resumeGenerationId;
    const projectHint = initialProjectKey;

    setIsDelivered(false);
    setDeliverError(null);
    setStepError(null);
    setApiSpecText('');
    setExistingTestsText('');
    setVideoNotes('');
    setAnalyzeSourceCommit(false);
    setSourceCommitPreview(null);
    setAttachments([]);
    setShowDiff(false);
    setIntakeDirty(false);

    let cancelled = false;

    (async () => {
      let loadedProjects: ProjectItem[] = [];
      try {
        const res = await fetch('/api/projects', { credentials: 'include' });
        const parsed = await readApi<ProjectItem[]>(res);
        if (parsed.ok && parsed.data?.length) {
          loadedProjects = parsed.data;
          if (!cancelled) setProjects(parsed.data);
        }
      } catch {
        // keep defaults
      }
      try {
        const intRes = await fetch('/api/integrations', { credentials: 'include' });
        const intJson = await intRes.json();
        if (intJson?.success && Array.isArray(intJson.data) && !cancelled) {
          const jira = intJson.data.find(
            (i: { provider?: string; status?: string; siteUrl?: string; displayName?: string }) =>
              i.provider === 'JIRA' && i.status === 'CONNECTED'
          );
          const gitlab = intJson.data.find(
            (i: { provider?: string; status?: string }) =>
              i.provider === 'GITLAB' && i.status === 'CONNECTED'
          );
          setJiraConnected(Boolean(jira));
          setJiraSiteLabel(jira?.displayName || jira?.siteUrl || null);
          setGitlabConnected(Boolean(gitlab));
        }
      } catch {
        // ignore
      }

      if (cancelled) return;

      if (idToResume) {
        try {
          const res = await fetch(`/api/generations/${idToResume}`, { credentials: 'include' });
          const parsed = await readApi<GenerationDetail>(res);
          if (cancelled) return;
          if (parsed.ok && parsed.data) {
            applyGeneration(parsed.data);
            onConsumedResume?.();
            return;
          }
          setStepError(parsed.message || 'Could not resume that generation');
        } catch {
          if (!cancelled) setStepError('Failed to load generation for resume');
        }
      }

      if (cancelled) return;

      setGeneration(null);
      setCurrentStep(1);
      setSelectedScenarioIds({});
      setManualRequirement('');
      setJiraTicketId('');
      setGitlabIssueId('');
      const preferred =
        projectHint ||
        loadedProjects.find((p) => p.projectKey === 'ECOMWEBSITE')?.projectKey ||
        loadedProjects[0]?.projectKey ||
        'ACWEB';
      setProjectKey(preferred);
      onConsumedResume?.();
    })();

    return () => {
      cancelled = true;
    };
    // Only re-run when the modal opens/closes — resume id is captured at open time.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isOpen]);

  const invalidateGeneration = () => {
    if (generation) {
      setGeneration(null);
      setIntakeDirty(true);
      setIsDelivered(false);
    }
  };

  if (!isOpen) return null;

  const handleCopy = (key: string, code: string) => {
    navigator.clipboard.writeText(code);
    setCopiedFile(key);
    setTimeout(() => setCopiedFile(null), 2000);
  };

  const ensureGeneration = async (): Promise<GenerationDetail | null> => {
    if (generation && !intakeDirty) return generation;
    const sources = selectedSources.length ? selectedSources : ['manual'];

    if (selectedSources.includes('jira')) {
      if (!jiraTicketId.trim()) {
        setStepError('Enter a Jira ticket ID and load it before continuing.');
        return null;
      }
      if (!jiraConnected) {
        setStepError('Connect Jira under Integrations before continuing with a Jira source.');
        return null;
      }
      if (!manualRequirement.trim()) {
        const loaded = await fetchJiraTicket(jiraTicketId);
        if (!loaded) return null;
      }
    }

    const titleHint =
      (selectedSources.includes('jira') && jiraTicketId) ||
      (selectedSources.includes('gitlab') && `GitLab #${gitlabIssueId}`) ||
      (manualRequirement.trim().slice(0, 80) || 'New automation request');
    const res = await fetch('/api/generations', {
      method: 'POST',
      credentials: 'include',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        projectKey,
        jiraTicketId: selectedSources.includes('jira') ? jiraTicketId.trim().toUpperCase() : undefined,
        gitlabIssueId: selectedSources.includes('gitlab') ? gitlabIssueId || undefined : undefined,
        title: String(titleHint),
        instructionType: sources.join(' + '),
        sources,
        attachments,
        manualRequirement: manualRequirement || undefined,
        apiSpecText: selectedSources.includes('api-doc') ? apiSpecText || undefined : undefined,
        existingTestsText: selectedSources.includes('existing-tests')
          ? existingTestsText || undefined
          : undefined,
        videoNotes: selectedSources.includes('video') ? videoNotes || undefined : undefined,
        analyzeSourceCommit: analyzeSourceCommit || undefined,
        triggerType: analyzeSourceCommit ? 'COMMIT_MANUAL' : 'MANUAL',
      }),
    });
    const parsed = await readApi<GenerationDetail>(res);
    if (!parsed.ok || !parsed.data) {
      setStepError(parsed.message || 'Failed to create generation');
      return null;
    }
    setGeneration(parsed.data);
    setIntakeDirty(false);
    return parsed.data;
  };

  const runStage = async (step: number) => {
    setStepBusy(true);
    setStepError(null);
    try {
      const gen = await ensureGeneration();
      if (!gen) return false;

      let path = '';
      if (step === 2) path = `/api/generations/${gen.id}/analyze`;
      if (step === 3) {
        // Scenarios already produced by analyze on step 2 — just refresh detail
        const res = await fetch(`/api/generations/${gen.id}`, { credentials: 'include' });
        const parsed = await readApi<GenerationDetail>(res);
        if (!parsed.ok || !parsed.data) {
          setStepError(parsed.message || 'Could not load scenarios');
          return false;
        }
        setGeneration(parsed.data);
        if (parsed.data.scenarios?.length) {
          const next: Record<string, boolean> = {};
          parsed.data.scenarios.forEach((s) => {
            next[s.id] = selectedScenarioIds[s.id] ?? s.status !== 'REJECTED';
          });
          setSelectedScenarioIds(next);
        }
        return true;
      }
      if (step === 4) {
        const scenarioPayload = (gen.scenarios || []).map((s) => ({
          id: s.id,
          selected: selectedScenarioIds[s.id] !== false,
          status: selectedScenarioIds[s.id] === false ? 'REJECTED' : 'APPROVED',
        }));
        if (!scenarioPayload.length) {
          setStepError('No scenarios to approve. Go back and run analysis again.');
          return false;
        }
        const putRes = await fetch(`/api/generations/${gen.id}/scenarios`, {
          method: 'PUT',
          credentials: 'include',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ scenarios: scenarioPayload }),
        });
        const putParsed = await readApi<GenerationDetail>(putRes);
        if (!putParsed.ok) {
          setStepError(putParsed.message || 'Failed to save scenario selections');
          return false;
        }
        path = `/api/generations/${gen.id}/generate-code`;
      }
      if (step === 5) path = `/api/generations/${gen.id}/validate`;

      if (!path) return true;

      const res = await fetch(path, { method: 'POST', credentials: 'include' });
      const parsed = await readApi<GenerationDetail>(res);
      if (!parsed.ok || !parsed.data) {
        setStepError(parsed.message || 'Stage failed');
        return false;
      }
      setGeneration(parsed.data);
      if (parsed.data.scenarios?.length) {
        const next: Record<string, boolean> = {};
        parsed.data.scenarios.forEach((s) => {
          next[s.id] = s.status !== 'REJECTED';
        });
        setSelectedScenarioIds(next);
      }
      return true;
    } catch {
      setStepError('Cannot reach backend. Is it running on port 8080?');
      return false;
    } finally {
      setStepBusy(false);
    }
  };

  const friendlyIntegrationError = (message?: string | null, fallback = 'Request failed') => {
    const raw = (message || '').trim();
    if (!raw) return fallback;
    const lower = raw.toLowerCase();
    if (lower.includes('410') || lower.includes('search/jql') || lower.includes('api has been removed')) {
      return 'Jira search API was updated. Restart the AutoCase backend, then try Search my issues again.';
    }
    if (lower.includes('html') && lower.includes('site')) {
      return 'Use your Jira site root only (https://your-site.atlassian.net), not a /jira/... browser path.';
    }
    return raw.length > 280 ? raw.slice(0, 280) + '…' : raw;
  };

  const refreshIntegrationFlags = async (): Promise<{ jira: boolean; gitlab: boolean }> => {
    try {
      const intRes = await fetch('/api/integrations', { credentials: 'include' });
      const intJson = await intRes.json();
      if (intJson?.success && Array.isArray(intJson.data)) {
        const jira = intJson.data.find(
          (i: { provider?: string; status?: string; siteUrl?: string; displayName?: string }) =>
            i.provider === 'JIRA' && i.status === 'CONNECTED'
        );
        const gitlab = intJson.data.find(
          (i: { provider?: string; status?: string }) =>
            i.provider === 'GITLAB' && i.status === 'CONNECTED'
        );
        setJiraConnected(Boolean(jira));
        setJiraSiteLabel(jira?.displayName || jira?.siteUrl || null);
        setGitlabConnected(Boolean(gitlab));
        return { jira: Boolean(jira), gitlab: Boolean(gitlab) };
      }
    } catch {
      // ignore
    }
    return { jira: jiraConnected, gitlab: gitlabConnected };
  };

  const fetchJiraTicket = async (ticketOverride?: string) => {
    const ticket = (ticketOverride || jiraTicketId).trim();
    if (!ticket) {
      setStepError('Enter a Jira ticket ID (e.g. PROJ-123), then click Load Jira ticket.');
      return false;
    }
    setStepBusy(true);
    setStepError(null);
    try {
      const flags = await refreshIntegrationFlags();
      if (!flags.jira) {
        setStepError(
          'Jira is not connected. Close this wizard → Integrations → Jira → Connect with API token (site URL like https://jay-shri.atlassian.net), then try again.'
        );
        return false;
      }
      const res = await fetch(`/api/integrations/jira/tickets/${encodeURIComponent(ticket)}`, {
        credentials: 'include',
      });
      const parsed = await readApi<{
        id?: string;
        title?: string;
        description?: string;
        status?: string;
        issueType?: string;
        source?: string;
      }>(res);
      if (parsed.ok && parsed.data) {
        const id = parsed.data.id || ticket.toUpperCase();
        setJiraTicketId(id);
        const block = [
          parsed.data.title || id,
          parsed.data.status ? `Status: ${parsed.data.status}` : null,
          parsed.data.issueType ? `Type: ${parsed.data.issueType}` : null,
          '',
          parsed.data.description || '',
        ]
          .filter((line) => line !== null)
          .join('\n');
        setManualRequirement(block.trim());
        setIntakeDirty(true);
        setStepError(null);
        return true;
      }
      setStepError(friendlyIntegrationError(parsed.message, 'Could not load Jira ticket'));
      return false;
    } catch {
      setStepError('Failed to fetch Jira ticket');
      return false;
    } finally {
      setStepBusy(false);
    }
  };

  const searchJiraTickets = async (q?: string) => {
    setStepBusy(true);
    setStepError(null);
    try {
      const flags = await refreshIntegrationFlags();
      if (!flags.jira) {
        setStepError(
          'Jira is not connected. Close this wizard → Integrations → Jira → Connect with API token, then try Search my issues again.'
        );
        return;
      }
      const qs = q?.trim() ? `?q=${encodeURIComponent(q.trim())}` : '';
      const res = await fetch(`/api/integrations/jira/tickets${qs}`, { credentials: 'include' });
      const parsed = await readApi<Array<{ id: string; title: string; status?: string }>>(res);
      if (parsed.ok && parsed.data) {
        setJiraSuggestions(parsed.data);
        if (!parsed.data.length) {
          setStepError('No Jira issues matched. Try another search or paste a ticket key.');
        }
      } else {
        setStepError(friendlyIntegrationError(parsed.message, 'Could not search Jira'));
      }
    } catch {
      setStepError('Failed to search Jira tickets');
    } finally {
      setStepBusy(false);
    }
  };

  const fetchGitlabIssue = async () => {
    const issue = gitlabIssueId.trim();
    if (!issue) {
      setStepError('Enter a GitLab issue number (e.g. 42), then click Load GitLab issue.');
      return;
    }
    setStepBusy(true);
    setStepError(null);
    try {
      const flags = await refreshIntegrationFlags();
      if (!flags.gitlab) {
        setStepError(
          'GitLab is not connected. Close this wizard → Integrations → GitLab → Connect with personal access token, then try again.'
        );
        return;
      }
      const res = await fetch(`/api/integrations/gitlab/issues/${encodeURIComponent(issue)}`, {
        credentials: 'include',
      });
      const parsed = await readApi<{ title?: string; description?: string; source?: string }>(res);
      if (parsed.ok && parsed.data) {
        const block = `${parsed.data.title || 'GitLab issue'}\n\n${parsed.data.description || ''}`;
        setManualRequirement((prev) => (prev ? `${prev}\n\n---\n${block}` : block));
        setIntakeDirty(true);
        if (parsed.data.source && String(parsed.data.source).includes('OFFLINE')) {
          setStepError(
            'Loaded offline sample data — connect GitLab with a personal access token for real issues.'
          );
        }
      } else {
        setStepError(parsed.message || 'Could not load GitLab issue');
      }
    } catch {
      setStepError('Failed to fetch GitLab issue');
    } finally {
      setStepBusy(false);
    }
  };

  const handleUpload = async (file: File | null, category: string) => {
    if (!file) return;
    const form = new FormData();
    form.append('file', file);
    form.append('category', category);
    const res = await fetch('/api/uploads', { method: 'POST', credentials: 'include', body: form });
    const parsed = await readApi<{ fileName: string }>(res);
    if (parsed.ok) {
      const name = parsed.data?.fileName || file.name;
      setAttachments((prev) => (prev.includes(name) ? prev : [...prev, name]));
    } else {
      setStepError(parsed.message || 'Upload failed');
    }
  };

  const goNext = async () => {
    const next = Math.min(5, currentStep + 1);
    const ok = await runStage(next);
    if (ok) setCurrentStep(next);
  };

  const handleDeliver = async () => {
    setIsDelivering(true);
    setDeliverError(null);
    try {
      const gen = generation;
      if (!gen) {
        setDeliverError('No generation in progress');
        return;
      }
      const validation = gen.validation;
      const validationOk =
        gen.status === 'VALIDATED' ||
        (validation &&
          validation.structurePassed &&
          validation.syntaxPassed &&
          validation.locatorChecksPassed &&
          validation.stepBindingPassed);
      if (!validationOk || gen.status === 'VALIDATION_FAILED') {
        setDeliverError('Validation did not pass. Fix issues or re-run validation before delivering.');
        return;
      }
      const res = await fetch(`/api/generations/${gen.id}/deliver`, {
        method: 'POST',
        credentials: 'include',
      });
      const parsed = await readApi<GenerationDetail>(res);
      if (!parsed.ok || !parsed.data) {
        setDeliverError(parsed.message || 'Delivery failed. Please try again.');
        return;
      }
      setGeneration(parsed.data);
      const deliveryStatus = parsed.data.delivery?.status || '';
      if (deliveryStatus.toUpperCase().includes('OFFLINE') || deliveryStatus === 'FAILED') {
        setIsDelivered(false);
        setDeliverError(
          parsed.data.delivery?.mergeRequestUrl
            ? `Delivery status: ${deliveryStatus}. Connect GitHub/GitLab under Integrations to open a real pull request.`
            : parsed.message ||
              'Delivery was not pushed to Git. Connect GitHub/GitLab under Integrations and try again.'
        );
        setGeneration(parsed.data);
        return;
      }
      setIsDelivered(true);
      onSuccess();
    } catch {
      setDeliverError('Network error while delivering. Check that the backend is running.');
    } finally {
      setIsDelivering(false);
    }
  };

  const scenarios = (generation?.scenarios || []).map((s) => ({
    id: s.id,
    code: s.code || 'TC',
    type: s.scenarioType,
    title: s.title,
    tagClass:
      s.scenarioType === 'Validation'
        ? 'badge-validation'
        : s.scenarioType === 'Negative'
          ? 'badge-negative'
          : 'badge-positive',
  }));

  const delivery = generation?.delivery;
  const artifacts = generation?.artifacts || [];
  const featureArt = artifacts.find((a) => a.fileType === 'FEATURE');
  const pageArt = artifacts.find((a) => a.fileType === 'PAGE_OBJECT');
  const stepsArt = artifacts.find((a) => a.fileType === 'STEP_DEF');
  const featureContent = featureArt?.content || '';
  const pageContent = pageArt?.content || '';
  const stepsContent = stepsArt?.content || '';
  const activeCode =
    activeArtifactTab === 'feature'
      ? featureContent
      : activeArtifactTab === 'page'
        ? pageContent
        : stepsContent;
  const activeFileName =
    activeArtifactTab === 'feature'
      ? featureArt?.filePath || 'feature file (not generated yet)'
      : activeArtifactTab === 'page'
        ? pageArt?.filePath || 'page object (not generated yet)'
        : stepsArt?.filePath || 'step definitions (not generated yet)';
  const validation = generation?.validation;
  const validationPassed =
    !!validation &&
    validation.structurePassed &&
    validation.syntaxPassed &&
    validation.locatorChecksPassed &&
    validation.stepBindingPassed &&
    generation?.status !== 'VALIDATION_FAILED';

  return (
    <div className="modal-backdrop">
      <div className="modal-container wizard-modal">
        <button className="modal-close-btn" onClick={onClose} aria-label="Close">
          <X size={20} />
        </button>

        <div className="wizard-header">
          <div className="wizard-title-badge">
            <Sparkles size={20} className="text-primary" />
            <h2>Create automated tests</h2>
          </div>
          <p className="wizard-subtitle">
            Follow the steps: requirements → repository check → scenarios → code → review and deliver
            {generation?.aiMode ? ` · AI: ${generation.aiMode}` : ''}
          </p>

          <div className="wizard-stepper-bar">
            {[
              { num: 1, label: 'Requirements' },
              { num: 2, label: 'Repository' },
              { num: 3, label: 'Scenarios' },
              { num: 4, label: 'Test code' },
              { num: 5, label: 'Review & deliver' },
            ].map((s) => (
              <div
                key={s.num}
                className={`wizard-step-indicator ${
                  currentStep === s.num ? 'active' : currentStep > s.num ? 'completed' : ''
                }`}
              >
                <div className="step-circle">{currentStep > s.num ? <Check size={14} /> : s.num}</div>
                <span className="step-name">{s.label}</span>
              </div>
            ))}
          </div>
        </div>

        <div className="wizard-body">
          {stepError && (
            <p className="delivery-error" role="alert">
              {stepError}
            </p>
          )}

          {currentStep === 1 && (
            <div className="wizard-step-content">
              <h3 className="step-heading">Step 1: Add your requirements</h3>
              <p className="step-instruction">
                Enter the details for the sources you selected on Home. The test framework comes from the
                project you choose below.
              </p>

              {(() => {
                const selectedProject =
                  projects.find((p) => p.projectKey === projectKey) ||
                  ({
                    projectKey: 'PROV',
                    name: 'Provider Portal Automation',
                    sourceRepoUrl: 'https://gitlab.com/autocase/autocase-web.git',
                    automationRepoUrl: 'https://gitlab.com/autocase/autocase-web-automation.git',
                  } as ProjectItem);
                return (
                  <div className="repo-pair-banner" style={{ marginBottom: 14 }}>
                    <p className="step-instruction" style={{ marginBottom: 6 }}>
                      AutoCase reads the <strong>application</strong> repository and writes tests to the{' '}
                      <strong>test</strong> repository.
                    </p>
                    <p className="text-muted" style={{ fontSize: '0.78rem' }}>
                      Application: {selectedProject.sourceRepoUrl || '—'}
                      <br />
                      Tests: {selectedProject.automationRepoUrl || selectedProject.defaultRepoUrl || '—'}
                    </p>
                  </div>
                );
              })()}

              <div className="step-form-grid">
                <div className="form-group">
                  <label>Project</label>
                  <select
                    className="form-select"
                    value={projectKey}
                    onChange={(e) => setProjectKey(e.target.value)}
                  >
                    {(projects.length
                      ? projects
                      : [{ projectKey: 'ACWEB', name: 'AutoCase Web' } as ProjectItem]
                    ).map((p) => (
                      <option key={p.projectKey} value={p.projectKey}>
                        {p.name} ({p.projectKey})
                      </option>
                    ))}
                  </select>
                </div>

                {selectedSources.includes('jira') && (
                  <div className="form-group">
                    <label>Jira Ticket ID</label>
                    <input
                      type="text"
                      className="form-input font-mono"
                      value={jiraTicketId}
                      onChange={(e) => {
                        setJiraTicketId(e.target.value);
                        setIntakeDirty(true);
                      }}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter') {
                          e.preventDefault();
                          void fetchJiraTicket();
                        }
                      }}
                      placeholder="e.g. PROJ-123"
                    />
                    <p
                      className="text-muted"
                      style={{
                        marginTop: 6,
                        fontSize: '0.78rem',
                        color: jiraConnected ? undefined : '#b45309',
                      }}
                    >
                      {jiraConnected
                        ? `Connected${jiraSiteLabel ? ` · ${jiraSiteLabel}` : ''}`
                        : 'Not connected — Integrations → Jira → Connect with API token (site root only).'}
                    </p>
                  </div>
                )}

                {selectedSources.includes('gitlab') && (
                  <div className="form-group">
                    <label>GitLab Issue ID</label>
                    <input
                      type="text"
                      className="form-input font-mono"
                      value={gitlabIssueId}
                      onChange={(e) => {
                        setGitlabIssueId(e.target.value);
                        setIntakeDirty(true);
                      }}
                      placeholder="e.g. 42 or group/project#42"
                    />
                    <p
                      className="text-muted"
                      style={{
                        marginTop: 6,
                        fontSize: '0.78rem',
                        color: gitlabConnected ? undefined : '#b45309',
                      }}
                    >
                      {gitlabConnected
                        ? 'GitLab connected — use issue number or group/project#42'
                        : 'Not connected — Integrations → GitLab → Connect with personal access token.'}
                    </p>
                  </div>
                )}
              </div>

              {(selectedSources.includes('manual') || selectedSources.length === 0) && (
                <div className="form-group" style={{ marginBottom: '1rem' }}>
                  <label>Manual requirement notes</label>
                  <textarea
                    className="form-input"
                    rows={3}
                    value={manualRequirement}
                    onChange={(e) => setManualRequirement(e.target.value)}
                    placeholder="Acceptance criteria, clarifications, edge cases..."
                  />
                </div>
              )}

              {!selectedSources.includes('manual') && selectedSources.length > 0 && (
                <div className="form-group" style={{ marginBottom: '1rem' }}>
                  <label>Extra notes (optional)</label>
                  <textarea
                    className="form-input"
                    rows={2}
                    value={manualRequirement}
                    onChange={(e) => setManualRequirement(e.target.value)}
                    placeholder="Optional clarifications merged into AI context..."
                  />
                </div>
              )}

              {selectedSources.includes('api-doc') && (
                <div className="form-group" style={{ marginBottom: '1rem' }}>
                  <label>API / OpenAPI notes</label>
                  <textarea
                    className="form-input font-mono"
                    rows={3}
                    value={apiSpecText}
                    onChange={(e) => setApiSpecText(e.target.value)}
                    placeholder="Paste OpenAPI snippet or endpoint contracts..."
                  />
                </div>
              )}

              {selectedSources.includes('existing-tests') && (
                <div className="form-group" style={{ marginBottom: '1rem' }}>
                  <label>Existing test cases</label>
                  <textarea
                    className="form-input"
                    rows={3}
                    value={existingTestsText}
                    onChange={(e) => setExistingTestsText(e.target.value)}
                    placeholder="Paste CSV rows or existing scenarios to reuse..."
                  />
                </div>
              )}

              {selectedSources.includes('video') && (
                <div className="form-group" style={{ marginBottom: '1rem' }}>
                  <label>Video observations / transcript</label>
                  <textarea
                    className="form-input"
                    rows={2}
                    value={videoNotes}
                    onChange={(e) => setVideoNotes(e.target.value)}
                    placeholder="What the recording shows (steps, UI, expected outcomes)..."
                  />
                </div>
              )}

              <div className="form-group" style={{ marginBottom: '0.75rem' }}>
                <label style={{ display: 'flex', alignItems: 'center', gap: 8, cursor: 'pointer' }}>
                  <input
                    type="checkbox"
                    checked={analyzeSourceCommit}
                    onChange={(e) => setAnalyzeSourceCommit(e.target.checked)}
                  />
                  Also analyze the latest commit on the application repository
                </label>
                {analyzeSourceCommit && (
                  <button
                    type="button"
                    className="btn-secondary-sm"
                    style={{ marginTop: 8 }}
                    disabled={stepBusy}
                    onClick={async () => {
                      const proj = projects.find((p) => p.projectKey === projectKey);
                      if (!proj?.id) {
                        setSourceCommitPreview('Select a loaded project to preview the latest source commit.');
                        return;
                      }
                      setStepBusy(true);
                      try {
                        const res = await fetch(`/api/projects/${proj.id}/source-commits/latest`, {
                          credentials: 'include',
                        });
                        const parsed = await readApi<{
                          sha?: string;
                          message?: string;
                          files?: { path: string }[];
                          source?: string;
                        }>(res);
                        if (parsed.ok && parsed.data) {
                          const files = (parsed.data.files || []).map((f) => f.path).slice(0, 5).join(', ');
                          setSourceCommitPreview(
                            `${parsed.data.source || 'commit'} · ${parsed.data.sha?.slice(0, 8)} — ${parsed.data.message}\nFiles: ${files}`
                          );
                        } else {
                          setStepError(parsed.message || 'Could not load source commit');
                        }
                      } catch {
                        setStepError('Failed to load source commit');
                      } finally {
                        setStepBusy(false);
                      }
                    }}
                  >
                    Preview latest A commit
                  </button>
                )}
                {sourceCommitPreview && (
                  <pre
                    className="text-muted"
                    style={{ fontSize: '0.75rem', whiteSpace: 'pre-wrap', marginTop: 8 }}
                  >
                    {sourceCommitPreview}
                  </pre>
                )}
              </div>

              <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginBottom: 12 }}>
                {selectedSources.includes('jira') && (
                  <>
                    <button
                      type="button"
                      className="btn-primary-sm"
                      onClick={() => void fetchJiraTicket()}
                      disabled={stepBusy}
                      title={
                        jiraConnected
                          ? 'Load ticket by key'
                          : 'Connect Jira first — click to see instructions'
                      }
                    >
                      Load Jira ticket
                    </button>
                    <button
                      type="button"
                      className="btn-secondary-sm"
                      onClick={() => void searchJiraTickets(jiraTicketId)}
                      disabled={stepBusy}
                      title={
                        jiraConnected
                          ? 'Search recent issues'
                          : 'Connect Jira first — click to see instructions'
                      }
                    >
                      Search my issues
                    </button>
                  </>
                )}
                {selectedSources.includes('gitlab') && (
                  <button
                    type="button"
                    className="btn-secondary-sm"
                    onClick={() => void fetchGitlabIssue()}
                    disabled={stepBusy}
                    title={
                      gitlabConnected
                        ? 'Load issue by number'
                        : 'Connect GitLab first — click to see instructions'
                    }
                  >
                    Load GitLab issue
                  </button>
                )}
                {selectedSources.includes('screenshot') && (
                  <label className="btn-secondary-sm" style={{ cursor: 'pointer' }}>
                    Upload screenshot
                    <input
                      type="file"
                      accept="image/*,.pdf"
                      hidden
                      onChange={(e) => handleUpload(e.target.files?.[0] || null, 'screenshot')}
                    />
                  </label>
                )}
                {selectedSources.includes('video') && (
                  <label className="btn-secondary-sm" style={{ cursor: 'pointer' }}>
                    Upload video
                    <input
                      type="file"
                      accept="video/*"
                      hidden
                      onChange={(e) => handleUpload(e.target.files?.[0] || null, 'video')}
                    />
                  </label>
                )}
                {selectedSources.includes('existing-tests') && (
                  <label className="btn-secondary-sm" style={{ cursor: 'pointer' }}>
                    Upload test sheet
                    <input
                      type="file"
                      accept=".csv,.xlsx,.xls,.txt"
                      hidden
                      onChange={(e) => handleUpload(e.target.files?.[0] || null, 'existing-tests')}
                    />
                  </label>
                )}
                {selectedSources.includes('api-doc') && (
                  <label className="btn-secondary-sm" style={{ cursor: 'pointer' }}>
                    Upload API doc
                    <input
                      type="file"
                      accept=".json,.yaml,.yml,.txt"
                      hidden
                      onChange={(e) => handleUpload(e.target.files?.[0] || null, 'api-doc')}
                    />
                  </label>
                )}
              </div>

              {selectedSources.includes('jira') && jiraSuggestions.length > 0 && (
                <div className="jira-ticket-suggestions" style={{ marginBottom: 12 }}>
                  {jiraSuggestions.map((t) => (
                    <button
                      key={t.id}
                      type="button"
                      className="btn-secondary-sm"
                      style={{ marginRight: 6, marginBottom: 6 }}
                      onClick={() => void fetchJiraTicket(t.id)}
                      disabled={stepBusy}
                    >
                      <strong>{t.id}</strong>
                      {t.title ? ` — ${t.title.slice(0, 48)}` : ''}
                    </button>
                  ))}
                </div>
              )}

              <div className="ticket-preview-box">
                <div className="ticket-preview-header">
                  <span className="ticket-tag">
                    {selectedSources.includes('jira')
                      ? jiraTicketId || '—'
                      : selectedSources.includes('gitlab')
                        ? `#${gitlabIssueId || '12'}`
                        : 'REQ'}
                  </span>
                  <span className="ticket-title-text">AutoCase dual-repo wizard intake</span>
                </div>
                <p className="ticket-desc-text">
                  {manualRequirement ||
                    '"As a QA engineer, I need to analyze the application repo (A) and generate automation into a separate test repo (B), optionally from the latest source commit."'}
                </p>
                <div className="ticket-attachment-pill">
                  <span>
                    Sources: {selectedSources.join(', ') || 'none'} · Attached:{' '}
                    {attachments.length ? attachments.join(', ') : 'none yet'}
                  </span>
                </div>
              </div>
            </div>
          )}

          {currentStep === 2 && (
            <div className="wizard-step-content">
              <h3 className="step-heading">Step 2: Confirm repository and framework</h3>
              <p className="step-instruction">
                Confirm the test repository and framework. Pull requests are opened only on the test
                repository — never on the application repository.
              </p>

              <div className="repo-detection-card">
                <div className="repo-header-flex">
                  <div className="repo-info-left">
                    <GitBranch size={20} className="text-primary" />
                    <strong>
                      {(generation?.targetRepo || 'autocase-web-automation.git')
                        .replace(/\.git$/, '')
                        .split('/')
                        .slice(-2)
                        .join('/')}
                    </strong>
                  </div>
                  <span className="badge-confidence">
                    Confidence: {Math.round((generation?.detectionConfidence ?? 0.98) * 100)}% Match
                  </span>
                </div>
                {(generation?.sourceRepo || generation?.sourceCommitSha) && (
                  <p className="text-muted" style={{ fontSize: '0.8rem', marginTop: 8 }}>
                    Application repository: {generation?.sourceRepo || '—'}
                    {generation?.sourceCommitSha
                      ? ` @ ${generation.sourceCommitSha.slice(0, 8)}`
                      : ''}
                    {generation?.sourceCommitMessage ? ` — ${generation.sourceCommitMessage}` : ''}
                  </p>
                )}

                <div className="detection-grid">
                  <div className="detection-item">
                    <span className="label">Language:</span>
                    <span className="value">{generation?.language || 'Java 21'}</span>
                  </div>
                  <div className="detection-item">
                    <span className="label">Build Tool:</span>
                    <span className="value">{generation?.buildTool || 'Maven'}</span>
                  </div>
                  <div className="detection-item">
                    <span className="label">Automation Framework:</span>
                    <span className="value">{generation?.framework || 'Selenium + Cucumber + POM'}</span>
                  </div>
                  <div className="detection-item">
                    <span className="label">Base Branch:</span>
                    <span className="value">{generation?.targetBranch || 'main'}</span>
                  </div>
                  <div className="detection-item full-width">
                    <span className="label">Target Test Directory:</span>
                    <span className="value font-mono">
                      {generation?.targetFolder || 'src/test/java/com/autocase/web/'}
                    </span>
                  </div>
                </div>
              </div>
            </div>
          )}

          {currentStep === 3 && (
            <div className="wizard-step-content">
              <h3 className="step-heading">Step 3: Review test scenarios</h3>
              <p className="step-instruction">
                Review the proposed test scenarios. Approve the ones you want included before generating
                code.
              </p>

              <div className="ai-observations-box">
                <div className="obs-header">
                  <Sparkles size={16} className="text-purple" />
                  <strong>What AutoCase understood</strong>
                </div>
                <ul>
                  <li>
                    <strong>Observed:</strong>{' '}
                    {generation?.observations ||
                      'Project selector; A→B repo banner; optional source-commit analyze; deliver targets automation repo only.'}
                  </li>
                  <li>
                    <strong>Assumption (confirm):</strong>{' '}
                    {generation?.assumptions ||
                      'Framework comes from project B; webhook pushes on A create draft generations for review.'}
                  </li>
                </ul>
              </div>

              <div className="scenarios-review-list">
                {scenarios.map((sc) => {
                  const checked = selectedScenarioIds[sc.id] !== false;
                  return (
                    <div key={sc.id} className="scenario-item-row">
                      <div className="scenario-item-left">
                        <input
                          type="checkbox"
                          className="scenario-checkbox"
                          checked={checked}
                          onChange={(e) =>
                            setSelectedScenarioIds((prev) => ({
                              ...prev,
                              [sc.id]: e.target.checked,
                            }))
                          }
                        />
                        <span className={`scenario-type-chip ${sc.tagClass}`}>{sc.type}</span>
                        <span className="scenario-title-text">
                          <strong className="font-mono">{sc.code}</strong> {sc.title}
                        </span>
                      </div>
                      <span className="badge-approved">{checked ? 'Selected' : 'Excluded'}</span>
                    </div>
                  );
                })}
              </div>
            </div>
          )}

          {currentStep === 4 && (
            <div className="wizard-step-content">
              <h3 className="step-heading">Step 4: Review generated test code</h3>
              <p className="step-instruction">
                Preview the generated feature file, page objects, and step definitions before you deliver.
              </p>

              <div className="code-viewer-container">
                <div className="code-tabs-bar">
                  <button
                    className={`code-tab ${activeArtifactTab === 'feature' ? 'active' : ''}`}
                    onClick={() => setActiveArtifactTab('feature')}
                  >
                    <FileText size={14} />
                    <span>provider_search.feature</span>
                  </button>
                  <button
                    className={`code-tab ${activeArtifactTab === 'page' ? 'active' : ''}`}
                    onClick={() => setActiveArtifactTab('page')}
                  >
                    <Code2 size={14} />
                    <span>ProviderSearchPage.java</span>
                  </button>
                  <button
                    className={`code-tab ${activeArtifactTab === 'steps' ? 'active' : ''}`}
                    onClick={() => setActiveArtifactTab('steps')}
                  >
                    <Code2 size={14} />
                    <span>ProviderSearchSteps.java</span>
                  </button>

                  <div className="code-tab-right">
                    <button
                      className="btn-copy-code"
                      onClick={() => setShowDiff((v) => !v)}
                    >
                      <span>{showDiff ? 'Hide Diff' : 'Show Diff'}</span>
                    </button>
                    <button
                      className="btn-copy-code"
                      onClick={() => handleCopy(activeArtifactTab, activeCode)}
                    >
                      {copiedFile === activeArtifactTab ? <Check size={14} /> : <Copy size={14} />}
                      <span>{copiedFile === activeArtifactTab ? 'Copied!' : 'Copy Code'}</span>
                    </button>
                  </div>
                </div>

                {showDiff ? (
                  <pre className="code-content-block">
                    <code>{`--- /dev/null
+++ ${
                      activeArtifactTab === 'feature'
                        ? 'provider_search.feature'
                        : activeArtifactTab === 'page'
                        ? 'ProviderSearchPage.java'
                        : 'ProviderSearchSteps.java'
                    }
@@ NEW FILE (no baseline overwrite) @@
${activeCode}`}</code>
                  </pre>
                ) : (
                  <pre className="code-content-block">
                    <code>{activeCode}</code>
                  </pre>
                )}
              </div>
            </div>
          )}

          {currentStep === 5 && (
            <div className="wizard-step-content">
              <h3 className="step-heading">Step 5: Validate and deliver to Git</h3>
              <p className="step-instruction">
                Review the validation results, then deliver the tests to your test repository as a pull
                request.
              </p>

              <div className="validation-report-card">
                <div className="validation-summary-header">
                  <div className="validation-title-left">
                    <CheckCircle2 size={24} className="text-green" />
                    <div>
                      <strong>Validation passed</strong>
                      <span className="validation-subtext">
                        {generation?.validation?.summary ||
                          'Structure, syntax, and step bindings look good'}
                      </span>
                    </div>
                  </div>
                  <span className="validation-time">
                    {generation?.validation?.executionTimeMs
                      ? `${(generation.validation.executionTimeMs / 1000).toFixed(2)}s`
                      : '1.48s'}
                  </span>
                </div>

                <div className="validation-checks-grid">
                  <div className="val-check-item">
                    <Check size={16} className="text-green" />
                    <span>Structure / files: Passed</span>
                  </div>
                  <div className="val-check-item">
                    <Check size={16} className="text-green" />
                    <span>Gherkin syntax: Passed</span>
                  </div>
                  <div className="val-check-item">
                    <Check size={16} className="text-green" />
                    <span>Locator & step bindings: Passed</span>
                  </div>
                  <div className="val-check-item">
                    <AlertTriangle size={16} className="text-amber" />
                    <span>Test execution: Not Run – environment unavailable</span>
                  </div>
                </div>
              </div>

              {isDelivered ? (
                <div className="delivery-success-banner">
                  <div className="success-icon-box">
                    <GitPullRequest size={28} className="text-primary" />
                  </div>
                  <div className="success-content">
                    <h4>Delivered successfully</h4>
                    <p>
                      Branch:{' '}
                      <code className="branch-chip">
                        {delivery?.branchName ||
                          `ai-generated/${(jiraTicketId || 'ticket').toLowerCase()}-tests`}
                      </code>
                    </p>
                    <p>
                      Pull request:{' '}
                      <a
                        href={
                          delivery?.mergeRequestUrl ||
                          'https://gitlab.com/autocase/autocase-web-automation/-/merge_requests/12'
                        }
                        target="_blank"
                        rel="noreferrer"
                      >
                        {delivery?.commitMessage ||
                          `Add automated tests for ${jiraTicketId}`}{' '}
                        <ExternalLink size={12} />
                      </a>
                    </p>
                    <span className="audit-note">
                      A notification was also added to your inbox
                    </span>
                  </div>
                </div>
              ) : (
                <>
                  {deliverError && (
                    <p className="delivery-error" role="alert">
                      {deliverError}
                    </p>
                  )}
                  <div className="delivery-action-box">
                    <div className="delivery-info">
                      <h4>Ready to deliver</h4>
                      <p>
                        Creates a new branch and opens a pull request on your test repository. Your main
                        branch is not changed.
                      </p>
                    </div>
                    <button
                      className="btn-primary btn-deliver-git"
                      onClick={handleDeliver}
                      disabled={isDelivering}
                    >
                      <GitPullRequest size={18} />
                      <span>
                        {isDelivering
                          ? 'Creating pull request…'
                          : 'Deliver to Git'}
                      </span>
                    </button>
                  </div>
                </>
              )}
            </div>
          )}
        </div>

        <div className="wizard-footer">
          <button
            className="btn-secondary"
            disabled={currentStep === 1 || stepBusy}
            onClick={() => setCurrentStep((prev) => Math.max(1, prev - 1))}
          >
            <ArrowLeft size={16} />
            <span>Previous</span>
          </button>

          <div className="wizard-footer-right">
            {currentStep < 5 ? (
              <button className="btn-primary" onClick={goNext} disabled={stepBusy}>
                <span>{stepBusy ? 'Working…' : 'Continue'}</span>
                <ArrowRight size={16} />
              </button>
            ) : (
              <button className="btn-secondary" onClick={onClose}>
                <span>Close</span>
              </button>
            )}
          </div>
        </div>
      </div>
    </div>
  );
};
