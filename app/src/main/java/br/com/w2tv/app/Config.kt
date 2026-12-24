package br.com.w2tv.app

object Config {
    const val CHANNEL_ID = "UCInt-DBgnmwsgPp3A5VtGWA"
    // Se estiver ao vivo quando o app abrir, já entra direto na transmissão.
    const val AUTO_OPEN_LIVE = true
    // Animação de abertura (logo + bolinhas + onda amarela). Qualquer tecla pula.
    const val INTRO_ENABLED = true
    // Som da abertura (impacto grave + brilho, sincronizado com a animação).
    const val INTRO_SOUND = true

    // Intervalo para checar se a live começou, com o app aberto.
    const val LIVE_CHECK_MS = 60_000L

    // Alerta de live: aviso dentro do app (com som) quando a transmissão começa com o app aberto.
    const val LIVE_ALERT_IN_APP = true
    const val LIVE_ALERT_SOUND = true
    // Notificação em segundo plano. O Android só deixa checar a cada 15 min ou mais.
    const val LIVE_NOTIFICATIONS = true
    const val LIVE_JOB_INTERVAL_MS = 15 * 60 * 1000L
    const val LIVE_ALARM_MS = 5 * 60 * 1000L // aviso de live em segundo plano a cada ~5 min

    /** Chave da YouTube Data API (vem do segredo YT_API_KEY no build). Vazia = usa o plano B. */
    val YT_API_KEY: String get() = BuildConfig.YT_API_KEY

    /** Quanto tempo (horas) o Top 10 fica guardado antes de consultar de novo. */
    const val TOP_CACHE_HOURS = 6L

    /** Vídeos com até esta duração (segundos) são tratados como Shorts e saem das listas (só com a API). */
    const val SHORTS_MAX_SEC = 180 // até 3 min = Short (vai para a fileira Shorts, não para os Últimos vídeos)

    /** "Últimos Vídeos": quantos vídeos aparecem de cada vez (a seta ">" carrega mais). */
    const val RECENT_PAGE = 10

    /** "Últimos Vídeos": quantos uploads o app busca pela API (limite total da seta). */
    const val RECENT_FETCH = 100

    /** Repositório do GitHub onde o APK é publicado (usado pela atualização dentro do app). */
    const val UPDATE_REPO = "w2mov/w2tv-android"

    // Programas: cada playlist vira uma fileira na tela inicial.
    // ID = valor depois de "list=" no endereço da playlist. Deixe "" para ocultar.
    // Se uma playlist falhar ou estiver vazia, a fileira simplesmente não aparece.
    val PLAYLISTS: List<Pair<String, String>> = listOf(
        "W2CAST" to "PLX_YZKICimhZsQBe8NkSSe9U_kAvvVZTs",
        "Panorama 360" to "PLRr0bTsi6Tcs",
        "W2 Investigação" to "PLfarF31yqk9E",
        "Entrevistas" to "PLX_YZKICimhatqa4HZ05o1CkqtsZ3i74g"
    )

    // Texto da tela de cada programa (edite à vontade). Chave = nome acima.
    val DESCRIPTIONS: Map<String, String> = mapOf(
        "W2CAST" to "O podcast da W2TV. Bate-papo sobre política, cultura e empreendedorismo.",
        "Panorama 360" to "Programa semanal de análise política e notícias, ao vivo no YouTube.",
        "W2 Investigação" to "Os vídeos do programa W2 Investigação, direto do canal W2TV.",
        "Entrevistas" to "As entrevistas exclusivas do canal W2TV."
    )
}
