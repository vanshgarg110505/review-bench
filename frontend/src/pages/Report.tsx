import { useMemo, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { api, ApiError } from '../api/client'
import { label, ms, pct, usd } from '../api/format'
import type { RepeatStats, Report, ReportFinding, Variance } from '../api/types'
import { Badge, Card, EmptyState, ErrorState, Loading, SyntheticBanner } from '../components/ui'
import { HumanRatings } from '../components/HumanRatings'
import { useAsync } from '../components/useAsync'

const fmtStat = (s: RepeatStats, asPct = true) => {
  if (s.n === 0 || s.mean == null) return '—'
  const f = (v: number) => (asPct ? `${(v * 100).toFixed(1)}%` : `${Math.round(v)} ms`)
  if (s.stdDev == null) return `${f(s.mean)} (1 run, no spread)`
  return `${f(s.mean)} ± ${asPct ? (s.stdDev * 100).toFixed(1) : Math.round(s.stdDev)}${asPct ? ' pp' : ' ms'} (n=${s.n})`
}

function Section({ title, count, children }: { title: string; count?: number; children: React.ReactNode }) {
  return (
    <Card title={count == null ? title : `${title} (${count})`}>
      {children}
    </Card>
  )
}

function Location({ f }: { f: { lineStart: number; lineEnd: number } }) {
  return <span className="font-mono text-xs">{f.lineStart === f.lineEnd ? `L${f.lineStart}` : `L${f.lineStart}–${f.lineEnd}`}</span>
}

function FindingList({ rows, empty }: { rows: { key: string; caseId: string; repeat: number; finding: ReportFinding }[]; empty: string }) {
  if (rows.length === 0) return <p className="text-sm text-slate-500">{empty}</p>
  return (
    <ul className="divide-y divide-slate-100 text-sm dark:divide-slate-800">
      {rows.slice(0, 200).map((r) => (
        <li key={r.key} className="space-y-1 py-2">
          <div className="flex flex-wrap items-center gap-2">
            <span className="font-mono">{r.caseId}</span>
            <Location f={r.finding} />
            <Badge tone={r.finding.severity}>{r.finding.severity.toLowerCase()}</Badge>
            <span className="text-slate-500">{label(r.finding.category)}</span>
            {r.repeat > 0 && <span className="text-xs text-slate-500">repeat {r.repeat}</span>}
          </div>
          <p>{r.finding.message}</p>
          {r.finding.suggestion && <p className="text-slate-500">Suggested: {r.finding.suggestion}</p>}
        </li>
      ))}
      {rows.length > 200 && <li className="py-2 text-xs text-slate-500">Showing first 200 of {rows.length}. Download the CSV for all rows.</li>}
    </ul>
  )
}

function ReportBody({ report, variance }: { report: Report; variance: Variance[] }) {
  const providers = report.providers.map((p) => p.key)
  const [provider, setProvider] = useState(providers[0] ?? '')

  const overall = report.metrics.filter((m) => m.scope === 'OVERALL')
  const breakdown = report.metrics.filter((m) => m.provider === provider && (m.scope === 'CATEGORY' || m.scope === 'LANGUAGE'))
  const mine = useMemo(() => {
    const detected = report.executions
      .filter((e) => e.provider === provider)
      .flatMap((e) => e.findings.filter((f) => f.outcome === 'TRUE_POSITIVE').map((f, i) => ({ key: `${e.caseId}-${e.repeat}-${i}`, caseId: e.caseId, repeat: e.repeat, finding: f })))
    const falsePositives = report.falsePositives
      .filter((r) => r.provider === provider)
      .map((r, i) => ({ key: `${r.caseId}-${r.repeat}-${i}`, caseId: r.caseId, repeat: r.repeat, finding: r.finding }))
    const missed = report.falseNegatives.filter((r) => r.provider === provider)
    const errors = report.errors.filter((r) => r.provider === provider)
    const execs = report.executions.filter((e) => e.provider === provider)
    return { detected, falsePositives, missed, errors, execs }
  }, [report, provider])

  const total = mine.execs.reduce((a, e) => a + e.latencyMs, 0)
  const cfg = report.run.configuration as Record<string, unknown> | null

  return (
    <>
      {report.containsSyntheticProviders && <SyntheticBanner note={report.notes[0]} />}

      <Card title="Benchmark configuration">
        <dl className="grid grid-cols-1 gap-3 text-sm md:grid-cols-3">
          <div><dt className="text-slate-500">Run</dt><dd>#{report.run.id} · {report.run.status.toLowerCase()}</dd></div>
          <div><dt className="text-slate-500">Started / finished</dt><dd>{report.run.startedAt ? new Date(report.run.startedAt).toLocaleString() : '—'} / {report.run.finishedAt ? new Date(report.run.finishedAt).toLocaleString() : '—'}</dd></div>
          <div><dt className="text-slate-500">App version</dt><dd>{report.run.appVersion}</dd></div>
          <div><dt className="text-slate-500">Dataset</dt><dd>{report.dataset.name} {report.dataset.version} ({report.dataset.caseCount} cases)</dd></div>
          <div className="md:col-span-2"><dt className="text-slate-500">Dataset content hash</dt><dd className="break-all font-mono text-xs">{report.dataset.contentHash}</dd></div>
          <div className="md:col-span-3"><dt className="text-slate-500">Configuration hash</dt><dd className="break-all font-mono text-xs">{report.run.configHash}</dd></div>
        </dl>
        {cfg && (
          <details className="mt-3 text-sm">
            <summary className="cursor-pointer">Execution configuration (reproduces this run with the dataset hash)</summary>
            <pre className="mt-2 max-h-64 overflow-auto rounded bg-slate-100 p-3 font-mono text-xs dark:bg-slate-950">{JSON.stringify(cfg, null, 2)}</pre>
          </details>
        )}
        {report.run.warnings.length > 0 && (
          <ul className="mt-3 list-disc pl-5 text-sm text-amber-800 dark:text-amber-300">
            {report.run.warnings.map((w) => <li key={w}>{w}</li>)}
          </ul>
        )}
      </Card>

      <Card title="Providers and versions">
        <ul className="space-y-1 text-sm">
          {report.providers.map((p) => (
            <li key={p.key}>
              <span className="font-mono">{p.key}</span> {p.synthetic && <Badge>synthetic</Badge>}{' '}
              <span className="text-slate-500">{p.kind.toLowerCase().replace('_', ' ')} · {p.version ?? 'version not recorded'}</span>
            </li>
          ))}
        </ul>
      </Card>

      <Card title="Evaluation methodology">
        <p className="text-sm">
          Findings are matched one-to-one to verified ground truth by file, line proximity (within 5 lines), category, description and severity.
          Precision = TP/(TP+FP), recall = TP/(TP+FN). The false-positive rate is case-level: the share of clean cases where the provider reported anything.
          Failed or timed-out calls count as misses. “—” means undefined, never zero. Actionability is an automated heuristic, not a human judgement.
        </p>
        <p className="mt-2 text-sm">
          Full definitions and limitations: <code>docs/BENCHMARK_METHODOLOGY.md</code>. Download:{' '}
          <a className="text-indigo-600 underline dark:text-indigo-400" href={`/api/v1/reports/${report.run.id}?download=true`}>JSON</a>,{' '}
          <a className="text-indigo-600 underline dark:text-indigo-400" href={`/api/v1/reports/${report.run.id}/findings.csv`}>findings CSV</a>,{' '}
          <a className="text-indigo-600 underline dark:text-indigo-400" href={`/api/v1/reports/${report.run.id}/metrics.csv`}>metrics CSV</a>.
        </p>
      </Card>

      <Card title="Overall metrics">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <caption className="sr-only">Overall metrics per provider</caption>
            <thead>
              <tr className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
                <th scope="col" className="py-2 pr-3">Provider</th><th scope="col" className="pr-3">TP / FP / FN</th>
                <th scope="col" className="pr-3">Precision</th><th scope="col" className="pr-3">Recall</th><th scope="col" className="pr-3">F1</th>
                <th scope="col" className="pr-3">FP rate</th><th scope="col" className="pr-3">Duplicate rate</th>
                <th scope="col" className="pr-3">Latency</th><th scope="col" className="pr-3">Failures</th><th scope="col" className="pr-3">Cost / review</th>
                <th scope="col">Actionability (heuristic)</th>
              </tr>
            </thead>
            <tbody>
              {overall.map((m) => (
                <tr key={m.provider} className="border-b border-slate-100 tabular-nums dark:border-slate-800/60">
                  <td className="py-2 pr-3 font-mono">{m.provider}</td>
                  <td className="pr-3">{m.tp} / {m.fp} / {m.fn}</td>
                  <td className="pr-3">{pct(m.precision)}</td><td className="pr-3">{pct(m.recall)}</td><td className="pr-3">{pct(m.f1)}</td>
                  <td className="pr-3">{pct(m.falsePositiveRate)} <span className="text-xs text-slate-500">({m.cleanCasesFlagged}/{m.cleanCases})</span></td>
                  <td className="pr-3">{pct(m.duplicateRate)}</td><td className="pr-3">{ms(m.averageLatencyMs)}</td>
                  <td className="pr-3">{pct(m.failureRate)}</td><td className="pr-3">{usd(m.costPerReview)}</td>
                  <td>{pct(m.actionabilityHeuristic)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Card>

      {variance.length > 0 && (
        <Card title="Variance across repeats">
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <caption className="sr-only">Mean and sample standard deviation across repeats</caption>
              <thead>
                <tr className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
                  <th scope="col" className="py-2 pr-3">Provider</th><th scope="col" className="pr-3">Repeats</th>
                  <th scope="col" className="pr-3">Precision</th><th scope="col" className="pr-3">Recall</th><th scope="col" className="pr-3">F1</th>
                  <th scope="col">Latency</th>
                </tr>
              </thead>
              <tbody>
                {variance.map((v) => (
                  <tr key={v.provider} className="border-b border-slate-100 tabular-nums dark:border-slate-800/60">
                    <td className="py-2 pr-3 font-mono">{v.provider}</td><td className="pr-3">{v.repeats}</td>
                    <td className="pr-3">{fmtStat(v.precision)}</td><td className="pr-3">{fmtStat(v.recall)}</td>
                    <td className="pr-3">{fmtStat(v.f1)}</td><td>{fmtStat(v.averageLatencyMs, false)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {variance.some((v) => v.note) && <p className="mt-2 text-xs text-slate-500">{variance.find((v) => v.note)?.note}</p>}
          <p className="mt-1 text-xs text-slate-500">± is the sample standard deviation of per-repeat scores in percentage points. It describes repeat-to-repeat noise only, not uncertainty from the small dataset.</p>
        </Card>
      )}

      <div className="flex flex-wrap items-center gap-2">
        <label className="text-sm">
          <span className="mr-2">Provider detail</span>
          <select value={provider} onChange={(e) => setProvider(e.target.value)} className="rounded border border-slate-300 bg-white px-2 py-1 dark:border-slate-700 dark:bg-slate-900">
            {providers.map((p) => <option key={p} value={p}>{p}</option>)}
          </select>
        </label>
        <span className="text-sm text-slate-500">Execution time: {ms(total)} total over {mine.execs.length} executions</span>
      </div>

      <Section title="Metric breakdown by category and language" count={breakdown.length}>
        {breakdown.length === 0 ? <p className="text-sm text-slate-500">No breakdown rows.</p> : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <caption className="sr-only">Metrics by category and language for {provider}</caption>
              <thead>
                <tr className="border-b border-slate-200 text-xs uppercase text-slate-500 dark:border-slate-800">
                  <th scope="col" className="py-2 pr-3">Scope</th><th scope="col" className="pr-3">TP / FP / FN</th>
                  <th scope="col" className="pr-3">Precision</th><th scope="col" className="pr-3">Recall</th><th scope="col">F1</th>
                </tr>
              </thead>
              <tbody>
                {breakdown.map((m) => (
                  <tr key={`${m.scope}-${m.scopeValue}`} className="border-b border-slate-100 tabular-nums dark:border-slate-800/60">
                    <td className="py-2 pr-3">{m.scope.toLowerCase()}: {label(m.scopeValue)}</td>
                    <td className="pr-3">{m.tp} / {m.fp} / {m.fn}</td><td className="pr-3">{pct(m.precision)}</td>
                    <td className="pr-3">{pct(m.recall)}</td><td>{pct(m.f1)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Section>

      <Section title="Detected issues" count={mine.detected.length}>
        <FindingList rows={mine.detected} empty="This provider detected none of the verified issues." />
      </Section>

      <Section title="Missed issues" count={mine.missed.length}>
        {mine.missed.length === 0 ? <p className="text-sm text-slate-500">Nothing missed.</p> : (
          <ul className="divide-y divide-slate-100 text-sm dark:divide-slate-800">
            {mine.missed.slice(0, 200).map((m, i) => (
              <li key={`${m.caseId}-${m.repeat}-${i}`} className="space-y-1 py-2">
                <div className="flex flex-wrap items-center gap-2">
                  <span className="font-mono">{m.caseId}</span><Location f={m} />
                  <Badge tone={m.severity}>{m.severity.toLowerCase()}</Badge>
                  <span className="text-slate-500">{label(m.category)}</span>
                  {m.reason !== 'NOT_DETECTED' && <Badge>{label(m.reason)}</Badge>}
                </div>
                <p>{m.message}</p>
              </li>
            ))}
          </ul>
        )}
      </Section>

      <Section title="False positives" count={mine.falsePositives.length}>
        <FindingList rows={mine.falsePositives} empty="No false positives." />
      </Section>

      <HumanRatings runId={report.run.id} providers={providers} />

      <Section title="Execution errors" count={mine.errors.length}>
        {mine.errors.length === 0 ? <p className="text-sm text-slate-500">No failed, timed-out or malformed executions.</p> : (
          <ul className="space-y-1 text-sm">
            {mine.errors.slice(0, 200).map((e, i) => (
              <li key={`${e.caseId}-${e.repeat}-${i}`}>
                <span className="font-mono">{e.caseId}</span> <Badge>{e.status.toLowerCase()}</Badge>{' '}
                <span className="text-slate-500">{e.message ?? 'no message'}</span>
              </li>
            ))}
          </ul>
        )}
      </Section>
    </>
  )
}

export function ReportPage() {
  const { runId } = useParams()
  const id = Number(runId)
  const valid = Number.isInteger(id) && id > 0
  const report = useAsync(() => (valid ? api.report(id) : Promise.resolve(null)), [id, valid])
  const variance = useAsync(() => (valid ? api.variance(id) : Promise.resolve([])), [id, valid])

  const header = (
    <div className="flex flex-wrap items-center justify-between gap-2">
      <h1 className="text-xl font-semibold">Detailed report{valid ? ` · run #${id}` : ''}</h1>
      <Link className="text-sm text-indigo-600 underline dark:text-indigo-400" to={valid ? `/compare?run=${id}` : '/compare'}>Back to comparison</Link>
    </div>
  )

  if (!valid) return <>{header}<EmptyState title="Invalid run id" /></>
  if (report.loading) return <>{header}<Loading what="report" /></>
  if (report.error) {
    const notFound = report.error instanceof ApiError && (report.error.status === 404 || report.error.status === 409)
    return (
      <>
        {header}
        {notFound ? <EmptyState title="No report for this run">{report.error.message}</EmptyState> : <ErrorState error={report.error} onRetry={report.reload} />}
      </>
    )
  }
  if (!report.data) return null
  return <>{header}<ReportBody report={report.data} variance={variance.data ?? []} /></>
}
