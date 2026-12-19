import { ReactNode } from 'react'

/**
 * Loading / error / content switch for a page backed by useApi.
 *
 *   <PageState data={data} error={error} reload={reload} what="markets">
 *     {(d) => <Markets d={d} />}
 *   </PageState>
 *
 * Keeps showing the last data if a background refresh fails.
 */
export default function PageState<T>({
  data,
  error,
  reload,
  what,
  children
}: {
  data: T | null
  error: string | null
  reload: () => void
  what: string
  children: (data: T) => ReactNode
}) {
  if (data) return <>{children(data)}</>
  if (error) {
    return (
      <div className="state-box error">
        Couldn't load {what}: {error}
        <br />
        <button type="button" onClick={reload}>Try again</button>
      </div>
    )
  }
  return <div className="state-box">Loading {what}…</div>
}
