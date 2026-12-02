export interface User {
  id: string;
  email: string;
  fullName: string;
  team: string;
  status: string;
  roles: string[];
  permissions: string[];
  lastLoginAt?: string;
  createdAt?: string;
}

export interface DashboardStats {
  totalProjects: number;
  testsGenerated: number;
  successfulRuns: number;
  pendingReviews: number;
  recentProjects: RecentProject[];
  recentActivities: RecentActivity[];
}

export interface RecentProject {
  id?: string;
  name: string;
  ticketKey: string;
  timeAgo: string;
  status: 'Completed' | 'In Review' | 'Code Generated' | 'Analyzing';
  framework: string;
}

export interface RecentActivity {
  title: string;
  ticketKey: string;
  timeAgo: string;
  iconType: 'git' | 'code' | 'scenarios' | 'start' | 'alert';
  status: string;
}

export interface AppNotification {
  id: string;
  title: string;
  message: string;
  type: 'INFO' | 'SUCCESS' | 'WARNING' | 'ERROR';
  isRead: boolean;
  link?: string;
  createdAt: string;
}

export interface ProjectItem {
  id: string;
  name: string;
  projectKey: string;
  description?: string;
  /** Automation repo B (legacy alias) */
  defaultRepoUrl?: string;
  defaultBranch?: string;
  /** Application under test (repo A) */
  sourceRepoUrl?: string;
  sourceBranch?: string;
  /** Where tests / MRs go (repo B) */
  automationRepoUrl?: string;
  /** Folder in the test repo for generated files */
  automationFolder?: string;
  automationGitlabProjectId?: string;
  sourceGitlabProjectId?: string;
  framework?: string;
  ownerEmail?: string;
  createdAt?: string;
}

/** Blueprint metric definitions — validation ≠ execution */
export interface UserAnalytics {
  scenariosGenerated: number;
  codeFilesGenerated: number;
  validationPassed: number;
  validationFailed: number;
  executionPassed: number;
  executionFailed: number;
  executionSkipped: number;
  executionNotRun: number;
  pendingReviews: number;
  projects: number;
  mergeRequestsDelivered: number;
  estimatedMinutesSaved: number;
}

export interface GenerationScenario {
  id: string;
  code: string;
  title: string;
  scenarioType: string;
  description?: string;
  status: string;
  orderIndex: number;
}

export interface GenerationArtifact {
  id: string;
  filePath: string;
  fileType: string;
  language?: string;
  content?: string;
}

export interface GenerationDetail {
  id: string;
  status: string;
  title: string;
  jiraTicketId: string;
  instructionType?: string;
  projectKey?: string;
  projectName?: string;
  targetRepo?: string;
  targetBranch?: string;
  targetFolder?: string;
  sourceRepo?: string;
  sourceCommitSha?: string;
  sourceCommitMessage?: string;
  triggerType?: string;
  framework?: string;
  requirementSummary?: string;
  observations?: string;
  assumptions?: string;
  detectionConfidence?: number;
  language?: string;
  buildTool?: string;
  aiMode?: string;
  scenarios?: GenerationScenario[];
  artifacts?: GenerationArtifact[];
  validation?: {
    status: string;
    structurePassed: boolean;
    syntaxPassed: boolean;
    locatorChecksPassed: boolean;
    stepBindingPassed: boolean;
    executionStatus: string;
    summary?: string;
    executionTimeMs?: number;
  };
  delivery?: {
    status: string;
    branchName: string;
    commitSha?: string;
    commitMessage?: string;
    mergeRequestUrl?: string;
  };
}
