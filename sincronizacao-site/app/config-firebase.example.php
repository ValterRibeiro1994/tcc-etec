<?php
// Copie este arquivo como app/config-firebase.php NO SERVIDOR e cole os dados da chave
// da conta de serviço do Firebase (o arquivo .json baixado no Console do Firebase).
// NÃO coloque o config-firebase.php no GitHub: quem tiver essa chave controla o Firestore.
//
// Como gerar a chave:
//   Console do Firebase > ⚙ Configurações do projeto > Contas de serviço >
//   "Gerar nova chave privada" > baixa um arquivo .json
//
// Abra o .json no Bloco de Notas e copie os 3 valores abaixo.
return [
    'project_id'   => 'COLE_AQUI_O_project_id',
    'client_email' => 'COLE_AQUI_O_client_email',
    // copie a private_key inteira, do jeito que está no .json (com os \n no meio)
    'private_key'  => "COLE_AQUI_A_private_key",

    // endereço público do site (usado no link das fotos que o app abre)
    'url_site'     => 'https://tcc3edsmodetecgr6.websiteseguro.com',
];
