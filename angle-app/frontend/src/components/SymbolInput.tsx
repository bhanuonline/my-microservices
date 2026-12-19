import { InputHTMLAttributes, useEffect, useId, useState } from 'react'
import { InstrumentHit, searchInstruments } from '../api/live'

/**
 * Text input with scrip-master autocomplete (GET /api/instruments/search).
 * A plain <datalist>, like the classic live/* pages — typing stays free-form.
 */
export default function SymbolInput({
  value,
  onChange,
  ...rest
}: { value: string; onChange: (v: string) => void } & Omit<InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange' | 'list'>) {
  const listId = useId()
  const [hits, setHits] = useState<InstrumentHit[]>([])

  useEffect(() => {
    const q = value.trim()
    if (q.length < 2) return
    let stale = false
    const t = window.setTimeout(() => {
      searchInstruments(q)
        .then((h) => !stale && setHits(h.slice(0, 8)))
        .catch(() => undefined)
    }, 200)
    return () => {
      stale = true
      window.clearTimeout(t)
    }
  }, [value])

  return (
    <>
      <input {...rest} autoComplete="off" list={listId} value={value} onChange={(e) => onChange(e.target.value)} />
      <datalist id={listId}>
        {hits.map((h) => (
          <option key={h.token} value={h.symbol}>{h.name !== h.symbol ? h.name : ''}</option>
        ))}
      </datalist>
    </>
  )
}
