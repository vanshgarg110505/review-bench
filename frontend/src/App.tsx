import { BrowserRouter, Route, Routes } from 'react-router-dom'
import { Layout } from './components/Layout'
import { EmptyState } from './components/ui'
import { Comparison } from './pages/Comparison'
import { Execution } from './pages/Execution'
import { Explorer } from './pages/Explorer'
import { HistoryPage } from './pages/History'
import { Overview } from './pages/Overview'
import { ReportPage } from './pages/Report'
import { SettingsPage } from './pages/Settings'
import { ThemeProvider } from './theme/ThemeProvider'

export function AppRoutes() {
  return (
    <Routes>
      <Route element={<Layout />}>
        <Route index element={<Overview />} />
        <Route path="compare" element={<Comparison />} />
        <Route path="reports/:runId" element={<ReportPage />} />
        <Route path="history" element={<HistoryPage />} />
        <Route path="explorer" element={<Explorer />} />
        <Route path="execute" element={<Execution />} />
        <Route path="settings" element={<SettingsPage />} />
        <Route path="*" element={<EmptyState title="Page not found" />} />
      </Route>
    </Routes>
  )
}

export default function App() {
  return (
    <ThemeProvider>
      <BrowserRouter>
        <AppRoutes />
      </BrowserRouter>
    </ThemeProvider>
  )
}
