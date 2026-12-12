# W2TV (beta 0.5)

App Android TV / Google TV do canal **W2Cast** (https://www.youtube.com/@W2cast).

## O que faz
- Ao abrir, checa se o canal está ao vivo. Se estiver, entra direto na transmissão (`Config.AUTO_OPEN_LIVE`).
- Botão **ASSISTIR AO VIVO**: abre a live do canal no player oficial do YouTube (embed).
- Tela inicial no estilo streaming: capa do W2TV no topo e, embaixo, fileiras horizontais: **Últimos vídeos** do canal e uma fileira por programa (**W2CAST, Panorama 360, W2 Investigação, Entrevistas**), todas com miniaturas. Dados dos feeds RSS públicos do YouTube, sem chave de API.
- Controle remoto: setas navegam, OK / Play-Pause pausa e retoma.

## Compilação (GitHub)
1. Suba o **conteúdo desta pasta** na raiz de um repositório (o `.github` precisa ficar na raiz).
2. Aba **Actions** → *Build W2TV APK* roda sozinho a cada push na `main` (ou em *Run workflow*).
3. O APK sai em **Releases** (`beta-latest`) e como artefato na própria execução.

## Ajustes rápidos
Tudo em `app/src/main/java/br/com/w2tv/app/Config.kt`: ID do canal, abrir live automático e a lista `PLAYLISTS` (nome da fileira + ID depois de `list=` no endereço da playlist). Playlist que falhar ou estiver vazia simplesmente não aparece.

## Limitações conhecidas
- A detecção de live lê o HTML do YouTube; se mudarem a página, a detecção pode falhar (o botão manual continua funcionando).
- Se o YouTube bloquear a reprodução embutida (erro 152, incorporação desativada), o app abre o vídeo automaticamente no app oficial do YouTube.
- APK debug (assinatura de debug). Para a Play Store é preciso APK/AAB assinado.
