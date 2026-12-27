# Record of processing

What personal data FPL Scout uses, why, and for how long (GDPR Article 30). Last changed on 28 December 2026. Good practice, not legal advice.

- **Who is responsible:** Teodor, the owner of this repository, as a private person in Ireland.
- **Contact:** the address on the website. While the site is private, use the issues of this repository, without personal details.
- **Regulator:** the [Data Protection Commission](https://www.dataprotection.ie).

## Footballers

| | |
| --- | --- |
| Purpose | To compare players for a free game, and to check afterwards how good the comparison was |
| Data | Name, club, position, price, ownership, match statistics, set pieces, whether a player is available, injured, suspended or doubtful, the chance of playing, and our own projections |
| Not stored | The text of injury news, photos, birth dates, nationality, contact details |
| Source | The public Fantasy Premier League API |
| Legal basis | Legitimate interests, Article 6(1)(f). See [legitimate interests](legitimate-interests.md). For the injury words this may not be enough, see below |
| Who gets it | Nobody while the site is private. The server is rented from Hetzner in Nuremberg, Germany, so the data stays in the EU. Hetzner stores it but doesn't use it |

## Visitors

There are no accounts, cookies or analytics. A visitor's IP address reaches the server so that it can answer. The app doesn't write it down. If the site goes public, Nginx will log addresses, and a period for deleting those logs must be chosen first.

## How long

| Data | Deleted | Why this long |
| --- | --- | --- |
| Exact copies of FPL's answers | After 12 months | To repair the other data if a mistake is found |
| Match rows, snapshots, lists and predictions | After 2 years | The model needs this season and the last one |
| Names | When the whole season is older than 2 years, so after almost 3 years at most | The rows above need them |
| Records of what the app did | After 12 months | To find out why something failed |
| Backups on the server | After 14 days | Long enough to notice damage |
| The backup copy on a laptop | When it is replaced, each week | The server's disk can fail |
| The list of players who objected | Never | It must keep working. It holds only FPL's numbers for the player and the club |

The app deletes by itself every day, also while collecting is switched off (`RetentionJob`), and the backup script deletes old backups.

## How it is protected

- The database asks for a password and listens only on the server itself. The app's user can reach only its own database.
- Backups are encrypted. The key that opens them isn't on the server.
- Passwords and addresses are never in this repository.
- The website is reachable only through an encrypted SSH connection.

## Open before the site goes public

- Injured and doubtful can be health data. That needs a condition from Article 9 as well, and none is settled yet. The simplest way out is one neutral word, such as "may not play".
- Hetzner's data processing agreement.
- A period for server logs, and the name and contact address in the privacy notice.
