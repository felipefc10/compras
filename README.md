# Compras

Uma lista de compras partilhada entre os telemóveis da casa, para Android.

- Cada item sabe em que supermercados se compra, a marca que compras em cada um e o preço de hoje no
  Continente, Pingo Doce e Auchan (lidos pelo telemóvel nos sites das lojas).
- **Casa**: o que há em casa, com mínimos. Ler o código de barras de um produto em casa conta um gasto;
  "Arrumar compras" conta o que entrou; os talões (foto, PDF ou o e-mail da loja) registam compras e preços.
- **Modo loja**: a câmara fica aberta na loja e cada produto lido vai para o carrinho.

O objetivo: nunca faltar nada em casa, e comprar depressa ao melhor preço.

## Instalar

A app não está na Play Store. Cada casa guarda as suas listas numa base de dados Firebase **sua**, gratuita.

1. No telemóvel, descarrega a app: **[Compras.apk](https://github.com/felipefc10/compras/releases/latest/download/Compras.apk)**.
2. Prepara a base de dados com o guia **[SETUP-FIREBASE.md](SETUP-FIREBASE.md)**. Podes pedir a um assistente
   como o Claude: *"Segue o SETUP-FIREBASE.md em github.com/felipefc10/compras e instala-me a app Compras."*
3. Para entrar numa lista que já existe, pede um convite a quem a usa: **Definições → Convidar outro telemóvel**.

As atualizações aparecem na própria app.

*English: an Android shared shopping list and home-stock app. Each household brings its own free Firebase
project; [SETUP-FIREBASE.md](SETUP-FIREBASE.md) walks a person (or their AI assistant) through it.*
