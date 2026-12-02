/* Shared helpers for the heatmap pages. */
window.HM = (function () {
  const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const money = v => v == null ? '—' : Number(v).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  const f1 = v => v == null ? '—' : Number(v).toFixed(1);
  const date = iso => iso ? new Date(iso + 'T00:00:00').toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' }) : '—';

  // Heat scales [background, text]; the dark steps use white text for contrast.
  const BULL = [['#dcfce7', '#14532d'], ['#86efac', '#14532d'], ['#15803d', '#ffffff'], ['#14532d', '#ffffff']];
  const BEAR = [['#fee2e2', '#7f1d1d'], ['#fca5a5', '#7f1d1d'], ['#b91c1c', '#ffffff'], ['#7f1d1d', '#ffffff']];
  const GREY = ['#e2e8f0', '#334155'];
  const VERDICT = { STRONG_BUY: BULL[3], BUY: BULL[1], HOLD: GREY, SELL: BEAR[1], STRONG_SELL: BEAR[3] };

  function segmented(id, opts, current, onPick) {
    const el = document.getElementById(id);
    el.innerHTML = opts.map(([v, label, aria]) =>
      `<button type="button" data-v="${esc(v)}" class="${v === current ? 'on' : ''}"${aria ? ` aria-label="${esc(aria)}"` : ''} aria-pressed="${v === current}">${esc(label)}</button>`).join('');
    el.querySelectorAll('button').forEach(b => b.onclick = () => onPick(b.dataset.v));
  }

  function showError(msg) {
    const b = document.getElementById('errorBox');
    if (!b) return;
    b.hidden = !msg; b.textContent = msg || '';
  }

  return { esc, money, f1, date, BULL, BEAR, GREY, VERDICT, segmented, showError };
})();
