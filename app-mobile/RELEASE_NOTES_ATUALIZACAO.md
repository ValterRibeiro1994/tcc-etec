# RelateSBC – App Android · Atualização

Nesta atualização:
- denúncia com tela de detalhe parecida com a do site;
- cadastro mais fácil, com busca de CEP e Termos de Uso;
- envio de fotos mais rápido e confiável;
- código mais leve.

## ✨ Novidades

### Tela de detalhe da denúncia
Toque em qualquer cartão, no Mural ou em Minhas denúncias, para abrir a denúncia completa. A tela segue o mesmo modelo da página `denuncia/ver` do site.
- **Foto** em destaque, com **toque para ampliar** em tela cheia.
- **Etiquetas** de categoria e de status, cada status com sua cor.
- **Título** e uma linha com **autor, data e cidade**. A sua denúncia aparece como "Você" e as anônimas como "Anônimo".
- **Aba Detalhes**:
  - **Descrição.**
  - **Local:** endereço, cidade e CEP, com o botão **"Ver no mapa"**, que abre o Google Maps ou o Waze.
  - **Informações:** número da denúncia, status, data e uma explicação do que significa o status atual.
- **Aba Comentários:**
  - mostra os comentários feitos no site;
  - destaca as respostas de **representantes da prefeitura**;
  - tem o atalho **"Comentar pelo site"**.
- Tocar numa notificação de mudança de status agora abre direto a denúncia.

### Busca automática de CEP
- Ao digitar os 8 números do CEP, o app consulta a **ViaCEP** e preenche **rua, bairro, cidade e UF**. Depois, o cursor vai para o campo **Número**.
- O CEP mostra o andamento da busca, com "Buscando endereço…" e "Endereço encontrado ✓".
- Também avisa quando o **CEP não existe** ou quando **não há internet**.

### Termos de Uso e Política de Privacidade
- No **cadastro por e-mail**, é preciso marcar **"Li e aceito os Termos de Uso e a Política de Privacidade"** para criar a conta.
- No **primeiro login pelo Google**, os termos aparecem para aceitar ou recusar. Se a pessoa recusar, a conta não é criada.
- A **versão e a data do aceite** ficam gravadas no perfil, como comprovação para a LGPD.
- Os termos podem ser relidos a qualquer momento em **Configurações**.

### Cores de status
Cada status tem a sua cor, nos cartões e no detalhe:
- **Pendente:** cinza.
- **Em análise:** azul.
- **Em andamento:** laranja.
- **Concluída:** verde.

## ⚡ Melhorias
- **Fotos menores antes do envio:**
  - a foto é reduzida para no máximo 1280 px (JPEG) antes de ir para o Cloudinary;
  - uma foto de 4 a 5 MB cai para algo entre 150 e 400 KB, então o envio é bem mais rápido no 4G;
  - a **rotação é corrigida**, e fotos tiradas em pé não chegam mais deitadas.
- **Mural mais leve:** a lista agora usa `ListAdapter` com `DiffUtil`. Ao recarregar, só os cartões que mudaram são redesenhados, sem carregar todas as fotos de novo.

## 🐛 Correções
- **Mesma foto em todas as denúncias novas:** todas as fotos eram enviadas com o mesmo nome (`denuncia.jpg`), e o Cloudinary devolvia a primeira imagem em vez de gravar a nova. Agora cada foto tem um ID único. Se o Cloudinary devolver uma imagem antiga, o app avisa em vez de salvar a foto errada.

## 🔧 Técnico
- **Arquivos novos:**
  - `DetalheDenunciaScreen` e os layouts `activity_detalhe_denuncia.xml` e `item_comentario.xml`;
  - `BuscaCep`, para a consulta à ViaCEP;
  - `Termos`, com o texto e o diálogo dos Termos de Uso;
  - `ImagemReduzida`, que reduz e gira a foto.
- **Nova dependência:** `androidx.exifinterface:exifinterface:1.3.7`.
- **Comentários do site:** o app lê os comentários pelo endereço público `GET /denuncia/comentarios?id=N`.
- **Código mais enxuto:**
  - `MainActivity` e `ItemAdapter` passaram a usar view binding;
  - o ajuste às barras do sistema virou uma função só, `aplicarMargensDoSistema`, usada por todas as telas;
  - uma única função converte qualquer documento do Firestore em denúncia.
- **Regras do Firestore:** o perfil agora aceita os campos `termosVersao` e `termosAceitosEm`.

## ⚠️ Para funcionar por completo
- Publicar o `regrasfirebase.txt` atualizado no Console do Firebase. Sem isso, **o cadastro por e-mail falha** ao salvar o perfil.
- No Cloudinary, deixar o preset de upload com **"Unique filename" ligado**.

## Limitações conhecidas
- **Comentários:** só dá para comentar pelo site, porque exige o login do site.
- **Denúncia recém-criada:** os comentários e o número dela só aparecem depois que ela chega ao site, o que leva alguns instantes.
- **Termos de Uso:** o texto é uma base para o TCC e deve ser revisado pelo grupo e pelo orientador.
