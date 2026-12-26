import { defineConfig } from 'vite'
import { render } from './src/render.tsx'

// Vercel sets this at build time to the production domain, without the scheme.
const domain = process.env.VERCEL_PROJECT_PRODUCTION_URL
const origin = domain ? `https://${domain}` : 'http://localhost:5173'

const alternates = [
  ['id', '/'],
  ['en', '/en/'],
  ['x-default', '/en/'],
]
  .map(([lang, path]) => `<xhtml:link rel="alternate" hreflang="${lang}" href="${origin}${path}"/>`)
  .join('')
const sitemap = `<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" xmlns:xhtml="http://www.w3.org/1999/xhtml">
${['/', '/en/'].map((path) => `<url><loc>${origin}${path}</loc>${alternates}</url>`).join('\n')}
</urlset>
`

export default defineConfig({
  plugins: [
    {
      name: 'pov-static',
      generateBundle() {
        this.emitFile({ type: 'asset', fileName: 'sitemap.xml', source: sitemap })
        this.emitFile({
          type: 'asset',
          fileName: 'robots.txt',
          source: `User-agent: *\nAllow: /\n\nSitemap: ${origin}/sitemap.xml\n`,
        })
      },
      transformIndexHtml: {
        order: 'pre',
        handler: (html, ctx) =>
          html.replace('<!--page-->', () => render(ctx.path.startsWith('/en/') ? 'en' : 'id', origin)),
      },
    },
  ],
  build: {
    assetsInlineLimit: 0,
    rolldownOptions: { input: ['index.html', 'en/index.html'] },
  },
})
