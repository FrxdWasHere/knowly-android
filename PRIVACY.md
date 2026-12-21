# Privacy

Knowly for Android is local-first.

## Local / demo study

- No account required. Local and demo study make no network requests:
  your decks, progress, and settings stay on your device in app-private
  storage.

## Optional account login

- The app declares the INTERNET permission for one purpose: optional
  sign-in to a Knowly account hosted on Supabase. Builds without the
  public client configuration compiled in cannot reach any backend, and
  no network request is made unless you explicitly use the account
  flow.
- When you sign up or sign in, your email and password are sent over
  HTTPS to Supabase Auth for authentication only. Passwords are never
  stored on the device. Session tokens are stored encrypted
  (Android Keystore) in app-private, no-backup storage.
- Signing in does not upload your local library. Sync and social
  features remain off until they ship with their own updated privacy
  statement.
- No analytics, no ads, no tracking SDKs, no crash-reporting service.
- No AI calls: nothing you study is sent to any model provider by this app.
- Export/backup files are created only when you ask, to a location you
  choose. Import reads only files you pick.
- Potato Mode and other device settings are device-local and are never
  included in backups or exports.

## Later releases

Sync (0.4) and social (0.5) will ship only with an updated version of
this document, a stable HTTPS privacy/support home, account deletion,
and private-by-default settings. Local study will remain fully usable
without an account.

## Contact

Privacy questions via GitHub Issues on this repository (see `SUPPORT.md`).
Do not post personal data or real backups in public issues.
