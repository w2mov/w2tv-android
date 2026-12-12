package br.com.w2tv.app

object Config {
    const val CHANNEL_ID = "UCInt-DBgnmwsgPp3A5VtGWA"
    // Se estiver ao vivo quando o app abrir, já entra direto na transmissão.
    const val AUTO_OPEN_LIVE = true
    // Intervalo para checar se a live começou, com o app aberto.
    const val LIVE_CHECK_MS = 60_000L

    // Programas: cada playlist vira uma fileira na tela inicial.
    // ID = valor depois de "list=" no endereço da playlist. Deixe "" para ocultar.
    // Se uma playlist falhar ou estiver vazia, a fileira simplesmente não aparece.
    val PLAYLISTS: List<Pair<String, String>> = listOf(
        "W2CAST" to "PLX_YZKICimhZsQBe8NkSSe9U_kAvvVZTs",
        "Panorama 360" to "PLRr0bTsi6Tcs",
        "W2 Investigação" to "PLfarF31yqk9E",
        "Entrevistas" to "PLX_YZKICimhatqa4HZ05o1CkqtsZ3i74g"
    )
}
