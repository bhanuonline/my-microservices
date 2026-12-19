import { useState } from 'react'

type Theme = 'light' | 'dark'
const KEY = 'angle-theme' // same key as the Thymeleaf pages → one setting for both UIs

const current = (): Theme => (document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light')

export default function ThemeToggle() {
  const [theme, setTheme] = useState<Theme>(current)

  const flip = () => {
    const next: Theme = theme === 'dark' ? 'light' : 'dark'
    document.documentElement.dataset.theme = next
    localStorage.setItem(KEY, next)
    setTheme(next)
  }

  return (
    <button type="button" className="app-side-btn" onClick={flip}>
      {theme === 'dark' ? '🌙 Dark Theme' : '☀️ Light Theme'}
    </button>
  )
}
