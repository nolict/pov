import { copy, type Lang } from './copy.ts'

const REPO = 'https://github.com/nolict/pov'
const APK = `${REPO}/releases/latest/download/app-release.apk`
const CERT = 'ea9304a24f88d015517f7c65bf40b18a0375c33dce0babe23e514983db1e901d'

// Without JS, data-os stays unset and the plain download button shows. iPads report as Macs with touch.
const DETECT_OS = `(function(n,u){u=n.userAgent;document.documentElement.dataset.os=/iPhone|iPad|iPod/.test(u)||/Mac/.test(u)&&n.maxTouchPoints>1?'ios':/Android/.test(u)?'android':'desktop'})(navigator)`

function Download({ t }: { t: (typeof copy)[Lang] }) {
  return (
    <>
      <a className="button for-android" href={APK}>
        {t.download}
      </a>
      <p className="for-android small">{t.requirements}</p>
      <p className="for-ios">
        <strong>{t.iosOnly}</strong> <a className="tap" href={REPO}>{t.source}</a>
      </p>
    </>
  )
}

// Pixel size of each WebP in assets/shots.
const SHOTS = {
  page: [540, 1095],
  filter: [720, 508],
  dl: [720, 348],
  profiles: [720, 400],
  menu: [720, 789],
  reader: [540, 980],
} as const

function Shot({ name, lang }: { name: keyof typeof SHOTS; lang: Lang }) {
  const [width, height] = SHOTS[name]
  const hero = name === 'page'
  return (
    <img
      className={`shot ${name}`}
      src={`/src/assets/shots/${name}-${lang}.webp`}
      width={width}
      height={height}
      alt={copy[lang].shots[name]}
      loading={hero ? undefined : 'lazy'}
      fetchPriority={hero ? 'high' : undefined}
    />
  )
}

export function Page({ lang, origin }: { lang: Lang; origin: string }) {
  const t = copy[lang]
  const url = { id: `${origin}/`, en: `${origin}/en/` }
  const other = lang === 'id' ? 'en' : 'id'
  const otherLink = (
    <a href={other === 'en' ? '/en/' : '/'} lang={other} hrefLang={other}>
      {other === 'en' ? 'English' : 'Bahasa Indonesia'}
    </a>
  )

  return (
    <html lang={lang}>
      <head>
        <meta charSet="utf-8" />
        <meta name="viewport" content="width=device-width, initial-scale=1" />
        <title>{t.title}</title>
        <meta name="description" content={t.description} />
        <meta name="color-scheme" content="light dark" />
        <meta name="theme-color" content="#ECFBF7" media="(prefers-color-scheme: light)" />
        <meta name="theme-color" content="#062E35" media="(prefers-color-scheme: dark)" />
        <link rel="icon" type="image/svg+xml" href="/favicon.svg" />
        <link rel="apple-touch-icon" href="/apple-touch-icon.png" />
        <meta name="robots" content="max-image-preview:large" />
        <link rel="canonical" href={url[lang]} />
        <link rel="alternate" hrefLang="id" href={url.id} />
        <link rel="alternate" hrefLang="en" href={url.en} />
        <link rel="alternate" hrefLang="x-default" href={url.en} />
        <meta property="og:type" content="website" />
        <meta property="og:site_name" content="Pov Browser" />
        <meta property="og:title" content={t.title} />
        <meta property="og:description" content={t.description} />
        <meta property="og:url" content={url[lang]} />
        <meta property="og:locale" content={t.locale} />
        <meta property="og:locale:alternate" content={copy[other].locale} />
        <meta property="og:image" content={`${origin}/og-${lang}.png`} />
        <meta property="og:image:width" content="1200" />
        <meta property="og:image:height" content="630" />
        <meta property="og:image:alt" content={`Pov Browser. ${t.h1}`} />
        <meta name="twitter:card" content="summary_large_image" />
        <script
          type="application/ld+json"
          dangerouslySetInnerHTML={{
            __html: JSON.stringify({
              '@context': 'https://schema.org',
              '@type': 'WebSite',
              name: 'Pov Browser',
              alternateName: 'Pov',
              url: url.id,
            }),
          }}
        />
        <script dangerouslySetInnerHTML={{ __html: DETECT_OS }} />
        <link
          rel="preload"
          as="font"
          type="font/woff2"
          href="/src/assets/fonts/plus-jakarta-sans.woff2"
          crossOrigin="anonymous"
        />
        <link rel="stylesheet" href="/src/style.css" />
      </head>
      <body>
        <a className="skip" href="#main">
          {t.skip}
        </a>
        <header className="wrap bar">
          <a className="brand" href={lang === 'id' ? '/' : '/en/'}>
            <img src="/src/assets/mark.svg" width="32" height="32" alt="" />
            Pov
          </a>
          {otherLink}
        </header>

        <main id="main">
          <section className="wrap hero">
            <div>
              <h1>{t.h1}</h1>
              <p className="lead">{t.lead}</p>
              <div className="get">
                <Download t={t} />
                <div className="qr">
                  <img src="/src/assets/qr-apk.svg" width="132" height="132" alt={t.qrAlt} loading="lazy" />
                  <p>{t.qr}</p>
                </div>
                <a className="for-android how" href="#install">
                  {t.howTo}
                </a>
              </div>
            </div>
            <div className="device">
              <img className="stones" src="/src/assets/hero.svg" width="620" height="460" alt="" />
              <Shot name="page" lang={lang} />
            </div>
          </section>

          <div className="wrap benefits">
            <section>
              <div>
                <h2>{t.ads.title}</h2>
                <p>{t.ads.text}</p>
              </div>
              <Shot name="filter" lang={lang} />
            </section>
            <section>
              <div>
                <h2>{t.downloads.title}</h2>
                <p>{t.downloads.text}</p>
              </div>
              <Shot name="dl" lang={lang} />
            </section>
            <section>
              <div>
                <h2>{t.profiles.title}</h2>
                <p>{t.profiles.text}</p>
              </div>
              <Shot name="profiles" lang={lang} />
            </section>
          </div>

          <section className="wrap tools">
            <h2>{t.toolsTitle}</h2>
            <Shot name="menu" lang={lang} />
            <dl>
              {t.tools.map(([tool, text]) => (
                <div key={tool}>
                  <dt>{tool}</dt>
                  <dd>{text}</dd>
                </div>
              ))}
            </dl>
            <Shot name="reader" lang={lang} />
          </section>

          <section className="install" id="install">
            <div className="wrap">
              <h2>{t.installTitle}</h2>
              <ol>
                {t.steps.map((step) => (
                  <li key={step}>{step}</li>
                ))}
              </ol>
              <p>{t.why}</p>
            </div>
          </section>

          <div className="wrap facts">
            <section>
              <h2>{t.proofTitle}</h2>
              {t.proof.map((text) => (
                <p key={text}>{text}</p>
              ))}
              <a className="tap" href={REPO}>
                {t.source}
              </a>
              <details>
                <summary>{t.verify}</summary>
                <dl className="ids">
                  <dt>{t.packageId}</dt>
                  <dd>com.pov.browser</dd>
                  <dt>{t.certificate}</dt>
                  <dd>{CERT}</dd>
                </dl>
              </details>
            </section>
            <section>
              <h2>{t.faqTitle}</h2>
              {t.faq.map(([question, answer]) => (
                <details key={question}>
                  <summary>{question}</summary>
                  <p>{answer}</p>
                </details>
              ))}
            </section>
          </div>

          <section className="wrap closing">
            <h2>{t.closing}</h2>
            <div className="get">
              <Download t={t} />
            </div>
          </section>
        </main>

        <footer className="wrap">
          <a href={REPO}>GitHub</a>
          <a href={`${REPO}/issues`}>{t.report}</a>
          <a href={`${REPO}/blob/main/LICENSE`}>{t.license}</a>
          {otherLink}
          <p className="small">
            {t.credit}{' '}
            <a href="https://commons.wikimedia.org/wiki/File:Pradaksina.jpg">Heri nugroho</a> (
            <a href="https://creativecommons.org/licenses/by-sa/4.0/">CC BY-SA 4.0</a>).
            {lang === 'en' && ' Map: RXerself (CC BY-SA 4.0).'}
          </p>
        </footer>
      </body>
    </html>
  )
}
