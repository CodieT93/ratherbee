# Uploading to Google Play from the command line

`scripts/play-upload.py` builds the signed AAB (`bundlePlayRelease`) and uploads it to a Play track through the Google Play Developer API. Declarations, content rating and sending for review are still done in Play Console.

## One-off setup

1. Google Cloud console: create (or pick) a project, enable **Google Play Android Developer API**.
2. IAM and Admin, Service accounts: create one (for example `play-upload`), then Keys, Add key, JSON. Download it.
3. Save the key as `~/.config/ratherbee/play-service-account.json` (or point `PLAY_SERVICE_ACCOUNT_JSON` at it). `chmod 600` it.
4. Play Console, **Users and permissions**, Invite new users: use the service account's email, and grant the Ratherbee app **Release to testing tracks** (plus **Release apps to production** if you want production). It can take a few minutes to start working.

## Use

    scripts/play-upload.py --bump --notes "What changed"   # new version, build, upload to Closed testing - Alpha
    scripts/play-upload.py --draft                         # upload as a draft release

Use `--draft` if the API says only draft releases can be created while the app has never been published. A version code can only be uploaded once, so use `--bump` for each new upload.

## Current setup (2026-12-18)

- Google Cloud project `ratherbee-play-97361`, Play Android Developer API enabled.
- Service account `play-upload@ratherbee-play-97361.iam.gserviceaccount.com`, key at `~/.config/ratherbee/play-service-account.json` (mode 600, not in git).
- Key works (Google accepts it). The Play API returns 403 until this email is invited in Play Console, Users and permissions, with "Release to testing tracks" on Ratherbee.
