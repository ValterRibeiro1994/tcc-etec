# RelateSBC – App Android

O app agora conversa com o site: as denúncias, as contas, os status e as fotos aparecem nos dois.
Esta versão também traz modo escuro, telas novas no perfil, notificações no celular (inclusive com
o app fechado) e várias correções.

## ✨ Novidades

### Integração com o site (Firebase ↔ MySQL)
- Denúncias feitas no app vão para o site, e as do site aparecem no Mural do app, com foto.
- Quando o representante muda o status de uma denúncia no site, o app é atualizado.
- Denúncias apagadas no site somem do app.
- Contas criadas no app vão para o site. Contas do site passam a entrar no app com o **mesmo e-mail e a mesma senha**.
- O app pede sincronização ao site ao abrir o Mural e logo depois de enviar uma denúncia.
- As categorias agora são as mesmas do site (10 categorias, como "Buracos e Pavimentação" e "Coleta de Lixo e Entulho").

### Notificações
- **Notificações com o app fechado** (Firebase Cloud Messaging): o dono da denúncia é avisado quando o status muda.
- Na primeira vez que abre o Perfil, o app pergunta se pode mandar notificações. No Android 13 ou mais novo, pede a permissão do sistema.
- Nova tela **Notificações**, com:
  - novidades do app e mudanças de status das suas denúncias;
  - marcação de não lidas;
  - botão "Limpar".
- O botão do Perfil mostra quantas notificações não foram lidas, por exemplo "Notificações (2)".

### Perfil
- Novos botões: **Minhas denúncias**, **Notificações** e **Configurações**.
- **Minhas denúncias**:
  - lista só as suas denúncias, com status e um resumo;
  - botão **Remover**, para denúncias ainda não concluídas, que apaga no app e no site.

### Configurações (no mesmo formato da página do site)
- **Modo escuro**: a escolha fica salva e vale para o app inteiro.
- **Notificações no celular**: liga e desliga os avisos, mostra a situação e leva aos ajustes do Android quando estão bloqueadas.
- **Estado e cidade**: lista com os estados e campo da cidade.
- **Formas de entrar**: conecte o Google e o e-mail e senha na **mesma conta**, com os mesmos dados entrando por qualquer um.
  - Quem entrou por e-mail pode conectar o Google.
  - Quem entrou pelo Google pode criar uma senha.
- **CPF**: aparece para contas sem CPF, como as criadas pelo Google, que precisam dele para ir para o site.
- **Alterar e-mail**: confirma pela senha e envia um link de verificação para o novo e-mail.
- **Alterar senha**: mínimo de 8 caracteres.
- **Sair da conta**.
- **Excluir conta**: para contas do Google, a confirmação é escolher de novo a Conta Google.

### Mural
- Mostra as fotos das denúncias, tanto do Cloudinary quanto as que vêm do site.
- Os botões de filtro são gerados a partir das categorias, e o filtro escolhido fica destacado e é mantido ao voltar para a tela.
- Os cartões mostram o **status real** (Pendente, Em análise, Em andamento, Concluída) e há quanto tempo a denúncia foi feita, por exemplo "há 2 dias".

## 🐛 Correções
- **Filtros do Mural**: só "Todos" funcionava, porque os botões usavam categorias diferentes das que a denúncia grava.
- **Fotos no Mural**: não apareciam, porque `setImageURI` não baixa imagens da internet. Agora usa o Glide.
- **Fotos trocadas na lista**: um cartão sem foto podia mostrar a foto de outra denúncia ao rolar.
- **Status nos cartões**: todos mostravam "Em andamento" e "agora".
- **Contador "Resolvidas" no Perfil**: ficava sempre 0, porque contava `resolvida`, e o site grava `concluida`.
- **"Sair da conta"**: não saía de verdade do Firebase, só trocava de tela.
- **Perfil com "Usuário / Email não informado"**: aparecia para quem entrava com e-mail e senha.
- **Excluir conta Google**: o botão não aparecia para contas do Google.
- **Modo escuro**: cores fixas nas telas impediam a troca de tema. Agora todas usam a paleta de cores clara e escura.

## 🔧 Técnico
- Dependências novas: `com.github.bumptech.glide:glide:4.16.0` e `com.google.firebase:firebase-messaging`.
- Permissões novas: `INTERNET` (declarada explicitamente) e `POST_NOTIFICATIONS`.
- Classes novas:
  - Aplicação e tema: `TemaApp`.
  - Telas: `MinhasDenunciasScreen`, `NotificacoesScreen`, `ConfiguracoesScreen`.
  - Notificações: `Notificacoes`, `NotificacoesCelular`, `MensagensFcm` (com `TokenFcm`).
  - Conta e dados: `ContaRepository`, `StatusDenuncia`.
- As regras do Firestore foram atualizadas:
  - categorias iguais às do site;
  - campo `fcmToken` no perfil;
  - o dono pode pedir a remoção de uma denúncia não concluída.

## ⚠️ Para funcionar por completo
1. Publicar as regras novas do Firestore (`regrasfirebase.txt`).
2. No site:
   - rodar `banco/sincronizacao.sql` no phpMyAdmin;
   - criar `app/config-firebase.php` com a chave da conta de serviço;
   - subir os arquivos da pasta `sincronizacao-site/` (instruções no `LEIA-ME.txt`).

## Limitações conhecidas
- **Celular registrado:** só o último celular em que a conta abriu o app recebe as notificações.
- **Alterações de conta pelo app:** trocar e-mail ou cidade e excluir a conta mudam só o Firebase.
- **Senha:** quem criou a conta pelo app tem uma senha aleatória no site.
- **Contas separadas:** se a mesma pessoa já tiver uma conta de e-mail e outra do Google, é preciso excluir a do Google antes de conectá-la à de e-mail.
