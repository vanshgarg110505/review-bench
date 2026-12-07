import { useState } from 'react'
import { api } from '../api/client'
import { label } from '../api/format'
import { Badge, Card, EmptyState, ErrorState, Loading } from '../components/ui'
import { useAsync } from '../components/useAsync'

const LANGUAGES = ['java', 'python', 'javascript', 'typescript', 'go']
const SEVERITIES = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW']
const CATEGORIES = [
  'NULL_POINTER', 'SQL_INJECTION', 'BROKEN_AUTHORIZATION', 'INSECURE_INPUT_VALIDATION', 'RESOURCE_LEAK',
  'RACE_CONDITION', 'EXCEPTION_HANDLING', 'PERFORMANCE', 'MEMORY_LEAK', 'BUSINESS_LOGIC', 'EDGE_CASE',
  'SENSITIVE_LOGGING', 'INSECURE_DESERIALIZATION',
]

function Select({ name, value, onChange, options }: { name: string; value: string; onChange: (v: string) => void; options: string[] }) {
  return (
    <label className="text-sm">
      <span className="mr-1 text-slate-500">{name}</span>
      <select
        value={value}
        onChange={(e) => onChange(e.target.value)}
        className="rounded border border-slate-300 bg-white px-2 py-1 dark:border-slate-700 dark:bg-slate-900"
      >
        <option value="">All</option>
        {options.map((o) => (
          <option key={o} value={o}>{label(o)}</option>
        ))}
      </select>
    </label>
  )
}

export function Explorer() {
  const [language, setLanguage] = useState('')
  const [category, setCategory] = useState('')
  const [severity, setSeverity] = useState('')
  const [kind, setKind] = useState('')
  const [page, setPage] = useState(0)
  const [openId, setOpenId] = useState<string | null>(null)

  const datasets = useAsync(() => api.datasets(), [])
  const datasetId = datasets.data?.[0]?.id

  const list = useAsync(
    () =>
      datasetId == null
        ? Promise.resolve(null)
        : api.cases(datasetId, { language, category, severity, clean: kind === '' ? undefined : kind === 'clean', page, size: 10 }),
    [datasetId, language, category, severity, kind, page],
  )
  const detail = useAsync(
    () => (datasetId == null || !openId ? Promise.resolve(null) : api.caseDetail(datasetId, openId)),
    [datasetId, openId],
  )

  const reset = (setter: (v: string) => void) => (v: string) => {
    setter(v)
    setPage(0)
  }

  if (datasets.loading) return <Loading what="dataset" />
  if (datasets.error) return <ErrorState error={datasets.error} onRetry={datasets.reload} />

  return (
    <>
      <h1 className="text-xl font-semibold">Benchmark explorer</h1>
      <Card>
        <div className="flex flex-wrap gap-3">
          <Select name="Language" value={language} onChange={reset(setLanguage)} options={LANGUAGES} />
          <Select name="Category" value={category} onChange={reset(setCategory)} options={CATEGORIES} />
          <Select name="Severity" value={severity} onChange={reset(setSeverity)} options={SEVERITIES} />
          <label className="text-sm">
            <span className="mr-1 text-slate-500">Type</span>
            <select
              value={kind}
              onChange={(e) => reset(setKind)(e.target.value)}
              className="rounded border border-slate-300 bg-white px-2 py-1 dark:border-slate-700 dark:bg-slate-900"
            >
              <option value="">All</option>
              <option value="buggy">Buggy</option>
              <option value="clean">Clean</option>
            </select>
          </label>
        </div>
      </Card>

      {list.loading && <Loading what="cases" />}
      {list.error && <ErrorState error={list.error} onRetry={list.reload} />}
      {list.data && list.data.items.length === 0 && <EmptyState title="No cases match these filters" />}
      {list.data && list.data.items.length > 0 && (
        <Card title={`${list.data.totalItems} cases`}>
          <ul className="divide-y divide-slate-100 dark:divide-slate-800">
            {list.data.items.map((c) => (
              <li key={c.id}>
                <button
                  onClick={() => setOpenId(c.id === openId ? null : c.id)}
                  aria-expanded={c.id === openId}
                  className="flex w-full flex-wrap items-center gap-2 py-2 text-left hover:bg-slate-50 dark:hover:bg-slate-800/50"
                >
                  <span className="font-mono text-sm">{c.id}</span>
                  <Badge>{c.language}</Badge>
                  {c.clean ? <Badge>clean</Badge> : <Badge tone={c.severity}>{c.severity.toLowerCase()}</Badge>}
                  <span className="text-sm text-slate-500">{label(c.category)}</span>
                  <span className="w-full text-sm md:w-auto md:flex-1">{c.description}</span>
                </button>
                {openId === c.id && (
                  <div className="space-y-3 pb-4">
                    {detail.loading && <Loading what="case" />}
                    {detail.error && <ErrorState error={detail.error} onRetry={detail.reload} />}
                    {detail.data && (
                      <>
                        <p className="text-xs text-slate-500">
                          {detail.data.filePath} · {detail.data.verifiedBy ?? 'unverified'}
                        </p>
                        <pre className="max-h-96 overflow-auto rounded bg-slate-100 p-3 font-mono text-xs dark:bg-slate-950">
                          {detail.data.modifiedCode}
                        </pre>
                        <details>
                          <summary className="cursor-pointer text-sm">Git diff</summary>
                          <pre className="mt-2 max-h-72 overflow-auto rounded bg-slate-100 p-3 font-mono text-xs dark:bg-slate-950">
                            {detail.data.gitDiff}
                          </pre>
                        </details>
                        <div>
                          <h3 className="text-sm font-semibold">Expected findings</h3>
                          {detail.data.expectedFindings.length === 0 ? (
                            <p className="text-sm text-slate-500">None — this is a clean case; any reported finding counts against the provider.</p>
                          ) : (
                            <ul className="mt-1 space-y-2 text-sm">
                              {detail.data.expectedFindings.map((f, i) => (
                                <li key={i} className="rounded border border-slate-200 p-2 dark:border-slate-800">
                                  <Badge tone={f.severity}>{f.severity.toLowerCase()}</Badge>{' '}
                                  <span className="font-mono text-xs">lines {f.lineStart}–{f.lineEnd}</span>
                                  <p className="mt-1">{f.message}</p>
                                  {f.remediation && <p className="mt-1 text-slate-500">Fix: {f.remediation}</p>}
                                </li>
                              ))}
                            </ul>
                          )}
                        </div>
                      </>
                    )}
                  </div>
                )}
              </li>
            ))}
          </ul>
          <div className="mt-3 flex items-center justify-between text-sm">
            <button
              disabled={page === 0}
              onClick={() => setPage((p) => p - 1)}
              className="rounded border border-slate-300 px-3 py-1 disabled:opacity-40 dark:border-slate-700"
            >
              Previous
            </button>
            <span>
              Page {list.data.page + 1} of {Math.max(1, list.data.totalPages)}
            </span>
            <button
              disabled={page + 1 >= list.data.totalPages}
              onClick={() => setPage((p) => p + 1)}
              className="rounded border border-slate-300 px-3 py-1 disabled:opacity-40 dark:border-slate-700"
            >
              Next
            </button>
          </div>
        </Card>
      )}
    </>
  )
}
