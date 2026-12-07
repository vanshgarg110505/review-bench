import { NavLink, Outlet } from 'react-router-dom'
import { useTheme } from '../theme/ThemeProvider'

const links = [
  { to: '/', label: 'Overview', end: true },
  { to: '/compare', label: 'Provider comparison' },
  { to: '/history', label: 'History' },
  { to: '/explorer', label: 'Benchmark explorer' },
  { to: '/execute', label: 'Execution center' },
  { to: '/settings', label: 'Settings' },
]

export function Layout() {
  const { theme, toggle } = useTheme()
  return (
    <div className="min-h-screen">
      <header className="border-b border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
        <div className="mx-auto flex max-w-7xl flex-wrap items-center gap-4 px-4 py-3">
          <span className="font-mono text-base font-bold tracking-tight">ReviewBench</span>
          <nav aria-label="Main" className="flex flex-1 flex-wrap gap-1 text-sm">
            {links.map((l) => (
              <NavLink
                key={l.to}
                to={l.to}
                end={l.end}
                className={({ isActive }) =>
                  `rounded px-3 py-1.5 ${isActive ? 'bg-indigo-600 text-white' : 'text-slate-600 hover:bg-slate-100 dark:text-slate-300 dark:hover:bg-slate-800'}`
                }
              >
                {l.label}
              </NavLink>
            ))}
          </nav>
          <button
            onClick={toggle}
            aria-label={`Switch to ${theme === 'dark' ? 'light' : 'dark'} theme`}
            className="rounded border border-slate-300 px-3 py-1.5 text-sm dark:border-slate-700"
          >
            {theme === 'dark' ? 'Light' : 'Dark'}
          </button>
        </div>
      </header>
      <main className="mx-auto max-w-7xl space-y-4 px-4 py-6">
        <Outlet />
      </main>
    </div>
  )
}
