package br.com.w2tv.app

object Config {
    const val CHANNEL_ID = "UCInt-DBgnmwsgPp3A5VtGWA"
    // Se estiver ao vivo quando o app abrir, já entra direto na transmissão.
    const val AUTO_OPEN_LIVE = true
    // Intervalo para checar se a live começou, com o app aberto.
    const val LIVE_CHECK_MS = 60_000L
}
