# FPL Scout

## Local environment
- Windows laptop, PowerShell, Maven wrapper `.\mvnw.cmd`.
- Docker Desktop runs locally but may not be started. Testcontainers tests need it. If a test fails because it can't reach Docker, tell me to start Docker Desktop instead of changing the code.
- The real MongoDB runs on my Hetzner server and is reached through an SSH tunnel on localhost:27017, database fplscout_dev, user fpldev, URI from the MONGODB_URI environment variable. Never write the URI or any password into any file. If it isn't set, ask me to set it.

## Working rules
- Follow docs/design.md. Work one milestone at a time from section 6, in order. Start each milestone with a plan and wait for my approval before editing.
- Write tests alongside the code. A milestone is done only when `.\mvnw.cmd test` passes.
- Tag Testcontainers tests `integration`.
- After each milestone, write docs/notes/milestone-N.md explaining in plain language what each new class does and why, so I can explain it in an interview.
- For all web interface code (HTML, CSS, browser JavaScript, React), check Google's Modern Web Guidance plugin (skill `modern-web-guidance`) first and follow it. If it isn't installed, tell me before writing any.
- From milestone 3 on, each milestone is one pull request on its own branch. Never push to main and never merge: I review and merge. Milestone 2 is the last one I commit and push myself.
- Commits and pull requests carry only my name: no co-author lines, no generated-by footers and no session links.

## Compliance (design doc section 12)
- Strip `news` before anything is stored; never store, log or serve `news` or `photo`.
- FPL client: about 1 request per second, backoff on errors, User-Agent naming the project with a contact email (ask me for it).
- No analytics, cookies, club badges or player photos. Free and non-commercial only.
- Keep a suppressed_players list keyed by player `code`.
- Ask me for the retention period for raw_responses and record my answer here. Answer: 12 months (decided 2026-12-23). All other player data: 2 years (decided 2026-12-28).
