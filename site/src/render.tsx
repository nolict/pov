import { renderToStaticMarkup } from 'react-dom/server'
import type { Lang } from './copy.ts'
import { Page } from './Page.tsx'

export const render = (lang: Lang, origin: string) =>
  renderToStaticMarkup(<Page lang={lang} origin={origin} />)
