import { FormEvent, useCallback, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { AuditFilter, getAudit } from '../../api/admin'
import PageState from '../../components/PageState'
import { useApi } from '../../hooks/useApi'
import './users.css'

/** React port of templates/admin/audit/list.html. Filters live in the URL. */

const ts = (iso: string) =>
  new Date(iso).toLocaleString('en-IN', { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false })

export default function AuditLogPage() {
  const [params, setParams] = useSearchParams()
  const filter: AuditFilter = {
    username: params.get('username') ?? '',
    success: params.get('success') ?? '',
    since: params.get('since') ?? '',
    size: params.get('size') ?? '50',
    page: params.get('page') ?? '0'
  }
  const key = params.toString()
  // eslint-disable-next-line react-hooks/exhaustive-deps
  const fetcher = useCallback(() => getAudit(filter), [key])
  const { data, error, reload } = useApi(fetcher)

  const [form, setForm] = useState(filter)
  const apply = (e: FormEvent) => {
    e.preventDefault()
    const next = Object.fromEntries(Object.entries({ ...form, page: '' }).filter(([, v]) => v)) as Record<string, string>
    setParams(next)
  }
  const goPage = (p: number) => setParams({ ...Object.fromEntries(params), page: String(p) })

  return (
    <div className="usr-page">
      <div className="u-head">
        <div>
          <h1>Login Audit</h1>
          <p className="sub">
            Every login attempt — success and failure.
            {data?.anySuspicious && <> 🚩 flag = IP has <b>only failed</b> in the last 24h.</>}
          </p>
        </div>
      </div>

      <form className="au-filters" onSubmit={apply}>
        <div>
          <label htmlFor="f-user">Username</label><br />
          <input id="f-user" type="text" placeholder="any" value={form.username} onChange={(e) => setForm({ ...form, username: e.target.value })} />
        </div>
        <div>
          <label htmlFor="f-success">Status</label><br />
          <select id="f-success" value={form.success} onChange={(e) => setForm({ ...form, success: e.target.value })}>
            <option value="">any</option>
            <option value="true">success</option>
            <option value="false">failed</option>
          </select>
        </div>
        <div>
          <label htmlFor="f-since">Last N hours</label><br />
          <input id="f-since" type="number" min={1} max={720} style={{ width: 90 }} value={form.since} onChange={(e) => setForm({ ...form, since: e.target.value })} />
        </div>
        <div>
          <label htmlFor="f-size">Page size</label><br />
          <input id="f-size" type="number" min={10} max={500} style={{ width: 80 }} value={form.size} onChange={(e) => setForm({ ...form, size: e.target.value })} />
        </div>
        <button type="submit" className="u-btn primary">Apply</button>
        <button type="button" className="u-btn" onClick={() => { setForm({ username: '', success: '', since: '', size: '50', page: '0' }); setParams({}) }}>Reset</button>
      </form>
      {form.since && (form.username || form.success) && (
        <p className="sub" style={{ marginTop: -6 }}>Note: "Last N hours" overrides the username and status filters.</p>
      )}

      <PageState data={data} error={error} reload={reload} what="the audit log">
        {(d) => (
          <>
            <table className="u-table">
              <thead>
                <tr><th>Time</th><th>Username</th><th>Status</th><th>Reason</th><th>IP</th><th>User-Agent</th></tr>
              </thead>
              <tbody>
                {d.rows.map((r) => (
                  <tr key={r.id}>
                    <td className="u-mono">{ts(r.createdAt)}</td>
                    <td className="u-username">{r.username}</td>
                    <td>{r.success ? <span className="au-chip au-chip-ok">✓ ok</span> : <span className="au-chip au-chip-bad">✗ fail</span>}</td>
                    <td>{r.failureReason ? <span className="au-reason">{r.failureReason}</span> : <span style={{ color: 'var(--faint)' }}>—</span>}</td>
                    <td className="u-mono">
                      {r.ipAddress}
                      {r.suspicious && <span className="au-flag" title="Only failures from this IP in last 24h"> 🚩</span>}
                    </td>
                    <td className="au-ua" title={r.userAgent ?? ''}>{r.userAgent ?? '—'}</td>
                  </tr>
                ))}
                {!d.rows.length && <tr><td colSpan={6} className="u-empty">No matching audit rows.</td></tr>}
              </tbody>
            </table>
            {d.totalPages > 1 && (
              <div className="au-page">
                <div>Showing page <b>{d.page + 1}</b> of <b>{d.totalPages}</b> ({d.totalElements} total)</div>
                <div>
                  {d.page > 0 && <a href="#" onClick={(e) => { e.preventDefault(); goPage(d.page - 1) }}>← Prev</a>}{' '}
                  {d.page + 1 < d.totalPages && <a href="#" onClick={(e) => { e.preventDefault(); goPage(d.page + 1) }}>Next →</a>}
                </div>
              </div>
            )}
          </>
        )}
      </PageState>

      <div className="u-note">
        <b>Retention:</b> rows older than <code>security.audit.retention-days</code> (default 90) are pruned nightly at 03:17. &nbsp;·&nbsp; <b>Tip:</b>{' '}
        Drill in with <code>?username=admin&amp;success=false&amp;since=24</code> to see today's bad passwords for admin.
      </div>
    </div>
  )
}
