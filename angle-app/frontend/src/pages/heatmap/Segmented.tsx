/** Segmented button group (HM.segmented in the old pages). */
export default function Segmented<T extends string>({
  label,
  options,
  value,
  onPick
}: {
  label: string
  options: [value: T, text: string, aria?: string][]
  value: T
  onPick: (v: T) => void
}) {
  return (
    <div className="hm-seg" role="group" aria-label={label}>
      {options.map(([v, text, aria]) => (
        <button key={v} type="button" className={v === value ? 'on' : ''} aria-label={aria} aria-pressed={v === value} onClick={() => onPick(v)}>
          {text}
        </button>
      ))}
    </div>
  )
}
