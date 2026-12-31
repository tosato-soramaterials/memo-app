# メモ（マルチデバイス対応メモアプリ）

Windows・Android・iPad のブラウザからホーム画面に追加して使う PWA。Supabase で端末間を同期し、オフラインでも動く。

- 公開URL: https://keen-axolotl-fc7dcc.netlify.app （main への push で Netlify が自動公開）
- 同期: Supabase（`config.js` に公開用の publishable key、テーブル定義は `schema.sql`）
- 構成: `index.html`（本体）、`sw.js`（オフライン用）、`manifest.webmanifest`、`icons/`

## 更新のしかた
1. `index.html` などを編集し、`sw.js` の `CACHE` の版（例: `memo-v7`）を一つ上げる
2. main に push すると Netlify が自動で公開する。各端末はアプリを開き直すと新版になる

## 同じサイトにある別アプリ
- `listening/` 英語流し聞き（https://keen-axolotl-fc7dcc.netlify.app/listening/）。番組の取得に `netlify/functions/feed.mjs` を使う
