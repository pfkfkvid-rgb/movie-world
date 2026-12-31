# Movie World (Android starter project)

This is a personal Android app starter project.

## Included
- TMDB movie search (titles, posters, overview, release year)
- Simple dark Movie World interface
- Video player using AndroidX Media3
- Download of a user-provided direct video URL into Android Downloads

## Important legal and technical limits
- TMDB supplies movie metadata and images, not movie files or streaming rights.
- The app does not scrape pirate sites or bypass paid services.
- Only paste a direct video URL that you own or are legally allowed to download.
- Download progress UI and background/resumable downloads are not yet implemented in this starter.
- Android apps cannot reliably block ads inside unrelated third-party apps.
- A TMDB token embedded in an APK can be extracted. This starter reads it from a local Gradle property so it is not committed to GitHub, but a production app should use a backend proxy or another secure design.

## Add your TMDB Read Access Token locally
Do NOT put the token in this repository or commit it.

On your build computer, add this line to the user-level Gradle properties file:
- Windows: `C:\\Users\\YOUR_USER\\.gradle\\gradle.properties`
- macOS/Linux: `~/.gradle/gradle.properties`

`MOVIEWORLD_TMDB_TOKEN=PASTE_YOUR_TOKEN_HERE`

The project also works without a token, but search will return no results.

## Build APK
1. Install Android Studio and Android SDK (API 35).
2. Open this folder in Android Studio.
3. Use JDK 17.
4. Wait for Gradle sync.
5. Select Build > Build Bundle(s) / APK(s) > Build APK(s).
6. Android Studio shows the APK location, normally `app/build/outputs/apk/debug/app-debug.apk`.

## GitHub
Upload the project files to your existing `movie-world` repository. Keep your local token out of GitHub.

## Build APK using only your phone (GitHub Actions)
1. Upload all files and folders from this project into your existing GitHub repository, keeping folder structure.
2. In GitHub repository, open Settings > Secrets and variables > Actions > New repository secret.
3. Secret name: `MOVIEWORLD_TMDB_TOKEN`; Secret value: your TMDB Read Access Token. Save it.
4. Open Actions tab > `Build Movie World APK` > Run workflow.
5. Wait for the green success check. Open the completed workflow run and download the `Movie-World-debug-APK` artifact.
6. Extract the downloaded ZIP and install `app-debug.apk` on your Android phone. Android may ask you to allow installs from that browser/file manager.

Security note: a token compiled into a client APK can still be extracted by a determined person. For a public release, use a small backend proxy rather than embedding a private token in the APK. Never commit the token to source files.
