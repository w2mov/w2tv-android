# W2TV (beta 0.4)

App Android TV / Google TV do canal **W2Cast** (https://www.youtube.com/@W2cast).

## O que faz
- Ao abrir, checa se o canal está ao vivo. Se estiver, entra direto na transmissão (`Config.AUTO_OPEN_LIVE`).
- Botão **ASSISTIR AO VIVO**: abre a live do canal no player oficial do YouTube (embed).
- Tela inicial no estilo streaming: capa do W2TV no topo e, embaixo, uma fileira horizontal com os últimos vídeos do canal (feed RSS público, sem chave de API) com miniaturas.
- Controle remoto: setas navegam, OK / Play-Pause pausa e retoma.

## Compilação (GitHub)
1. Suba o **conteúdo desta pasta** na raiz de um repositório (o `.github` precisa ficar na raiz).
2. Aba **Actions** → *Build W2TV APK* roda sozinho a cada push na `main` (ou em *Run workflow*).
3. O APK sai em **Releases** (`beta-latest`) e como artefato na própria execução.

## Ajustes rápidos
Tudo em `app/src/main/java/br/com/w2tv/app/Config.kt`.

## Limitações conhecidas
- A detecção de live lê o HTML do YouTube; se mudarem a página, a detecção pode falhar (o botão manual continua funcionando).
- Se o YouTube bloquear a reprodução embutida (erro 152, incorporação desativada), o app abre o vídeo automaticamente no app oficial do YouTube.
- APK debug (assinatura de debug). Para a Play Store é preciso APK/AAB assinado.
