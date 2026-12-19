/** « ‹ 1 2 3 › » pager (the style the classic admin pages used). Hidden for a single page. */
export default function Pager({ page, pages, onPage }: { page: number; pages: number; onPage: (p: number) => void }) {
  if (pages <= 1) return null
  const btn = (label: string, p: number, disabled: boolean, active = false) => (
    <button key={label} type="button" disabled={disabled} onClick={() => onPage(p)}
      style={{
        padding: '4px 10px', borderRadius: 6, border: '1px solid var(--border)', fontSize: 12, cursor: 'pointer', fontWeight: 600,
        background: active ? 'var(--accent,#3b82f6)' : 'var(--surface)', color: active ? '#fff' : 'var(--ink)'
      }}>{label}</button>
  )
  const nums = []
  for (let p = Math.max(1, page - 2); p <= Math.min(pages, page + 2); p++) nums.push(btn(String(p), p, false, p === page))
  return (
    <div style={{ display: 'flex', gap: 6, alignItems: 'center', marginTop: 12, flexWrap: 'wrap' }}>
      {btn('«', 1, page === 1)}{btn('‹', page - 1, page === 1)}{nums}{btn('›', page + 1, page === pages)}{btn('»', pages, page === pages)}
    </div>
  )
}
