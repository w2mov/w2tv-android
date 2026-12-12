# W2TV Android TV — Beta 0.2

Aplicativo Android TV / Google TV com navegação por controle remoto e catálogo automático do canal YouTube `@w2cast`.

## Organização em três áreas

1. **Ao Vivo** — destaque com atalho para `https://www.youtube.com/@w2cast/live`.
2. **Programas** — reúne os vídeos identificados por playlists cadastradas e, como alternativa, por palavras-chave no título: W2CAST, Panorama 360, W2 Investigação e Entrevistas.
3. **Últimos Vídeos** — publicações recentes do canal.

A tela mantém apenas essas três áreas. Os nomes dos programas aparecem como identificação nos cards, não como categorias adicionais.

## Como a busca funciona

- Ao abrir a tela inicial, o app resolve o identificador permanente do canal a partir do handle `@w2cast`, consultando a página pública do canal.
- Em seguida lê o feed RSS público do YouTube (`feeds/videos.xml`) para obter vídeos recentes, títulos, datas e IDs. Não precisa de chave da YouTube Data API.
- Para cada playlist cadastrada, lê também o feed RSS da playlist. Esses vídeos têm prioridade na identificação do programa.
- Vídeos do feed geral que não estejam nas playlists são classificados por palavras-chave no título.
- Os cards usam miniaturas públicas `i.ytimg.com` e abrem o vídeo correspondente no YouTube ao selecionar.
- O botão **ATUALIZAR** força uma nova leitura.

## Cadastrar as playlists oficiais (recomendado)

Abra `app/src/main/java/br/com/w2tv/beta/MainActivity.kt` e localize: 

```kotlin
private val playlists = linkedMapOf(
    "W2CAST" to "",
    "Panorama 360" to "",
    "W2 Investigação" to "",
    "Entrevistas" to ""
)
```

Em cada campo vazio, coloque o ID da playlist do YouTube. Para encontrar: abra a playlist no YouTube e copie o valor depois de `list=` no endereço. Exemplo ilustrativo: em `youtube.com/playlist?list=PLxxxxxxxx`, o ID é `PLxxxxxxxx`. Não use o ID de um vídeo.

Se uma playlist ainda não existir, deixe o campo vazio: a identificação por título continuará funcionando. Os termos de classificação podem ser ajustados na função `classify()`.

## Limitações importantes desta beta

- Os feeds RSS públicos do YouTube não substituem a YouTube Data API: a quantidade e a disponibilidade de itens são controladas pelo YouTube.
- A detecção de programas por título depende de palavras-chave; títulos sem esses termos podem aparecer apenas em **Últimos Vídeos**.
- A área Ao Vivo abre a página de transmissões do canal; esta versão ainda não consulta o estado real da live nem detecta automaticamente quando ela começa ou termina.
- A reprodução acontece no YouTube dentro de WebView. Compatibilidade e reprodução podem variar entre modelos de TV e políticas do YouTube.
- Ainda não foi compilado/testado um APK neste ambiente.

## Gerar APK pelo GitHub Actions

1. Envie o conteúdo da pasta `W2TV-Beta` para a raiz do repositório GitHub (branch `main`).
2. Abra **Actions** e execute **Build W2TV APK** (ou aguarde o build após o push).
3. Baixe o artefato `W2TV-beta-debug-apk`; o arquivo será `app-debug.apk`.

O workflow usa Java 17 e Gradle 8.9.
