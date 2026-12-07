import { Link } from 'react-router-dom'
import { api } from '../api/client'
import { pct } from '../api/format'
import { Card, EmptyState, ErrorState, Loading, Stat, SyntheticBanner } from '../components/ui'
import { useAsync } from '../components/useAsync'

export function Overview() {
  const { data, error, loading, reload } = useAsync(() => api.overview(), [])

  if (loading) return <Loading what="overview" />
  if (error) return <ErrorState error={error} onRetry={reload} />
  if (!data) return null

  return (
    <>
      <h1 className="text-xl font-semibold">Overview</h1>
      {data.includesSynthetic && <SyntheticBanner />}
      <dl className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <Stat label="Benchmark runs" value={String(data.totalRuns)} hint={`${data.completedRuns} completed`} />
        <Stat label="Providers evaluated" value={String(data.providersEvaluated)} />
        <Stat label="Dataset size" value={String(data.datasetCases)} hint={`${data.cleanCases} clean cases`} />
        <Stat label="Provider failure rate" value={pct(data.providerFailureRate)} />
        <Stat label="Avg precision" value={pct(data.averagePrecision)} hint="Mean across provider results" />
        <Stat label="Avg recall" value={pct(data.averageRecall)} />
        <Stat label="Avg F1" value={pct(data.averageF1)} />
      </dl>
      {data.completedRuns === 0 ? (
        <EmptyState title="No benchmark runs yet">
          Start one from the <Link className="text-indigo-600 underline dark:text-indigo-400" to="/execute">Execution center</Link>.
        </EmptyState>
      ) : (
        <Card>
          <p className="text-sm">
            Latest completed run:{' '}
            <Link className="text-indigo-600 underline dark:text-indigo-400" to={`/compare?run=${data.latestRunId}`}>
              #{data.latestRunId}
            </Link>
          </p>
        </Card>
      )}
    </>
  )
}
