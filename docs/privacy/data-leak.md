# If data leaks

A leak is any loss, theft or change of personal data: somebody got into the server, a password was published, or a backup and its key were lost. Good practice, not legal advice.

**The clock:** if the leak could harm people, the Data Protection Commission must be told within 72 hours of finding out (GDPR Article 33). Write down the time you noticed it.

1. **Stop it.** Stop the app, and close the way in:
   - a leaked password: change it in MongoDB and in the server's `.env` file
   - somebody on the server: stop the containers, but don't delete anything yet, because the logs show what happened
   - a leaked backup key: make a new key pair, put the new public key on the server, and delete the backups made with the old one after a new one has worked
2. **Find out what was reached.** Which data, how many people, since when.
3. **Judge the harm.** Names and match statistics are already public, so harm is unlikely. The history of who was injured, and visitors' addresses, are more sensitive.
4. **Tell the regulator** at [dataprotection.ie](https://www.dataprotection.ie), unless harm to people is unlikely. Don't wait until you know everything. Details can follow.
5. **Tell the people concerned** if the risk for them is high (Article 34).
6. **Write it down in any case:** what happened, what it affected, what you did, and why you did or didn't report it (Article 33(5)). Keep this outside the public repository.
7. **Repair it.** Restore a backup from before the damage, as in [the notes](../notes/milestone-9.md), and fix the cause before starting the app again.
