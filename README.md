# Site Capture — Android

Aplicativo Android nativo (Kotlin + WebView) para captura **manual** de páginas públicas que o usuário visita.

## O que faz
- Navegador integrado com navegação manual.
- Captura o HTML renderizado quando uma página termina de carregar.
- Salva metadados JSON (título, URL, viewport, URLs de CSS e imagens).
- Salva screenshot da área visível do WebView.
- Tenta arquivar recursos HTTPS públicos por requisições GET (CSS, JS, imagens, fontes e outros).
- Exporta a sessão em ZIP pelo seletor de arquivos do Android.

## Limitações importantes
- Não é um clonador perfeito de sites: páginas dinâmicas, conteúdo carregado depois, iframes, canvas, streaming, recursos com autenticação, CORS e proteções do servidor podem não ser arquivados.
- O arquivo HTML preserva o DOM capturado, mas os caminhos dos recursos externos não são reescritos para funcionar offline automaticamente.
- O app não captura senhas, cookies, tokens ou conteúdo de áreas autenticadas. A captura de recursos usa GET sem credenciais.
- Use apenas em sites e conteúdos que você tem autorização para arquivar.

## Compilar
O GitHub Actions compila automaticamente o APK de debug a cada push na branch principal. O arquivo fica disponível em **Actions → Android APK → Artifacts**.

Também é possível abrir a pasta no Android Studio com Android SDK Platform 35 e compilar com Gradle 8.9 / JDK 17.

## Requisitos
- Android 6.0 (API 23) ou superior.
- Internet para abrir páginas e buscar recursos.
