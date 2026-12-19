import { AuthSession } from '../api/authSession'

/** Hidden CSRF field for a native <form method="post"> to Spring's web chain. */
export default function CsrfInput({ session }: { session: AuthSession | null }) {
  return session?.csrf ? <input type="hidden" name={session.csrf.parameterName} value={session.csrf.token} /> : null
}
