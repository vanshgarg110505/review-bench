export interface Page<T> {
  items: T[]
  page: number
  size: number
  totalItems: number
  totalPages: number
}

export interface Provider {
  key: string
  displayName: string
  kind: string
  synthetic: boolean
  version: string
}

export interface Dataset {
  id: number
  name: string
  version: string
  contentHash: string
  caseCount: number
  cleanCount: number
}

export interface CaseSummary {
  id: string
  language: string
  category: string
  severity: string
  clean: boolean
  description: string
  filePath: string
  expectedFindingCount: number
}

export interface ExpectedFinding {
  lineStart: number
  lineEnd: number
  category: string
  severity: string
  message: string
  rootCause: string | null
  remediation: string | null
}

export interface CaseDetail extends Omit<CaseSummary, 'expectedFindingCount'> {
  originalCode: string
  modifiedCode: string
  gitDiff: string
  explanation: string | null
  remediation: string | null
  verifiedBy: string | null
  verifiedAt: string | null
  expectedFindings: ExpectedFinding[]
}

export interface Run {
  id: number
  status: 'PENDING' | 'RUNNING' | 'COMPLETED' | 'FAILED'
  createdAt: string
  startedAt: string | null
  finishedAt: string | null
  datasetName: string
  datasetVersion: string
  datasetHash: string
  appVersion: string
  configHash: string
  configuration: Record<string, unknown> | null
  totalExecutions: number
  completedExecutions: number
  errorMessage: string | null
  warnings: string[]
  synthetic: boolean
}

export interface Metrics {
  provider: string
  synthetic: boolean
  scope: string
  scopeValue: string
  tp: number
  fp: number
  fn: number
  cleanCases: number
  cleanCasesFlagged: number
  totalExecutions: number
  failedExecutions: number
  skippedExecutions: number
  precision: number | null
  recall: number | null
  f1: number | null
  falsePositiveRate: number | null
  severityWeightedRecall: number | null
  criticalDetectionRate: number | null
  duplicateRate: number | null
  averageLatencyMs: number | null
  failureRate: number | null
  costPerReview: number | null
  costPerTruePositive: number | null
  actionabilityHeuristic?: number | null
  actionabilityTruePositives?: number | null
}

export interface Comparison {
  runId: number
  containsSyntheticProviders: boolean
  note: string | null
  leaderboard: Metrics[]
}

export interface Overview {
  totalRuns: number
  completedRuns: number
  providersEvaluated: number
  datasetCases: number
  cleanCases: number
  averagePrecision: number | null
  averageRecall: number | null
  averageF1: number | null
  providerFailureRate: number | null
  includesSynthetic: boolean
  latestRunId: number | null
}

export interface RunRequest {
  providers: string[]
  categories?: string[]
  languages?: string[]
  repeats?: number
  timeoutSeconds?: number
}

export interface ProviderSetting {
  key: string
  displayName: string
  kind: string
  synthetic: boolean
  enabled: boolean
  usesCredential: boolean
  hasStoredCredential: boolean
  credentialFromEnvironment: boolean
  configured: boolean | null
  configVersion: number
  updatedAt: string | null
}

export interface Settings {
  credentialStorageEnabled: boolean
  limits: { maxParallelism: number; defaultTimeoutSeconds: number; maxTimeoutSeconds: number; rateLimitPerMinute: number }
  providers: ProviderSetting[]
}

export interface ProviderUpdate {
  enabled?: boolean
  credential?: string
  clearCredential?: boolean
}

export interface HistoryPoint {
  runId: number
  runAt: string
  provider: string
  synthetic: boolean
  datasetHash: string
  configHash: string
  precision: number | null
  recall: number | null
  f1: number | null
  falsePositiveRate: number | null
  failureRate: number | null
  averageLatencyMs: number | null
  failedExecutions: number
  totalExecutions: number
}

export interface History {
  points: HistoryPoint[]
  mixedDatasets: boolean
  warnings: string[]
}

export interface ProviderDelta {
  provider: string
  synthetic: boolean
  inBase: boolean
  inOther: boolean
  precision: number | null
  recall: number | null
  f1: number | null
  falsePositiveRate: number | null
  failureRate: number | null
  precisionDelta: number | null
  recallDelta: number | null
  f1Delta: number | null
  falsePositiveRateDelta: number | null
  failureRateDelta: number | null
}

export interface Diff {
  baseRunId: number
  otherRunId: number
  comparable: boolean
  warnings: string[]
  providers: ProviderDelta[]
}

export interface RepeatStats {
  n: number
  mean: number | null
  stdDev: number | null
  min: number | null
  max: number | null
}

export interface Variance {
  provider: string
  synthetic: boolean
  repeats: number
  note: string | null
  precision: RepeatStats
  recall: RepeatStats
  f1: RepeatStats
  falsePositiveRate: RepeatStats
  failureRate: RepeatStats
  averageLatencyMs: RepeatStats
}

export interface ReportFinding {
  filePath: string
  lineStart: number
  lineEnd: number
  category: string
  severity: string
  message: string
  suggestion: string | null
  outcome: string
  matchScore: number | null
}

export interface Report {
  formatVersion: string
  containsSyntheticProviders: boolean
  notes: string[]
  run: {
    id: number
    status: string
    createdAt: string
    startedAt: string | null
    finishedAt: string | null
    appVersion: string
    configHash: string
    configuration: Record<string, unknown> | null
    warnings: string[]
  }
  dataset: { name: string; version: string; contentHash: string; caseCount: number }
  providers: { key: string; kind: string; synthetic: boolean; version: string | null }[]
  metrics: Metrics[]
  executions: {
    caseId: string
    provider: string
    repeat: number
    status: string
    latencyMs: number
    error: string | null
    findings: ReportFinding[]
  }[]
  falsePositives: { caseId: string; provider: string; repeat: number; finding: ReportFinding }[]
  falseNegatives: {
    caseId: string
    provider: string
    repeat: number
    reason: string
    lineStart: number
    lineEnd: number
    category: string
    severity: string
    message: string
  }[]
  errors: { caseId: string; provider: string; repeat: number; status: string; message: string | null }[]
}

export interface HumanRating {
  reviewer: string
  specificity: number
  location: number
  explanation: number
  remediation: number
  notes: string | null
}

export interface QueueItem {
  findingId: number
  caseId: string
  provider: string
  repeat: number
  outcome: string
  filePath: string
  lineStart: number
  lineEnd: number
  category: string
  severity: string
  message: string
  suggestion: string | null
  ratings: HumanRating[]
}

export interface RatingSummary {
  provider: string
  synthetic: boolean
  findingsRated: number
  ratings: number
  reviewers: number
  findingsWithMultipleReviewers: number
  specificity: number | null
  location: number | null
  explanation: number | null
  remediation: number | null
  overall: number | null
}

export interface RatingRunSummary {
  runId: number
  note: string
  providers: RatingSummary[]
}

export interface RotationResult {
  currentKeyId: string
  total: number
  rotated: number
  alreadyCurrent: number
}
