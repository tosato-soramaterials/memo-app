# 流し聞き（Android ネイティブ版）

Web 版（`listening/`）と同じ番組・チャンネルを、Android の再生サービスで流すアプリ。ホーム画面ウィジェット付き。

- ウィジェット: チャンネル（おまかせ／ニュースまとめ／関連ニュース）と時間を押して切り替え、前へ・再生／一時停止・次へ・停止
- 画面オフ・ほかのアプリ使用中も再生。イヤホン（1回＝再生／一時停止、2回＝次へ、3回＝前へ）・ロック画面・通知から操作
- 番組データは Web 版と同じ中継 `https://keen-axolotl-fc7dcc.netlify.app/api/feed` から取る（Web 版の PR をマージして公開しておく必要がある）
- 聴いた位置・記録は端末内。Web 版とは共有しない

## ビルドと配布
`android/` を変更して push すると GitHub Actions（`.github/workflows/android.yml`）が APK を作り、
リリース `android-latest` に `nagashigiki.apk` を置く。スマホでダウンロードしてインストールする。
