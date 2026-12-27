# If a player or club objects

Anyone whose data is here can ask to see it, correct it or be left out. The answer is due within one month.

1. **Check who is asking.** For a removal, a message from the player, the club or an agent is enough. Before sending someone data about a player, make sure that it is really the player.
2. **Find the player's code.** In `mongosh`, in the `fplscout` database:

   ```js
   db.players.find({ webName: "Name" }, { code: 1, season: 1, teamCode: 1 })
   ```

3. **Add the code to the list**, as a number without quotes:

   ```js
   db.suppressed_players.insertOne({ _id: 123456 })
   ```

4. **Wait an hour and check.** The website stops showing the player at once. The app removes the player from everything stored on its next run. That is every hour from 09:00 to 23:00 UTC, or when the app starts. Then this shows `rawCopiesCleaned: true`:

   ```js
   db.suppressed_players.find({ _id: 123456 })
   ```

5. **Write the code down outside the server too**, with your answer. If the server is lost, the list in an old backup may not have it yet.
6. **Copy a new backup to the laptop the next day** and delete the older copy.
7. **Answer.** Say what was removed, and that encrypted backups on the server are deleted after 14 days.

If the message comes from the Premier League and asks to stop, stop collecting first: set `FPLSCOUT_ARCHIVE_ENABLED` to `false`, start the app again, and then answer. The app keeps running without calling FPL, and old data and players who object are still deleted.
