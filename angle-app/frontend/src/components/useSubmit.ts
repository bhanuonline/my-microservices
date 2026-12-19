import { useCallback, useState } from 'react'

export type Flash = { kind: 'ok' | 'err'; text: string } | null

/** Server error text: {error} / {message} body from our APIs, else the HTTP error. */
export function apiErrorText(e: any): string {
  const data = e?.response?.data
  if (data && typeof data === 'object') return data.error || data.message || e.message
  if (typeof data === 'string' && data) return data
  return e?.message ?? 'Request failed'
}

/**
 * Form submit helper — the React equivalent of "POST, redirect, show flash".
 *
 *   const { busy, flash, submit } = useSubmit()
 *   <form onSubmit={submit(() => changeEmail(email), reload)}>
 *
 * `fn` returns the success message; errors become a red flash.
 * `onSuccess` runs only when fn succeeded (e.g. re-fetch, clear the fields).
 */
export function useSubmit() {
  const [busy, setBusy] = useState(false)
  const [flash, setFlash] = useState<Flash>(null)

  const submit = useCallback(
    (fn: () => Promise<string>, onSuccess?: () => void) => async (e?: { preventDefault(): void }) => {
      e?.preventDefault()
      setBusy(true)
      setFlash(null)
      try {
        const text = await fn()
        setFlash({ kind: 'ok', text })
        onSuccess?.()
      } catch (err) {
        setFlash({ kind: 'err', text: apiErrorText(err) })
      } finally {
        setBusy(false)
      }
    },
    []
  )

  return { busy, flash, setFlash, submit }
}
