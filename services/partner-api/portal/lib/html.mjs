// Small HTML helpers. Everything interpolated into a page goes through esc() unless it is
// already HTML produced by md() (which escapes raw HTML in its input).
import { Marked } from 'marked';
import { posix } from 'node:path';

export function esc(s) {
  return String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
}

export function slug(s) {
  return String(s).toLowerCase().replace(/<[^>]+>/g, '').replace(/[`*_]/g, '').replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '');
}

/** Relative URL from one site page to another (works when hosted under any sub-path). */
export function rel(fromPage, toPage) {
  const r = posix.relative(posix.dirname(fromPage), toPage);
  return r === '' ? posix.basename(toPage) : r;
}

/**
 * Markdown → HTML.
 * @param text     markdown
 * @param options  page: this page's site path; source: repo path of the markdown file;
 *                 links: map of repo paths → site paths; warn: called for links to unpublished docs;
 *                 headings: array collecting {depth, text, id} for the table of contents
 */
export function md(text, options = {}) {
  const { page = 'index.html', source, links = {}, warn = () => {}, headings } = options;
  const marked = new Marked({ gfm: true });
  const used = new Map();
  marked.use({
    renderer: {
      // Raw HTML in markdown is shown as text: the site's CSP and our escaping stay meaningful.
      html({ text: raw }) {
        return esc(raw);
      },
      heading({ tokens, depth }) {
        const inner = this.parser.parseInline(tokens);
        let id = slug(inner);
        const n = used.get(id) ?? 0;
        used.set(id, n + 1);
        if (n) id = `${id}-${n}`;
        headings?.push({ depth, text: inner.replace(/<[^>]+>/g, ''), id });
        return `<h${depth} id="${id}"><a class="anchor" href="#${id}" aria-hidden="true">#</a>${inner}</h${depth}>\n`;
      },
      link({ href, title, tokens }) {
        const inner = this.parser.parseInline(tokens);
        let target = href;
        if (href && !/^([a-z]+:|#|\/)/i.test(href)) {
          const [file, hash] = href.split('#');
          if (file && source) {
            const repoPath = posix.normalize(posix.join(posix.dirname(source), file));
            const sitePath = links[repoPath];
            if (!sitePath) {
              warn(`${source}: link to unpublished ${repoPath} rendered as text`);
              return inner;
            }
            target = rel(page, sitePath) + (hash ? `#${hash}` : '');
          }
        }
        const external = /^https?:/i.test(target ?? '');
        return `<a href="${esc(target)}"${title ? ` title="${esc(title)}"` : ''}${external ? ' rel="noopener noreferrer"' : ''}>${inner}</a>`;
      },
    },
  });
  return marked.parse(text);
}

export function inlineMd(text) {
  return new Marked({ gfm: true }).use({ renderer: { html: ({ text: raw }) => esc(raw) } }).parseInline(String(text ?? ''));
}
