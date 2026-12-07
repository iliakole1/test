# Working on the Notebook (branch `notebook`)

Not FoldKeys: this branch is a separate Android app. Read README.md for the map.

- The app is the web page in `app/src/main/assets/www`. Test it in Playwright
  at Fold 7 sizes before pushing: inner screen about 856x950 CSS px (spread),
  cover screen about 412x900 (single page). Drag the corners, not only tap.
- Text and ink are stored in page units (`--u` = page width / 100), so a page
  looks the same on both screens. Keep it that way.
- Release names: `notebook-latest` and `notebook-build-log`. Never `latest`
  (that is FoldKeys).
- Passing browser tests do not cover touch feel, the keyboard or fold events
  on the phone: say so when reporting.
