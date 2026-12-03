# Privacy Policy

BookMriya is an OPDS client for Android. It has no user accounts and sends nothing to the developer. There is no analytics, no ads, and no tracking.

## What is stored on your device

- Your catalogs: name, address (URL), and login. Catalog passwords are stored encrypted with a key from the Android Keystore; a new password is never written in plain text.
- Your subscriptions: type, name, address, known and new book IDs, last check time, login, keyword and format filters, auto-download setting, and the catalog host the login belongs to. Subscription passwords are stored encrypted the same way.
- Your settings, including proxy host, port, and login. The proxy password is stored encrypted the same way.
- Your favourites, reading positions, and bookmarks.
- Your downloads: a local database (`bookmriya.db`) with the title, file name, address, folder, login, and the encrypted password needed to resume a download. Passwords are decrypted only in memory when a download is retried.
- The books you download, in `Downloads/BookMriya/` or in a folder you pick (Storage Access Framework). When you open a book with an external reader, the file is shared with that reader only, through the system file provider.
- Cover images cached on the device by the image library (Coil).
- System backup of the app is disabled (`allowBackup=false`), so Android does not copy the app's data to a system backup.

## What is sent to servers

The app connects only to the OPDS catalogs you choose (Flibusta, CoolLib, and unglue.it by default, or your own). A request carries:

- the catalog, feed, book, or cover address you opened;
- the `User-Agent` header `BookMriya/2.0 (Android)`;
- your catalog login and password (HTTP Basic) — only to that catalog's own host, never to another host it redirects to. Authorized downloads go through OkHttp, which also strips the authorization header if a redirect leaves the catalog's host;
- with a proxy enabled, traffic goes through the proxy you configured (HTTP or SOCKS5); the proxy login is sent only to the proxy;
- with DNS over HTTPS enabled, DNS queries go to Cloudflare (`https://cloudflare-dns.com/dns-query`). DoH is ignored when a SOCKS5 proxy is enabled, so that domain names are resolved through the proxy instead — this keeps `.onion` addresses working through Tor/Orbot.

Subscriptions are checked in the background once a day: the app contacts the subscription's catalog address to look for new books. Unauthorized downloads without a proxy and without DoH may be handled by the Android system DownloadManager instead of the app.

Nothing is sent to the developer, and no other service receives your data from the app.

## Diagnostic log

The app keeps a diagnostic log of the last ~300 lines in memory (also mirrored to logcat): request addresses, HTTP statuses, and technical errors. It is written not to include passwords, logins, or tokens — but check the log yourself before sending it to anyone ("Share logs" in Settings): an address you typed yourself could contain credentials, and an error message could quote part of a request.

## Backups (JSON export/import)

Export creates a JSON file with your settings, catalogs, subscriptions, favourites, and reading positions/bookmarks. The file contains logins and catalog addresses, but no passwords — passwords are not exported, so after importing a backup on any device you need to enter your catalog and proxy passwords again. The file is saved where you choose; keep it as you would any file with your catalog addresses and logins in it.

## HTTP and HTTPS

Many OPDS catalogs still use plain HTTP, so the app allows it for all hosts. HTTP traffic is not encrypted in transit: anyone on the network path (for example, on public Wi-Fi) can observe or modify it, including a login and password sent to an HTTP catalog. Where a catalog offers HTTPS, prefer it. The app does not change this behaviour: disabling HTTP would break catalogs that only work over HTTP.

## Contact

Questions and issues: via GitHub Issues.
