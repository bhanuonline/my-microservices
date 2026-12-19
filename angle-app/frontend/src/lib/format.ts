/** Date/number formatting shared by the pages (mirrors the Thymeleaf #temporals / #numbers output). */

const pad = (n: number) => String(n).padStart(2, '0')
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']

/** "dd MMM yyyy HH:mm" — e.g. 12 Oct 2026 09:15 */
export function fmtDateTime(iso: string | null | undefined): string {
  if (!iso) return '—'
  const d = new Date(iso)
  return `${pad(d.getDate())} ${MONTHS[d.getMonth()]} ${d.getFullYear()} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

/** "dd MMM HH:mm" — e.g. 27 Sep 09:15 */
export function fmtDayTime(iso: string | null | undefined): string {
  if (!iso) return '—'
  const d = new Date(iso)
  return `${pad(d.getDate())} ${MONTHS[d.getMonth()]} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

/** Fixed 2 decimals with thousands separators (Indian grouping). */
export const fmt2 = (n: number) => n.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

/** "+1.20" / "-0.45" */
export const signed2 = (n: number) => (n >= 0 ? '+' : '') + fmt2(n)

const DAYS_LONG = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday']
const MONTHS_LONG = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December']

/** Parse a server LocalDate ("2026-10-30") as a local calendar date (no timezone shift). */
export function parseDate(ymd: string): Date {
  const [y, m, d] = ymd.split('-').map(Number)
  return new Date(y, m - 1, d)
}

/** "dd MMM yyyy" for a LocalDate — e.g. 30 Oct 2026 */
export function fmtDate(ymd: string | null | undefined): string {
  if (!ymd) return '—'
  const d = parseDate(ymd)
  return `${pad(d.getDate())} ${MONTHS[d.getMonth()]} ${d.getFullYear()}`
}

/** "EEEE, dd MMMM yyyy" — e.g. Monday, 30 September 2026 */
export function fmtDateLong(ymd: string): string {
  const d = parseDate(ymd)
  return `${DAYS_LONG[d.getDay()]}, ${pad(d.getDate())} ${MONTHS_LONG[d.getMonth()]} ${d.getFullYear()}`
}

/** "dd MMM yyyy (EEE)" — e.g. 30 Sep 2026 (Mon) */
export function fmtDateDow(ymd: string): string {
  const d = parseDate(ymd)
  return `${fmtDate(ymd)} (${DAYS_LONG[d.getDay()].slice(0, 3)})`
}

/** "HH:mm" in the browser's timezone */
export function fmtTime(iso: string | null | undefined): string {
  if (!iso) return '—'
  const d = new Date(iso)
  return `${pad(d.getHours())}:${pad(d.getMinutes())}`
}

/** Thymeleaf #strings.abbreviate */
export const abbreviate = (s: string | null | undefined, max: number) =>
  !s ? '' : s.length <= max ? s : s.slice(0, max - 3) + '...'

/** "dd MMM yy HH:mm" — e.g. 01 Jan 26 09:15 */
export function fmtShortDateTime(iso: string | null | undefined): string {
  if (!iso) return '—'
  const d = new Date(iso)
  return `${pad(d.getDate())} ${MONTHS[d.getMonth()]} ${String(d.getFullYear()).slice(2)} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

/** Server LocalDateTime → value for <input type="datetime-local"> ("2026-10-30T09:20"). */
export const toDateTimeInput = (v: string | null | undefined) => (v ? v.slice(0, 16) : '')
