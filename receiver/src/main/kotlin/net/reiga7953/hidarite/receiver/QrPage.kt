package net.reiga7953.hidarite.receiver

import io.nayuki.qrcodegen.QrCode

/**
 * 接続用 URL の QR コードを並べたページ。PC のブラウザで開いて、iPad のカメラで読み取ってもらう。
 * URL にはトークンが入るので、このページは受信アプリを動かしている PC からしか開けないようにする（Server.kt）。
 */
object QrPage {
    /** QR コードを SVG にする。border は周りの余白（モジュール数）。 */
    fun svg(text: String, border: Int = 4): String {
        val qr = QrCode.encodeText(text, QrCode.Ecc.MEDIUM)
        val size = qr.size + border * 2
        val path = StringBuilder()
        for (y in 0 until qr.size) {
            for (x in 0 until qr.size) {
                if (qr.getModule(x, y)) path.append("M${x + border},${y + border}h1v1h-1z")
            }
        }
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 $size $size\" shape-rendering=\"crispEdges\">" +
            "<rect width=\"$size\" height=\"$size\" fill=\"#fff\"/>" +
            "<path fill=\"#000\" d=\"$path\"/>" +
            "</svg>"
    }

    fun html(urls: List<ConnectionUrl>): String {
        val cards = if (urls.isEmpty()) {
            "<p class=\"empty\">この PC のネットワークが見つかりませんでした。Wi-Fi か有線 LAN につながっているか確認してください。</p>"
        } else {
            urls.mapIndexed { index, u ->
                val note = if (index == 0) "<span class=\"badge\">おすすめ</span>" else ""
                """
                <section class="card">
                  <div class="qr">${svg(u.url)}</div>
                  <h2>${escape(u.interfaceName)} $note</h2>
                  <p class="url">${escape(u.url)}</p>
                </section>
                """.trimIndent()
            }.joinToString("\n")
        }
        return """
            <!doctype html>
            <html lang="ja">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>hidarite に接続</title>
              <style>
                :root { color-scheme: dark; }
                body { margin: 0; padding: 32px; background: #111318; color: #e8eaf0;
                       font-family: system-ui, "Yu Gothic UI", "Hiragino Sans", sans-serif; }
                h1 { font-size: 22px; margin: 0 0 8px; }
                .lead { color: #8b90a0; margin: 0 0 24px; }
                .cards { display: flex; flex-wrap: wrap; gap: 24px; }
                .card { background: rgba(255,255,255,0.06); border: 1px solid rgba(255,255,255,0.16);
                        border-radius: 20px; padding: 20px; width: 320px; }
                .qr svg { width: 100%; height: auto; border-radius: 12px; display: block; }
                h2 { font-size: 15px; margin: 14px 0 4px; }
                .badge { font-size: 11px; background: #4ade80; color: #111318; border-radius: 6px;
                         padding: 2px 6px; margin-left: 6px; vertical-align: middle; }
                .url { font-family: ui-monospace, Consolas, monospace; font-size: 12px; color: #8b90a0;
                       word-break: break-all; margin: 0; }
                .empty { color: #f87171; }
              </style>
            </head>
            <body>
              <h1>iPad のカメラで読み取って接続</h1>
              <p class="lead">iPad と PC を同じ Wi-Fi につないでから読み取ってください。読み取れたら Safari の共有メニューから「ホーム画面に追加」すると、次からはそこから開けます。</p>
              <div class="cards">
              $cards
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun escape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
