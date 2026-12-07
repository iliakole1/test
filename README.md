# Notebook

A notebook for the Galaxy Z Fold 7 that behaves like a book.

- **Folded** (cover screen): the closed book. Tap the cover to open it to the
  latest page and read or write one side at a time.
- **Unfolded**: an open book with the spine on the crease. Opening it riffles
  through to the latest page. Turn a page by dragging or tapping its corner;
  the leaf goes over the spine and its back lands on the left.
- Every page has two sides. Each side holds typed text in a handwritten font,
  quill-style ink drawn on top, and optionally a map from the map editor.

## Map

- `app/src/main/assets/www/` — the notebook (plain HTML/CSS/JS, no build step).
  `app.js` explains the book model and the page curl at the top.
- `app/src/main/assets/www/map-editor.html` — copied from DnD-tools
  (`apps/codex/public/map-editor.html`); the notebook talks to it with the
  same `map-editor:*` messages the codex uses.
- `app/src/main/java/.../MainActivity.java` — a WebView that serves the assets
  from `https://appassets.androidplatform.net/` so storage and postMessage
  have a real origin.

## Build

Every push to this branch builds `Notebook.apk` on GitHub Actions and attaches
it to the `notebook-latest` release. On the phone, open the release and tap the
APK. FoldKeys (branch `foldkeys`) publishes to `latest`; keep the names apart.

To try the notebook in a browser: serve `app/src/main/assets/www` (e.g.
`python3 -m http.server`) and open it at a width above 560px for the spread,
below for the cover screen.

## Credits

Fonts under the SIL Open Font License (`fonts/OFL.txt`). Paper and leather
textures, page sounds and the page curl come from DnD-tools.
