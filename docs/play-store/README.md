# W2TV na Play Store — o que já está pronto e o que falta

## Ficha da loja (copiar e colar no Play Console)

**Nome do app** (até 30 caracteres)
W2TV

**Descrição curta** (até 80 caracteres)
Lives, programas e entrevistas da W2TV na sua TV, celular e tablet.

**Descrição completa** (até 4000 caracteres)
A W2TV agora tem app oficial! Assista às lives, aos programas e às entrevistas do canal W2TV direto na sua TV, no celular ou no tablet.

O QUE VOCÊ ENCONTRA
• Ao vivo: o app entra direto na transmissão quando a W2TV está no ar e avisa quando a live começa.
• Programas: W2CAST, Panorama 360, W2 Investigação e Entrevistas, com todos os episódios.
• Últimos vídeos e Top 10 dos mais vistos.
• Continuar assistindo: volte de onde parou.
• Minha Lista: salve os vídeos para ver depois.
• Busca por texto e por voz.
• Lembrete de lives agendadas.

FEITO PARA A TV
• Navegação com o controle remoto, no estilo dos apps de streaming.
• Os últimos vídeos e o "Continuar assistindo" aparecem na tela inicial do Android TV.
• Player com legenda, velocidade, qualidade e barra de tempo.

TAMBÉM NO CELULAR E TABLET
• Telas em pé e deitado, com toque.

W2TV. Sempre ligada. Sempre com você.

**Categoria**: Entretenimento (ou Notícias e revistas)
**Tags/contato**: e-mail de contato do desenvolvedor (obrigatório no Play Console)
**Política de privacidade**: https://w2tv.com.br/privacidade.html

## Imagens (nesta pasta)
- `icone-512.png` — ícone 512×512
- `feature-graphic-1024x500.png` — imagem de destaque
- `banner-tv-1280x720.png` — banner do Android TV
- `previas/` — capturas prontas para a loja (atualizadas em 28/12/2026, com a capa nova e o menu ☰): `tv-1` a `tv-4` (1920×1080, aba Android TV) e `celular-1` a `celular-4` (1080×1920, aba Telefone).
- `carrossel/` — a mesma coisa em versão "carrossel" (o fundo continua de uma imagem para a outra). Use **uma** das duas pastas, na ordem 1 → 4.

## Respostas do formulário "Segurança dos dados"
- O app coleta ou compartilha dados do usuário? **Não** (tudo fica no aparelho).
- Criptografia em trânsito: **Sim** (só HTTPS).
- Os usuários podem pedir exclusão? Não se aplica (não há conta). Os dados locais saem ao limpar os dados do app.

## Classificação indicativa
Responder o questionário IARC. O conteúdo é jornalístico/entrevistas; sem violência, sexo ou apostas.

## Público-alvo
Maiores de 13 anos (não é para crianças).

## ANTES DE ENVIAR (obrigatório)
1. ✅ **Atualizador interno**: a versão da loja já sai sem ele (desde a 1.18). O arquivo para enviar fica em Releases → rascunho "playstore-v…".
2. **Chave privada**: criar os 4 segredos do GitHub (veja o arquivo de instruções que você recebeu). Com eles, todo build gera `W2TV-playstore.aab` na aba Actions (artefato "W2TV-PlayStore").
3. **Assinatura pelo Google Play**: ao enviar o primeiro .aab, aceite o "Play App Signing". A sua chave vira só a "chave de envio"; se perder, o Google deixa trocar.
4. **Conta de desenvolvedor**: play.google.com/console (taxa única de US$ 25). Contas pessoais novas precisam fazer um **teste fechado com pelo menos 12 testadores por 14 dias** antes de publicar.
5. **Android TV**: na seção "Formatos" do Play Console, ativar Android TV e enviar as capturas de TV. O Google revisa o app na TV separadamente.
6. **Conteúdo do YouTube**: o app usa o player oficial do YouTube e só mostra vídeos do próprio canal, conforme os Termos da YouTube API Services.
