# 英語流し聞き（PWA）

ビジネス・スタートアップ・宇宙・安全保障・電波技術などの英語ポッドキャストと YouTube を番組単位で自動で集め、
「いま聴ける時間・レベル・トピック・新しさ」を選んでランダムに流すリスニングアプリ。

- 公開URL: https://keen-axolotl-fc7dcc.netlify.app/listening/ （main への push で Netlify が自動公開）
- 番組の取得は Netlify Function（`netlify/functions/feed.mjs`、URL は `/api/feed`）が中継する。ブラウザから直接 RSS を読めない（CORS）ため
- 聴いた位置・記録・番組リストは端末内（IndexedDB）に保存。「番組」タブの「記録を書き出す／読み込む」で端末間を移せる

## チャンネル
- おまかせ（ランダム）: 時間・レベル・トピック・新しさで選んでランダム再生
- 今日のニュースまとめ: NPR News Now、Marketplace Morning Report、WSJ Tech News Briefing、T-Minus Space-Cyber Briefing、Equity（TechCrunch）、BBC Global News、Defense & Aerospace Report、The Indicator、BBC Business Daily の最新回（3日以内）を、この順に1本ずつ流す
- 関連ニュース: 最近2週間の全番組から、選んだトピックのキーワード（space, satellite, defense, radar, spectrum, startup など）がタイトル・説明に入った回を選ぶ。「番組」タブで追加キーワードを入れられる

## スマホ・iPad で使う
- Android は Chrome、iPhone / iPad は Safari で開き、「ホーム画面に追加」する（初回は画面に案内が出る）
- ポッドキャストは画面を消しても再生が続き、ロック画面から再生・停止・10秒戻し・30秒送り・次へが使える
- イヤホン・ヘッドホン・ロック画面から 再生／一時停止・次へ・前へ（直前の音源のその位置に戻る。履歴がなければ15秒戻し）・10秒戻し・30秒送り が使える
- 一時停止中は無音を小さく流し続けて、Android の Chrome が再生セッションを手放さないようにしている（30分で解除）。イヤホンの再生ボタンで再開できるのはそのため
- YouTube は画面を消すと止まる（YouTube 側の仕様）ため、ランダム再生には既定で混ぜない。「番組」タブの設定で混ぜることもできる
- 画面オフ中にタイマーが間引かれても、聴いた時間は実時間で数えて、指定時間で止まる

## しくみ
- 番組ごとに新しい回 60本＋全期間から均等に過去回 60本を取り込み、6時間ごとに更新
- 「5分」など時間を選ぶと、その時間内に収まる回を優先して選ぶ。収まる回がない番組は、長い回の途中から流して時間で自動フェードアウト
- 途中で止めた回は次回その位置から。「ミックス」は新着（90日以内）と過去回を半々で
- 最初から入っている番組の多くは番組名で Apple Podcasts を検索して RSS を見つける。違う番組になっていたら削除して「番組を追加」から選び直す

## 更新のしかた
`index.html` などを編集したら `sw.js` の `CACHE` の版（例: `listening-v1`）を一つ上げる。
