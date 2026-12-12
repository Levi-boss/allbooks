# Changelog

## 0.4.15 — 2026-12-12

- Home: once a custom catalog is added, catalogs become small tiles, 4 per row, instead of large cards
- Home: catalog logos are pulled from the catalog sites; when a site has none, a generated letter tile in the catalog's own colour is shown
- Feed grid: 3 covers per row instead of 2
- Settings: the Network and Data sections are collapsed under spoilers
- Settings: an About section with the version, source code, releases, privacy policy and license links

## 0.4.14 — 2026-12-11

- Fixed: an empty catalog section (Flibusta genres are currently served empty) showed a blank screen — it now explains itself and offers a retry
- Downloads: the connection is retried up to 3 times when connecting fails, instead of giving up after the first timeout

## 0.4.13 — 2026-12-11

- Reader: a thin progress strip with the page count instead of the slider; tap the strip and the slider slides out over the text, then hides again after the jump
- Reader: fullscreen — tapping the centre hides the top bar and the system bars, leaving only the text and the progress strip; the text stays below the camera cutout
- Fixed: the last line of a page was clipped in compact and normal line spacing — the rendered text height now matches the pagination exactly in every spacing mode
- Fixed: contents and footnote sheets had black text on the black night background — their text now follows the reader background

## 0.4.12 — 2026-12-11

- My Books: real covers from FB2 (coverpage) and EPUB (cover-image), cached as thumbnails; books without a cover keep the letter tile
- Fixed: the last line of a reader page was clipped by the progress slider when the page ended mid-paragraph; there is more space under the text now
- Fixed: reader top bar icons were black on black with a light app theme and the night reader background — they now follow the reader background
- Reader: softer text on Paper (#3D382F) and Sepia (#715A45)
- Settings: the AMOLED switch is hidden while the effective theme is light, where it did nothing
- Tests: 115 unit tests (was 108)

## 0.4.11 — 2026-12-11

- Design: brand colors or Material You — a new Colors switch in Settings; headings follow the chosen scheme instead of a fixed red
- Catalog feeds: the top bar shows the full feed title and collapses on scroll, with no duplicated heading below it
- "Continue reading" is an extended button with a book icon and a label instead of a round play button
- Book page: format chips are one tone, 48 dp tall, marked ✓ when downloaded and ⬇ when not (the old white-on-grey looked disabled)
- My Books: rows have a cover tile with the title's first letter, one main Read/Open button, and the rest of the actions in a ⋮ menu
- Reader: Paper and Sepia backgrounds next to day, night and E-Ink; an icon top bar that hides on tap; a progress slider instead of a tiny page counter; text settings — line spacing, margins, justified text, serif font
- Settings: grouped into cards (Interface, Reading and downloads, Network, Data) with segmented buttons and dropdowns instead of long radio lists
- Notifications: the permission is asked at first launch, right after the download-folder dialog, instead of waiting for the first subscription or download
- Docs: README features and all 10 screenshots refreshed for the new design
- Tests: 108 unit tests (was 105)

## 0.4.10 — 2026-12-04

- F-Droid: release builds are reproducible now — the version lives as literals in defaultConfig (so F-Droid reads it without running Gradle), the signature has no dependency-metadata block, and ART profiles are omitted, so the APK is byte-identical across machines
- Fixed: books served as application/octet-stream now take the format from the link URL, so they get the right file name and appear in My Books (was .octetstream and invisible)
- Fixed: gzip and bzip2 are no longer mistaken for ZIP, and Amazon ebooks map to .azw
- Fixed: a subscription keeps its auth host and updates are written atomically, so the stored password no longer gets lost
- Fixed: book formats rank above plain text again, and files saved under old names are found
- Icons: legacy PNG launcher icons for Android 7, plus localized store icons
- Tests: 105 unit tests (was 75) and 43 Python checks: OPDS parser coverage, subscription auth, octet-stream fallback

## 0.4.9 — 2026-12-04

- Fixed: FictionBook MIME types (application/x-fictionbook+xml, application/x-fictionbook+zip and friends) are now recognised as FB2, so such books get the .fb2 name and the FB2 download priority
- Fixed: a subscription preferring fb2 now matches FictionBook links too — the format filter compares the normalised format instead of a substring of the raw MIME type
- F-Droid: store descriptions, screenshots and changelogs are now in the repository (fastlane/metadata/android, en-US, uk, ru-RU) for the F-Droid listing
- Release: versionCode is a literal number in the build script now (appVersionCode = 409), checked at build time against the version name, so F-Droid can read it without running Gradle
- Tests: 75 unit tests (was 72)

## 0.4.8 — 2026-12-03

- Fixed: TXT books already saved as .plain now open in the built-in reader and appear in My Books. 0.4.7 only reported the extension as supported — the reader had no parser for it and My Books did not treat it as a book
- Reader: one format dispatcher (extension → parser) now serves both "is this format supported?" and the actual open, so a supported extension cannot exist without a working parser
- My Books: .plain files are listed and reported as text/plain when opened in another app
- My Books: downloaded cbz, cbr, zip, doc and docx files are listed too and open in an external app
- Release: versionCode is derived from the version name now (major * 10000 + minor * 100 + patch; 0.4.8 is 408) instead of GITHUB_RUN_NUMBER, so a local build installs over a release and every release is higher than the last
- Tests: 72 unit tests (was 59): legacy .plain parsing, the extension → parser invariant, and the My Books listing for .plain and external formats; plus a release check that versionName, versionCode and CHANGELOG agree

## 0.4.7 — 2026-12-03

- Backup: a partial import now names exactly what was not saved (catalogs, subscriptions or both), in every language
- Downloads: the log shows the real transport (okhttp / dm / saf) after foreign-host credentials are dropped
- Release verification: re-running it keeps every heading level after "Verify the APK" (### subsections were wiped before)
- Fixed: TXT books served as text/plain are saved as .txt and open in the built-in reader (was .plain); MIME parameters and case no longer leak into file names. Files already saved as .plain also open now
- Tests: SOCKS5 proxy credentials are only answered to SOCKS requests (SEC-06); 59 unit tests (was 54)

## 0.4.6 — 2026-12-03

- Fixed: with a broken keystore, starting or retrying an authenticated download no longer wipes the stored encrypted password from the downloads database — an empty password now keeps the old cipher (Downloads.resolvePassEncrypted). Saving an unchanged encrypted password already kept it (SecretBox.seal); a new password without a working keystore still fails closed
- Docs: README and Privacy Policy rewritten from the implementation (downloads routing, fork PR artifacts, project tree; local data, encrypted passwords, JSON backup without passwords, DoH, HTTP risks)
- Tests: 54 unit tests (was 51)

## 0.4.5 — 2026-12-01

- Security: downloads with a login/password no longer go through the system DownloadManager — on redirect it forwards the Authorization header to a foreign host. Authenticated downloads now always use OkHttp, which strips Authorization on cross-host redirect; downloads without a password still use DownloadManager
- Release verification: the post-publish APK check no longer fails — it used setup-android, which tries to install the obsolete "tools" package; apksigner now comes from the runner's preinstalled build-tools
- Tests: 51 unit tests (was 48): authenticated downloads route to OkHttp

## 0.4.4 — 2026-12-01

- Passwords: an unchanged catalog or subscription password is no longer re-encrypted — if the keystore is broken, one old password no longer blocks saving the rest; a new or changed password still fails closed and is never written in plaintext
- Subscriptions: if saving fails, the background check no longer repeats notifications and auto-downloads for the same books; the Subscriptions screen updates only after a successful save, and the edit dialog stays open on failure
- Settings: toggling theme, grid or folder no longer re-encrypts an unchanged proxy password, so the password error toast is gone
- Downloads: the size limit now depends on the format — 64 MB for the built-in reader (fb2, fb2.zip, epub, txt), 1 GB for the rest (PDF, DJVU, CBZ, MOBI…); a file over the limit no longer offers a retry that is bound to fail, and the error shows the limit
- Backup: a partial import is reported as partial — catalogs or subscriptions that could not be saved are named, the rest is still imported
- Debug build installs next to the release (package app.allbooks.debug, label "BookMriya debug"); the release keeps app.allbooks, so updates are unaffected
- Release APK is now signed with v2 and v3 signature schemes (same key, no rotation); CI verifies both schemes and the release certificate, and appends the APK's SHA-256 to the release notes after publishing
- Tests: 48 unit tests (was 34): unchanged-password seal, per-format download limits, partial backup import

## 0.4.3 — 2026-12-01

- Security: if the keystore is unavailable, a catalog or subscription password is no longer saved in plaintext — encryption now fails closed and the app reports "Password not saved: key storage unavailable"
- Security: OkHttp downloads are capped at 64 MB (checked before the download starts and while it runs; a partial file is deleted). DownloadManager downloads are not capped — Android has no API for that
- Security: debug builds now use the standard debug key; the release key signs only release builds. CI verifies the release APK against the release fingerprint and requires the debug APK to be signed with a different key
- My Books: two quick refreshes no longer race (the old task no longer clears the loading indicator)
- Subscriptions: the background check now waits up to 60 minutes for active downloads (was 10)
- Tests: 34 unit tests (was 31): SecretBox fails closed without a keystore, download size limit

## 0.4.2 — 2026-11-30

- Security: catalog login/password is now sent only to the catalog's own host (feed loads, author/series pages, "Next", global search, subscription baseline); a link to a foreign host no longer receives them
- HTTP proxy: a wrong proxy password now ends with 407 instead of looping with "Too many follow-up requests"
- Files: downloads are named "Title - Author.fmt", so different books with the same title no longer share one file and one Read button; old "Title.fmt" files are still recognised when the author in the file metadata matches (old TXT downloads have no metadata: no Read button in the book card, they stay in My Books)
- DownloadManager downloads: names are no longer shown percent-encoded, the same book is no longer listed twice on Android 10 and below, and Read finds the file
- Deleting one SAF book no longer deletes same-named books ("Name (1).fb2"): the file is matched by its document URI
- Download folder name is cleaned the same way in Settings, on first run and in My Books, so books saved under a raw name like "Книги/Фантастика" are found
- Android 13+: download notifications check the notification permission before posting
- Reader (paged mode): a long paragraph is split across pages (before, its bottom was unreachable); the page is no longer reset to the first one on Back or when switching mode
- Reader (EPUB): text after a nested block (<div>Before<p>…</p>After</div>) is no longer lost; chapters without a file extension open; OPF files with the opf: prefix open; EPUB and FB2 in UTF-16 open
- Reader: the built-in reader opens only FB2, EPUB and TXT; PDF, DJVU and MOBI go to an external app
- Subscriptions: a double tap on "+" no longer creates a duplicate subscription or crashes; unsubscribing no longer brings back subscriptions deleted on the Subscriptions screen
- Subscriptions: opening one uses its own login/password (before: 401 without a login dialog); book ids containing commas (Atom tag: URIs) are stored correctly, so old subscriptions may show their books as NEW once
- Catalogs: author/series opened from global search or Favourites keeps the book's own catalog (and its password); clearing the global-search field cancels the running search
- Backup: after an import, editing a catalog no longer wipes the imported ones; imported reader page positions (page_*) are restored
- Book card: updates after a download finishes (Read appears, the downloaded format is marked); file lists are read off the main thread (no freeze on slow SAF providers)
- Reader (scroll mode): the position is now saved while reading (before, only on exit, so minimising the app could lose progress); the feed scroll position is saved under its own page (before, under the next page's id)
- Subscriptions: the background check now waits for auto-downloads to finish (before, the job could end mid-download); notifications count only books found in this run
- "Open in…" now lists third-party readers on Android 11+ (added <queries> for VIEW)
- Catalog dialog: the HTTP password warning now shows even when a proxy is on
- My Books: two quick refreshes no longer race; paged-mode tap targets use the current page count after a font change
- Tests: 31 unit tests (was 15): file names, paragraph splitting, UTF-16, EPUB prefixes and no-extension chapters, subscription ids, proxy auth, credential host check, http password warning

## 0.4.1 — 2026-11-30

- Reader: series name now shows on the book page even when the series title has no quotes
- Subscriptions: preferred format "txt" now matches TXT links (type text/plain); before it silently fell back to fb2
- Tests: 15 unit tests (was 6) — subscription filters, download folder name, entry metadata

## 0.4.0 — 2026-11-30

- Reader: paged mode — swipe, tap on screen edges or volume keys turn pages; page indicator "N / M"; position saved per page; scrolling is still the default
- Reader top bar: tight button padding, so the book title fits and Contents no longer touches Back
- Reader: FB2 chapter titles now appear in Contents (before, only "***" scene breaks were listed)
- CI: unit tests run on every push and pull request (testDebugUnitTest)

## 0.3.0 — 2026-11-30

- Downloads are now stored in Room (was: SharedPreferences): the list survives restarts, interrupted downloads show as Error on next launch, deleted downloads don't come back
- Subscriptions: keyword filters, preferred format (fb2/epub/txt), auto-download of fresh books (max 5 per check, Wi-Fi only)
- Reader: FB2 footnotes — tappable markers open the note in a bottom sheet; E-Ink mode (white background, black text)
- Subscriptions: known book ids accumulate (an incomplete server reply no longer marks books as new again); notifications only about books found in this run; login/password are sent only to the catalog's own host
- Scheduler no longer resets its daily window on every app launch; turning off new-book notifications no longer stops the check, NEW badges and auto-download
- Code: MainActivity split into separate files (1791 → 1020 lines)

## 0.2.0 — 2026-11-28

- HTTP cleartext allowed for all hosts (was: only flibusta.is)
- My Books: fixed metadata for titles/authors with «&»; FB2 shows the first author; EPUB chapters with percent-encoded hrefs are no longer skipped
- Reader: bounded archive reads (EPUB 16 MB per entry, FB2/TXT 48 MB); EPUB metadata reads bounded to 4 MB
- Reader: bookmarks and positions keyed by file name + size, with migration of old keys
- Backup: import no longer changes proxy settings; the download folder from a copy goes through the shared folder-name cleaning
- Metadata cache is pruned for deleted books, and only when the book list is non-empty
- CI: Gradle wrapper validation step
- Release build with R8 (minify + shrink resources), signed with the same key — the release APK is ~1.4 MB
- Note: the reader parser changed after 0.1.0, so saved positions and bookmarks from 0.1.0 may point at a different block — re-set them if a position looks wrong

## 0.1.0 — 2026-11-26

- OPDS catalogs: Flibusta, CoolLib, unglue.it, custom catalogs (optional Basic Auth)
- Downloads (DownloadManager / SAF / OkHttp with proxy and DoH), My Books, built-in FB2/EPUB/TXT reader
- Subscriptions with daily check and accumulating NEW badges, global search, cover grid
- Material You themes, Ukrainian / English / Russian UI, AppLog with Share logs
- HTTP cleartext allowed only for flibusta.is; catalog passwords encrypted (SecretBox)

Not yet: sync.