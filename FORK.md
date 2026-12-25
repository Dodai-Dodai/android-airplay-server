# この fork について

[jqssun/android-airplay-server](https://github.com/jqssun/android-airplay-server) の非公式の改造版です。
ライセンスは本家と同じ GPL-3.0 です。Apple とは関係ありません。

## 本家との違い（2026-12-25 から）

- Mac のミュージックから再生できる（FairPlay v2 と古い RAOP 接続）
  - `app/src/main/cpp/patches/UxPlay/0010-*.patch` と `app/src/main/cpp/uxplay_ext/`
  - 元のコード: Omar Roth 氏の [UxPlay の fairplay-v2 ブランチ](https://github.com/omarroth/UxPlay/tree/fairplay-v2)（各ファイル冒頭のライセンス表記に従う）
- 全画面の再生画面。土台は lykart 氏の [本家 PR 96](https://github.com/jqssun/android-airplay-server/pull/96)
- 時刻つきの歌詞。曲名・アーティスト・アルバム・長さを [LRCLIB](https://lrclib.net) に送って検索する（Settings の Lyrics でオフにできる）
- 実際に再生が始まったときだけ前面に出て、スリープ中のテレビも起こす
- armeabi-v7a だけをビルドする（`app/build.gradle.kts` の `allAbis`）

## 本家の更新

`.github/workflows/sync-upstream.yml` が毎日確認し、衝突せずビルドも通れば `main` に入れます。
だめなときは `main` を変えずに Issue を立てます。手元で取り込むとき:

    scripts/merge-upstream.sh

UxPlay 本体が ANNOUNCE に対応したら、`0010` のパッチと `uxplay_ext` は不要になります。

## テレビに入れる

    scripts/update-tv.sh <テレビのアドレス:ポート>

`local.properties` に `sdk.dir` と署名鍵（`storeFile`、`storePassword`、`keyAlias`、`keyPassword`）が要ります。
鍵はリポジトリに入れていません。鍵が変わると上書きできず、アプリの入れ直しになります。
