# 信号オーバーレイ

高度化PICS（歩行者等支援情報通信システム）の交差点が流している、歩行者用信号のBLE電波を受信して、
画面の隅に「信号の色」と「残りの目盛り（8段階）」を小さく重ねて表示するAndroidアプリです。
タッチは下のアプリにそのまま通るので、動画アプリなどの操作を邪魔しません。

- 受信専用です。電波を送ったり変えたりはしません。
- 表示は目安です。実際の信号を見て運転・横断してください。走行中に運転者が画面を注視しないでください。
- 電波の読み解き方は [ble-pics-viewer](https://github.com/yumu19/ble-pics-viewer)（MIT License, Copyright (c) 2025 Tsubasa Yumura）を参考にしています。

## 入れ方
[Releases](../../releases/latest) の `pics-overlay.apk` をダウンロードしてインストールします。

## 作り方
`main` にpushすると、GitHub ActionsでAPKを作ってReleasesに置きます。
