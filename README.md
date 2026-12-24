# Next Download - Vídeo e MP3

App Android (10 ou superior, aparelhos 64 bits) que recebe um link, lista os vídeos ou as fotos e baixa em MP4, MP3, M4A ou na imagem original.
Motor: yt-dlp, pela biblioteca youtubedl-android 0.18.1 (Python, FFmpeg e QuickJS embutidos).

## Publicar pela primeira vez (só pelo site do GitHub)
1. Extraia o zip no computador.
2. No repositório `Next-Download-Video-Mp3`, toque em **uploading an existing file** e arraste **o conteúdo** da pasta extraída
   (`app`, `.github`, `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `README.md`, `.gitignore`). Confirme com **Commit changes**.
3. Confira se apareceu `.github/workflows/build-apk.yml`. Pastas com ponto às vezes não sobem: use **Add file > Create new file**,
   digite esse caminho como nome e cole o conteúdo do arquivo.
4. Aba **Actions**: aguarde "Gerar APK" ficar verde.
5. No celular, aba **Releases**: baixe `NextDownload.apk` e instale.

Se o build ficar vermelho, copie as linhas que começam com `e: `, `What went wrong:` ou `Could not resolve`.

## Lançar uma versão nova
Acrescente uma linha **no topo** de `app/src/main/assets/historico.txt`, no formato
`1.1.0|AAAA-MM-DD|novidade 1; novidade 2`, e suba os arquivos alterados. O número da versão, a tag e o texto da
Release saem dessa linha.

## Regras que não podem mudar
- **Nunca troque nem apague `app/nextdownload.jks`** (senha em `app/build.gradle.kts`). Sem ela as atualizações não instalam por cima.
  Guarde uma cópia fora do GitHub.
- Pacote: `com.willian.nextdownload`. Tag: `v<versão>-<versionCode>` (minutos desde 1970). APK: `NextDownload.apk`.
- O repositório precisa ser **público** para o Update funcionar.

Baixe apenas o que você tem direito de baixar.
