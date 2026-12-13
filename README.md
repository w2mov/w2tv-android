# W2TV (beta 0.12)

App Android TV / Google TV do canal **W2Cast** (https://www.youtube.com/@W2cast).

## Animação de abertura
Ao abrir o app toca uma animação de ~4 s desenhada em código (`IntroView.kt`): bolinhas amarelas, logo que "salta", gotas, onda amarela e um círculo que abre revelando o logo. Qualquer tecla do controle pula. Tem um efeito sonoro original (`res/raw/intro_sound.ogg`) sincronizado com a animação: subida, impacto grave quando a tela fica amarela e brilho no logo. Para desligar: `INTRO_ENABLED = false` (tudo) ou `INTRO_SOUND = false` (só o som) em `Config.kt`. Para usar outro som, troque o arquivo mantendo o nome.

## Tela inicial (layout do mockup)
- **Barra superior:** logo, Início, Buscar, Configurações (**Buscar** funciona; Configurações ainda mostra "Em breve") e relógio.
- **Capa** com o botão **ASSISTIR AO VIVO**. Se o canal estiver ao vivo ao abrir, entra direto na transmissão (`Config.AUTO_OPEN_LIVE`).
- **Ao Vivo:** card da transmissão, com selo vermelho "AO VIVO" quando há live.
- **Programas:** W2CAST, Panorama 360, W2 Investigação e Entrevistas. Cada card toca a playlist do programa.
- **Últimos Vídeos:** miniaturas dos vídeos recentes do canal (feed RSS público, sem chave de API). O título aparece no card focado.

## Alerta de live
- **Com o app aberto:** a cada 60 s o app checa a live. Se ela começar enquanto você está no app, aparece o aviso "W2TV ESTÁ AO VIVO!" com som, botões ASSISTIR e DEPOIS (some sozinho em 30 s). Se a live já estiver no ar quando o app abre, entra direto (`AUTO_OPEN_LIVE`).
- **Com o app fechado:** uma checagem em segundo plano a cada ~15 min (limite do Android) posta a notificação "W2TV está ao vivo!". Depende da TV permitir notificações e manter tarefas em segundo plano; TV em espera geralmente não checa.
- Ajustes em `Config.kt`: `LIVE_ALERT_IN_APP`, `LIVE_ALERT_SOUND`, `LIVE_NOTIFICATIONS`, `LIVE_JOB_INTERVAL_MS`. O som é `res/raw/alert_chime.ogg`.

## Tela do programa
Ao clicar no banner de um programa (W2CAST, Panorama 360, W2 Investigação, Entrevistas) abre a tela do programa: capa grande (miniatura do vídeo mais recente), título, informações, descrição, botão **Assistir** (toca a playlist inteira) e, abaixo, a lista de vídeos. Os textos ficam em `Config.DESCRIPTIONS`.

## Busca
Em **Buscar**: digite (OK no campo abre o teclado) ou toque em **Falar** (reconhecimento de voz em pt-BR, se a TV tiver). A busca é pelo título, ignora acentos e maiúsculas, e vale para os vídeos que o app consegue ver: últimos do canal e das 4 playlists (o feed público do YouTube entrega até 15 por lista).

## Controle remoto
- Setas navegam; OK abre o card ou pausa/retoma o vídeo.
- No player: esquerda/direita = voltar/avançar 10 s. Em playlists, cima = próximo vídeo e baixo = anterior.
- Se o YouTube bloquear a reprodução embutida (erro 152, incorporação desativada), o app abre no app oficial do YouTube.

## Ajustes rápidos
Em `app/src/main/java/br/com/w2tv/app/Config.kt`: ID do canal, abrir live automático e a lista `PLAYLISTS` (nome do programa + ID depois de `list=` no endereço da playlist).
As imagens ficam em `app/src/main/res/drawable-nodpi/` (`hero_banner.jpg`, `live_card.jpg`, `prog_*.jpg`, `w2tv_logo.png`). Para trocar por arte em alta resolução, mantenha o mesmo nome de arquivo.

## Compilação (GitHub)
1. Suba o **conteúdo desta pasta** na raiz de um repositório (o `.github` precisa ficar na raiz).
2. Aba **Actions** → *Build W2TV APK* roda a cada push na `main` (ou em *Run workflow*).
3. O APK sai em **Releases** (`beta-latest`) e como artefato na própria execução.

## Limitações conhecidas
- A detecção de live lê o HTML do YouTube; se mudarem a página, pode falhar (o botão manual continua funcionando).
- As imagens dos programas foram recortadas de um mockup, então têm resolução baixa.
- APK debug (assinatura de debug). Para a Play Store é preciso APK/AAB assinado.
