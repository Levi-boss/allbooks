# Changelog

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