# Milestone 8: the website

The picks now have a website. It has four pages: the picks with filters, one player, the track record, and how it works with the privacy notice. It is private for now. Making it public is a separate decision.

```text
frontend/ (TypeScript) -> npm run build -> plain files -> into the jar -> Spring Boot serves / and /api/v1
browser: address -> page -> useApi -> GET /api/v1/... -> table, tags, bars
```

## Why it is built like this

- **One app, not two.** The Docker build has a Node stage that makes plain HTML, CSS and JavaScript, and puts them into the jar. The server runs no Node. The website and the API have the same address, so no rules for foreign sites (CORS) are needed.
- **React without extra libraries.** Only React and React Router. The site is small, so a library for components, charts or state would add more to learn than it saves.
- **The address holds the filters.** `/?position=MID&maxPrice=7.5` can be shared, and going back from a player shows the same list. The filters live nowhere else, so they can't disagree with the address.
- **The API stays the only source.** The browser never ranks or calculates. It turns codes into words.

## New and changed Java classes

| Class | What it does and why |
| --- | --- |
| `CurrentList` | Keeps the newest list in memory. Before, every visitor made the app read about 690 players from the database. Now each request asks only "is there a newer list?" and reads it once if so. |
| `PastLists` | Works out the points of past lists, one at a time, and keeps each result for 10 minutes. It forgets everything at once when somebody is added to `suppressed_players`. |
| `TrackRecordService` | Now only answers. The list of past lists has their average points. |
| `WebsiteConfig` | Sends `index.html` for the website's own addresses, lets browsers keep files that never change, and adds the security headers. |

Suppressed players are still read on every request and never kept, so a removal works at once.

### Three decisions about past lists

1. **A list is finished when its matches are played.** Before, it waited until every pick had played four matches, so one player who left the league kept it open forever.
2. **A match the player missed counts as 0**, as in the backtest. One case differs: when a pick moves to another Premier League club, the backtest counts the points at the new club and this gives 0. A match belongs to a list by club, opponent and ground. That stays true when it is moved to another week.
3. **Injured, suspended and doubtful players are left out of the past lists**, because the picks page hides them by default. The result should be about what a visitor saw.

No list had counted yet when this changed, so no result was improved by it.

## The website's files

| File | What it does |
| --- | --- |
| `api.ts` | The types of the API's answers and `useApi`, one small function that fetches an address. It drops answers that are no longer wanted and gives up after 10 seconds. It remembers the last answers until the page is reloaded or closed, so going back finds the list at its old height, and it always asks again. A player removed in between can show for a moment, until the new answer is there. |
| `filters.ts` | Turns the page's address into filters and back. Wrong values from a hand-edited address count as "not set". |
| `labels.ts` | Every code of the API in plain words. An unknown code is shown as nothing, so a new one can't break the page. |
| `App.tsx` | Header, menu, banner for old data, footer, and which page belongs to which address. |
| `pages/` | One file per page. |
| `components/PageHeading` | The browser doesn't notice that a new page was opened, because only a part of the page changes. This moves the focus to the title, so a screen reader reads it out. A link to a part of a page, such as the privacy notice, moves it there. |
| `components/PicksTable` | One real table. On a phone, CSS lays each row out as a card, so nothing is written twice. |
| `components/FilterBar` | The filters. The slider waits a quarter of a second until it rests, so it doesn't ask for ten lists on the way. |
| `styles.css` | All colours once, as pairs for light and dark, taken from teodorstoyanov.dev. |

The switch "Include injured and doubtful" was not in the plan. Teodor chose to show the words "injured", "suspended" and "doubtful", and without the switch nobody would have seen them in the list.

## Safety and privacy

- **Content-Security-Policy:** a header that tells the browser to load only this site's own files. If somebody managed to smuggle a script into a page, the browser would refuse to run it. The browser tests run under the same line from `application.properties`.
- No cookies, no browser storage, no analytics, no badges and no photos. The fonts are part of the app, because loading them from Google would send every visitor's IP address there.
- A suppressed player and an unknown one get the same page, so nobody can tell who asked to be removed.
- Packages from npm may not run scripts while they are installed.

## Memory

The same limit as on the server, 384 MB, with 690 players and 36 past lists of made-up data: 8,200 requests, 20 at a time, over all addresses. All were answered, half of them within 8 milliseconds. The container never used more than 300 MB. In milestone 6 it was 353 MB with only 8 at a time. The app wasn't collecting data at the same time, so this isn't the worst case.

## Tests

- **Components** (Vitest, 13 tests): the price filter sends the right request and shows reason and warnings; every state, such as loading, empty, failed and old data.
- **Real browser** (Playwright, 6 tests on a phone and a laptop size): a visit through all pages, going back to the same place in the list, links to a part of a page, the keyboard alone, a 320 pixel screen and text twice as large. Each page gets an automatic accessibility check. Every test also fails if the page calls another host, sets a cookie or breaks the security policy.
- **Java**: the finished lists, a pick who left the league, the list in memory, the page addresses and the headers.

An automatic check finds only some accessibility problems. A person with a screen reader hasn't tried the site yet.

## Google's Modern Web Guidance

These guides were read before writing and checked afterwards: `accessibility`, `brand-consistent-forms`, `color`, `css`, `dark-mode`, `forms`, `html`, `js`, `navbar`, `performance`, `respect-os-text-scale`, `responsive-table`, `security`, `skeleton`, `slider`, `typography` and `visually-stable-font-fallbacks`.

What came from them: container queries for the cards, `light-dark()` for the colours, radio buttons styled with `:has(:checked)`, `<search>` around the filters, `AbortSignal.any` for requests, and `font-size-adjust` so that text hardly jumps when the font arrives.

Two places differ on purpose:

- `forms` says not to send a form when a choice changes. Here the list changes in place, nothing is submitted, and the new number of players is announced.
- `security` prefers a script policy with random numbers or hashes. All scripts here are files of this site and nobody can upload any, so "only from this site" is enough.

**Browser support:** features that all main browsers have had for about 30 months are used freely. Newer ones (`font-size-adjust`, `text-scale`, `text-wrap: pretty`) are extras that the page works without.

## Opening it on your laptop

1. On the server, in `~/homelab-stack/fplscout/docker-compose.yml`, the `app` service needs this. The address makes sure that only the server itself can reach it, because Docker's ports go past the firewall.

   ```yaml
       ports:
         - "172.17.0.1:8085:8080"
   ```

2. On the server: `docker compose build --no-cache app && docker compose up -d app`
3. On the laptop: `ssh -L 8085:172.17.0.1:8085 USER@SERVER`, and leave that window open.
4. In the browser: `http://localhost:8085`

## Before it goes public

- An answer from the Premier League, and Teodor's decision.
- An Nginx route with HTTPS, the HSTS header, and a request limit for each visitor.
- `FPLSCOUT_PUBLIC_EMAIL` on the server. Without it, a player who objects is sent to public GitHub issues.
- A period after which server logs are deleted, written into the privacy notice.
- The privacy notice must also say who runs the site and how long player data is kept. Injured and doubtful may count as health data, which has stricter rules (GDPR Article 9), so showing them needs a legal basis. This needs a decision first.
- Past lists are calculated one at a time. Many visitors at once could make the other pages wait, so finished lists should then be kept for longer than 10 minutes.
- In May, the lists of gameweeks 36 to 38 cover fewer than 4 matches, so their averages can't be compared with the others. The page should say so by then.
- Whether search engines should get a page per player, gameweek and position. This is still open.
