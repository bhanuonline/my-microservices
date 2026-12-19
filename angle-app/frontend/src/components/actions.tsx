import { createContext, CSSProperties, ReactNode, useCallback, useContext, useEffect, useRef, useState } from 'react'

/**
 * Buttons that call the API — shared by every page.
 *
 * <ActionProvider onDone={reload}> wraps the page. Any <ActionButton run={warmCache}>
 * inside it: disables itself while running, shows the result in a toast, then
 * calls onDone so the page re-fetches /api/dashboard/summary — the same
 * "refresh the card after the click" behaviour the HTMX version had.
 */

type Toast = { id: number; text: string; error: boolean }
type Run = (fn: () => Promise<string>) => Promise<void>

const ActionContext = createContext<Run>(async () => {})

function errorText(e: any): string {
  const data = e?.response?.data
  return (typeof data === 'object' && (data?.error || data?.message)) || e?.message || 'Action failed'
}

export function ActionProvider({ onDone, children }: { onDone: () => void; children: ReactNode }) {
  const [toast, setToast] = useState<Toast | null>(null)
  const timer = useRef<number>()

  const show = useCallback((text: string, error: boolean) => {
    window.clearTimeout(timer.current)
    setToast({ id: Date.now(), text, error })
    timer.current = window.setTimeout(() => setToast(null), error ? 6000 : 3500)
  }, [])

  useEffect(() => () => window.clearTimeout(timer.current), [])

  const run = useCallback<Run>(
    async (fn) => {
      try {
        show(await fn(), false)
      } catch (e) {
        show(errorText(e), true)
      } finally {
        onDone()
      }
    },
    [onDone, show]
  )

  return (
    <ActionContext.Provider value={run}>
      {children}
      {toast && (
        <div key={toast.id} className={`lm-toast ${toast.error ? 'error' : ''}`} role="status">
          {toast.text}
        </div>
      )}
    </ActionContext.Provider>
  )
}

type ButtonProps = {
  run: () => Promise<string>
  children: ReactNode
  /**
   * card-btn colour (primary | success | danger | neutral), "mini-on"/"mini-off"
   * for the pill toggles, or "plain" (no base class — style it via className).
   */
  variant?: 'primary' | 'success' | 'danger' | 'neutral' | 'mini-on' | 'mini-off' | 'plain'
  confirm?: string
  className?: string
  style?: CSSProperties
  title?: string
}

export function ActionButton({ run, children, variant = 'neutral', confirm, className, style, title }: ButtonProps) {
  const runAction = useContext(ActionContext)
  const [busy, setBusy] = useState(false)

  const onClick = async () => {
    if (confirm && !window.confirm(confirm)) return
    setBusy(true)
    try {
      await runAction(run)
    } finally {
      setBusy(false)
    }
  }

  const base =
    variant === 'plain' ? '' : variant.startsWith('mini-') ? `mini-toggle ${variant === 'mini-on' ? 'on' : 'off'}` : `card-btn ${variant}`
  return (
    <button
      type="button"
      className={`${base} ${className ?? ''}`.trim()}
      style={{ ...style, ...(busy ? { opacity: 0.6, cursor: 'progress' } : null) }}
      disabled={busy}
      onClick={onClick}
      title={title}
    >
      {busy ? '…' : children}
    </button>
  )
}
