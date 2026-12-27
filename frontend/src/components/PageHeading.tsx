import { useEffect, useRef, type ReactNode } from 'react'
import { useLocation, useNavigationType } from 'react-router'

/**
 * The title of a page. After a click on a link the browser doesn't know that there is a new page, so this
 * goes back to the top and moves the focus here, which makes a screen reader say the title.
 */
export function PageHeading({ title, children }: { title: string; children: ReactNode }) {
  const heading = useRef<HTMLHeadingElement>(null)
  const { key, hash } = useLocation()
  const how = useNavigationType()
  useEffect(() => {
    if (hash) return document.querySelector(hash)?.scrollIntoView()
    if (key === 'default') return // The first page, which the browser has announced itself.
    if (how === 'PUSH') window.scrollTo(0, 0)
    heading.current?.focus({ preventScroll: true })
    // Only when the page appears: changing a filter must not take the focus away from it.
  }, [])
  return (
    <>
      <title>{`${title} | FPL Scout`}</title>
      <h1 id="heading" tabIndex={-1} ref={heading}>{children}</h1>
    </>
  )
}
