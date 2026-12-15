# メモ（マルチデバイス対応メモアプリ）

Windows・Android・iPad のブラウザからホーム画面に追加して使う PWA。Supabase で端末間を同期し、オフラインでも動く。

- 公開URL: https://keen-axolotl-fc7dcc.netlify.app （main への push で Netlify が自動公開）
- 同期: Supabase（`config.js` に公開用の publishable key、テーブル定義は `schema.sql`）
- 構成: `index.html`（本体）、`sw.js`（オフライン用）、`manifest.webmanifest`、`icons/`
