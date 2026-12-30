# Releases

Only for the owner. A merge into `main` with a **new version** in `app/build.gradle.kts` does everything: tests, Google Play, and a release
on GitHub with the APK. A merge without a new version publishes nothing.

## A new version

1. In the pull request raise `versionName` and `versionCode`, and write what is new in all languages in
   [play/whatsnew/](../play/whatsnew) (at most 500 characters each).
2. Merge. Under **Actions**, **release** you see how it goes.
3. Something failed? Start it again: it goes on where it stopped.

## Who gets it

| `PLAY_TRACK` on GitHub | Goes to |
|---|---|
| not set | nobody, nothing is published |
| `alpha` | the closed test |
| `production` | everybody, after the review by Google |

    gh variable set PLAY_TRACK --body alpha

The release on GitHub is public in all cases.

## Set up once

1. **App:** create it in the [Play Console](https://play.google.com/console) with the texts of [play/listing.md](../play/listing.md). German, French
   and Italian are beside it and can follow later: release notes go only to Google in the languages of the entry.
2. **Signing key:** before the first upload, give Google an encrypted copy of `release.jks`. Then the app on Google Play and on GitHub is the
   same for a phone. Leave **Automatic protection** off: it can send people with the APK from GitHub to Google Play.
3. **First upload:** `scripts/bundle.sh` builds and signs the bundle. Upload it by hand to the closed test. Google wants this once.
4. **Google Cloud:** a project with a service account that only this workflow on `main` can use (below). Invite it in the Play Console under
   **Users and permissions**, only for this app: **Release apps to testing tracks**, later also the right for production.
5. **GitHub:** the environment `play`, open only for `main`, with the secrets `UPLOAD_KEY` (`upload.jks` as base64) and `UPLOAD_PASSWORD`. The
   variables `PLAY_PROVIDER` and `PLAY_ACCOUNT` come from step 4. At the end set `PLAY_TRACK`.

In the Cloud Shell, with the ID of the project:

```bash
PROJECT=my-project
gcloud config set project "$PROJECT"
gcloud services enable androidpublisher.googleapis.com iam.googleapis.com iamcredentials.googleapis.com sts.googleapis.com
gcloud iam service-accounts create ridebutler-release
gcloud iam workload-identity-pools create github --location=global
gcloud iam workload-identity-pools providers create-oidc ridebutler --location=global --workload-identity-pool=github \
  --issuer-uri=https://token.actions.githubusercontent.com \
  --attribute-mapping="google.subject=assertion.sub,attribute.repository_id=assertion.repository_id" \
  --attribute-condition="assertion.repository_id=='1514805770' && assertion.ref=='refs/heads/main' && assertion.environment=='play'"
POOL=$(gcloud iam workload-identity-pools describe github --location=global --format="value(name)")
gcloud iam service-accounts add-iam-policy-binding "ridebutler-release@$PROJECT.iam.gserviceaccount.com" \
  --role=roles/iam.workloadIdentityUser --member="principalSet://iam.googleapis.com/$POOL/attribute.repository_id/1514805770"
echo "PLAY_PROVIDER=$POOL/providers/ridebutler"
echo "PLAY_ACCOUNT=ridebutler-release@$PROJECT.iam.gserviceaccount.com"
```

## Keys

| File in `~/.config/ridebutler-signing` | Lost or stolen? |
|---|---|
| `release.jks`, `password` | Signs the app. Never on GitHub. Keep a backup |
| `upload.jks`, `upload-password` | Only proves to Google who uploads. Ask Google for a new one in the Play Console |
