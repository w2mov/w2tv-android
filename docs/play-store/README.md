W2TV — PACOTE PARA PUBLICAR NA PLAY STORE (versão 1.48, código 148)
=====================================================================

O QUE TEM AQUI
--------------
Releases → rascunho "playstore-vNNN" → W2TV-playstore.aab o app para enviar (já assinado com a sua chave, sem o atualizador interno,
                                        feito para Android 16 / API 36, que a Play Store exige em 2026)
2-imagens/icone-512x512.png ........... ícone da loja
2-imagens/recurso-grafico-1024x500.png  "Recurso gráfico" (imagem de destaque da loja)
2-imagens/banner-android-tv-1280x720.png banner do Android TV
3-capturas-celular/ (4 imagens 1080x1920) ... aba "Telefone"
4-capturas-tv/ (5 imagens 1920x1080) ........ aba "Android TV"

PASSO A PASSO NO PLAY CONSOLE (play.google.com/console)
-------------------------------------------------------
1. Criar app: nome "W2TV", idioma Português (Brasil), tipo "App", "Gratuito".
2. Ficha principal da loja: cole os textos abaixo e envie as imagens das pastas 2, 3 e 4.
3. Conteúdo do app (menu "Política"):
   - Política de privacidade: https://w2tv.com.br/privacidade.html
   - Anúncios: NÃO contém anúncios.
   - Acesso ao app: todo o app funciona sem login.
   - Segurança dos dados: o app NÃO coleta nem compartilha dados (tudo fica no aparelho); usa só HTTPS.
   - Classificação do conteúdo (questionário IARC): conteúdo jornalístico/entrevistas, sem violência, sexo ou apostas.
   - Público-alvo: 13 anos ou mais (não é para crianças).
   - App de notícias: se perguntar, responda conforme o canal (é um app de programas/entrevistas).
4. Formatos (Configurações avançadas → Formatos): adicionar "Android TV" e enviar as capturas de TV e o banner.
   O Google revisa a versão de TV separadamente.
5. Versão: Testes → Teste fechado (ou Produção) → Criar nova versão → enviar o arquivo .aab.
   Na primeira vez, aceite a "Assinatura de apps do Google Play".
6. IMPORTANTE — conta pessoal nova: o Google exige um TESTE FECHADO com pelo menos 12 testadores
   por 14 dias seguidos antes de liberar a Produção. Conta de empresa (CNPJ) não precisa.

TEXTOS DA LOJA (copiar e colar)
-------------------------------
Nome (até 30): W2TV

Descrição curta (até 80):
Lives, programas e entrevistas da W2TV na sua TV, celular e tablet.

Descrição completa:
A W2TV agora tem app oficial! Assista às lives, aos programas e às entrevistas do canal W2TV direto na sua TV, no celular ou no tablet.

O QUE VOCÊ ENCONTRA
• Ao vivo: o W2TV 24h passa as lives do canal o dia todo, e o app entra direto na transmissão quando a W2TV está no ar.
• Destaques com a programação ao vivo, a próxima live agendada e as últimas lives.
• Programas: W2CAST, Panorama 360, W2 Investigação e Entrevistas, com todos os episódios.
• Novos episódios e Top 10 dos mais vistos.
• Continuar assistindo: volte de onde parou.
• Minha Lista: salve os vídeos para ver depois.
• Busca por texto e por voz.
• Lembrete de lives agendadas.

FEITO PARA A TV
• Menu lateral e navegação com o controle remoto, no estilo dos apps de streaming.
• Os últimos vídeos e o "Continuar assistindo" aparecem na tela inicial do Android TV.
• Player com legenda, velocidade, qualidade e barra de tempo.

TAMBÉM NO CELULAR E TABLET
• Telas em pé e deitado, com toque.

W2TV. Sempre ligada. Sempre com você.

Categoria: Entretenimento (ou Notícias e revistas)
E-mail de contato: o seu e-mail de desenvolvedor (obrigatório)

PRÓXIMAS ATUALIZAÇÕES
---------------------
Toda versão nova que eu gerar cria um rascunho "playstore-vNNN" no GitHub (Releases) com o .aab novo.
No Play Console: Criar nova versão → enviar o .aab → salvar e publicar.
Guarde a chave da Play Store (arquivo w2tv-playstore.p12 e a senha) em lugar seguro. NUNCA envie para ninguém.
