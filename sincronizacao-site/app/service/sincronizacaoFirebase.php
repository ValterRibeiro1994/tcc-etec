<?php

// Liga o app Android (Firebase) ao site (MySQL).
//
//  APP -> SITE:  denúncias do app com sincronizado == false viram linhas em tb_denuncia
//                (o autor vira/é ligado a um tb_usuario; a foto do Cloudinary vira o BLOB).
//  SITE -> APP:  cada denúncia feita no site vira o documento "web_{id}" no Firestore,
//                com fotoUri = <site>/denuncia/imagem?id={id}; mudanças de status (e edições)
//                são enviadas de novo; denúncias apagadas no site são apagadas no app.
//
// Quem liga a sincronização: SincronizacaoFirebase::talvezExecutar(), chamada quando alguém abre
// o mural do site ou quando o app chama GET ./sincronizacao/executar. Roda no máximo 1x por
// minuto (trava em arquivo) e nunca quebra a página que a chamou.
class SincronizacaoFirebase {

    private const INTERVALO_SEGUNDOS = 60;
    private const IMPORTAR_POR_RODADA = 20;
    private const ENVIAR_POR_RODADA = 40;
    private const FOTO_MAX_BYTES = 5242880; // 5 MB, igual ao site
    private const CATEGORIA_PADRAO = 'Outros Serviços Urbanos';
    private const URL_SITE_PADRAO = 'https://tcc3edsmodetecgr6.websiteseguro.com';

    private FirestoreRest $fs;
    private PDO $pdo;
    private const INTERVALO_CONTAS_SEGUNDOS = 900; // contas: a cada 15 min (lê a coleção inteira)
    private const CONTAS_POR_RODADA = 15;
    private const CONTAS_SITE_POR_RODADA = 10;
    private const ARQUIVO_FATAL = 'relatesbc-sincronizacao-fatal.txt';

    private array $resumo = [
        'contas_criadas' => 0, 'contas_ligadas' => 0, 'contas_incompletas' => 0,
        'importadas' => 0, 'aguardando_perfil' => 0,
        'enviadas' => 0, 'status' => 0, 'apagadas' => 0,
        'contas_do_site' => 0, 'removidas' => 0, 'notificacoes' => 0, 'pendencias' => [], 'erros' => [],
    ];

    public function __construct(FirestoreRest $fs, PDO $pdo) {
        $this->fs = $fs;
        $this->pdo = $pdo;
    }

    /** Roda se já passou 1 minuto desde a última vez. Erros vão para o log, nunca para a tela. */
    public static function talvezExecutar(bool $forcar = false): array {
        $trava = @fopen(sys_get_temp_dir() . DIRECTORY_SEPARATOR . 'relatesbc-sincronizacao.lock', 'c+');
        if ($trava === false) return ['executou' => false, 'motivo' => 'sem trava'];
        try {
            if (!flock($trava, LOCK_EX | LOCK_NB)) return ['executou' => false, 'motivo' => 'já está rodando'];
            $ultima = (int) stream_get_contents($trava);
            if (!$forcar && time() - $ultima < self::INTERVALO_SEGUNDOS) {
                return ['executou' => false, 'motivo' => 'rodou há menos de 1 minuto'];
            }
            ftruncate($trava, 0);
            rewind($trava);
            fwrite($trava, (string) time());
            fflush($trava);

            // Erro fatal (tempo esgotado, memória) não cai no catch: fica gravado num arquivo
            // e aparece na resposta da próxima chamada como "ultimo_erro_fatal".
            $arquivoFatal = sys_get_temp_dir() . DIRECTORY_SEPARATOR . self::ARQUIVO_FATAL;
            $fatalAnterior = is_file($arquivoFatal) ? (string) @file_get_contents($arquivoFatal) : '';
            if ($fatalAnterior !== '') @unlink($arquivoFatal);
            $terminou = false;
            register_shutdown_function(function () use (&$terminou, $arquivoFatal) {
                $e = error_get_last();
                if ($terminou || !$e || !in_array($e['type'], [E_ERROR, E_PARSE, E_CORE_ERROR, E_COMPILE_ERROR], true)) return;
                @file_put_contents($arquivoFatal, date('d/m H:i:s') . ' - ' . mb_substr($e['message'], 0, 200)
                    . ' (' . basename($e['file']) . ':' . $e['line'] . ')');
            });

            $fs = FirestoreRest::carregar();
            if ($fs === null) return ['executou' => false, 'motivo' => 'app/config-firebase.php não existe'];

            @set_time_limit(50);
            $sinc = new self($fs, (new Conexao())->getConexao());
            $resultado = ['executou' => true] + $sinc->executar();
            $terminou = true;
            if ($fatalAnterior !== '') $resultado['ultimo_erro_fatal'] = $fatalAnterior;
            return $resultado;
        } catch (Throwable $erro) {
            RespostaProcesso::salvarErro($erro);
            // libera a trava de tempo para poder testar de novo logo depois de corrigir
            ftruncate($trava, 0);
            $terminou = true;
            return ['executou' => false, 'motivo' => self::diagnosticar($erro)];
        } finally {
            flock($trava, LOCK_UN);
            fclose($trava);
        }
    }

    /**
     * Explica o erro em uma frase, sem mostrar dados sigilosos (chave, senha do banco, SQL).
     * O detalhe completo continua indo para o log do servidor.
     */
    private static function diagnosticar(Throwable $erro): string {
        $msg = $erro->getMessage();

        if ($erro instanceof PDOException) {
            $codigo = (string) $erro->getCode();
            if ($codigo === '42S02') return "Banco: falta tabela. Rode o banco/sincronizacao.sql no phpMyAdmin.";
            if ($codigo === '42S22') return "Banco: falta coluna. Rode o banco/sincronizacao.sql no phpMyAdmin.";
            if ($codigo === '23000' && stripos($msg, 'cpf') !== false) {
                return "Banco: CPF repetido recusado. Rode o banco/permitir-cpf-repetido.sql no phpMyAdmin.";
            }
            if (in_array($codigo, ['1045', '2002', 'HY000'], true)) return "Banco: não conectou ao MySQL (confira o config-banco.php).";
            return "Banco: erro SQL código $codigo (detalhe no log do servidor).";
        }
        if (str_contains($msg, 'config-firebase.php sem o campo')) {
            return "Chave: " . $msg . ". Confira o app/config-firebase.php.";
        }
        if (stripos($msg, 'openssl') !== false || stripos($msg, 'private key') !== false
            || stripos($msg, 'supplied key') !== false || stripos($msg, 'key param') !== false) {
            return "Chave: a private_key do config-firebase.php está incompleta ou mal colada. "
                . "Copie de novo do .json, do -----BEGIN até o END PRIVATE KEY-----\\n.";
        }
        if (str_contains($msg, 'Firebase recusou a conta de serviço')) {
            return "Chave: o Google recusou a conta de serviço ($msg). Gere uma chave nova e confira project_id e client_email.";
        }
        if (str_contains($msg, 'Sem conexão com o Firebase')) {
            return "Rede: o servidor não conseguiu acessar o Google/Firebase (hospedagem bloqueando conexões de saída?).";
        }
        if (str_starts_with($msg, 'Firestore:')) {
            $dica = '';
            if (stripos($msg, 'has not been used') !== false || stripos($msg, 'SERVICE_DISABLED') !== false
                || stripos($msg, 'is disabled') !== false) {
                $dica = " >> Ative a 'Cloud Firestore API' no Google Cloud Console do projeto e espere uns minutos.";
            } elseif (stripos($msg, 'PERMISSION_DENIED') !== false || stripos($msg, 'permission') !== false) {
                $dica = " >> Use a chave da conta 'firebase-adminsdk-...' (Firebase > Configurações > Contas de serviço)"
                    . " ou dê à conta o papel 'Cloud Datastore User' no IAM. Confira também se o project_id é o mesmo do app.";
            } elseif (stripos($msg, 'NOT_FOUND') !== false || stripos($msg, 'database') !== false) {
                $dica = " >> Confira o project_id: ele deve ser o mesmo do google-services.json do app.";
            }
            return mb_substr($msg, 0, 300) . $dica;
        }
        if ($erro instanceof Error && str_contains($msg, 'undefined function curl_')) {
            return "PHP: a extensão cURL não está ativa na hospedagem.";
        }
        if ($erro instanceof Error && str_contains($msg, 'not found')) {
            return "PHP: " . mb_substr($msg, 0, 150) . " (algum arquivo não foi enviado?)";
        }
        return get_class($erro) . " em " . basename($erro->getFile()) . ":" . $erro->getLine()
            . " (detalhe no log do servidor)";
    }

    public function executar(): array {
        $this->importarContasDoApp();
        $this->enviarContasParaOApp();
        $this->processarRemocoes();   // antes de importar: não traz o que o dono já pediu para remover
        $this->importarDoApp();
        $this->enviarParaOApp();
        $this->apagarRemovidasNoSite();
        return $this->resumo;
    }

    // ==================================================================
    // APP -> SITE
    // ==================================================================

    /**
     * Leva para tb_usuario TODAS as contas do app, mesmo de quem nunca denunciou.
     * Lê a coleção "usuarios" inteira, por isso roda só a cada 15 minutos
     * (economiza as leituras do plano gratuito do Firestore).
     */
    private function importarContasDoApp(): void {
        $arquivo = sys_get_temp_dir() . DIRECTORY_SEPARATOR . 'relatesbc-sincronizacao-contas-v2.txt';
        $ultima = is_file($arquivo) ? (int) @file_get_contents($arquivo) : 0;
        if (time() - $ultima < self::INTERVALO_CONTAS_SEGUNDOS) return;

        // marca antes: se der erro em alguma conta, ela é tentada de novo daqui a 15 min
        // (e não a cada minuto, o que gastaria leituras do Firestore à toa)
        @file_put_contents($arquivo, (string) time(), LOCK_EX);

        $novas = 0;
        foreach ($this->fs->listar('usuarios') as $doc) {
            // contas já ligadas: só uma consulta rápida no MySQL
            if ($this->valor("SELECT 1 FROM tb_sinc_usuario WHERE firebase_uid = ?", [$doc['id']])) continue;

            // cada conta nova faz chamadas ao Firebase e calcula a senha: poucas por vez,
            // para a página não estourar o tempo. O resto continua na próxima rodada.
            if ($novas >= self::CONTAS_POR_RODADA) {
                @file_put_contents($arquivo, '0', LOCK_EX);
                break;
            }
            $novas++;
            try {
                if ($this->garantirUsuario($doc['id'], $doc['dados']) === null) {
                    $this->resumo['contas_incompletas']++;
                }
            } catch (Throwable $erro) {
                $this->registrarErro("conta {$doc['id']}", $erro);
            }
        }
    }

    // ==================================================================
    // CONTAS DO SITE -> APP
    // ==================================================================

    /**
     * Cria no Firebase Authentication as contas que só existem no site, com a MESMA senha:
     * o hash bcrypt do MySQL é importado, então a pessoa entra no app com e-mail e senha do site.
     * Também cria o perfil em usuarios/{uid}. Se o e-mail já existir no app, só liga as duas.
     */
    private function enviarContasParaOApp(): void {
        $contas = $this->pdo->query(
            "SELECT u.id_usuario, u.perfil_usuario, u.nome_usuario, u.sobrenome_usuario, u.email_usuario,
                    u.senha_usuario, u.cidade_usuario, u.estado_usuario
               FROM tb_usuario u
          LEFT JOIN tb_sinc_usuario s ON s.id_usuario = u.id_usuario
              WHERE s.id_usuario IS NULL
           ORDER BY u.id_usuario
              LIMIT " . self::CONTAS_SITE_POR_RODADA
        )->fetchAll(PDO::FETCH_ASSOC);

        foreach ($contas as $c) {
            try {
                $this->enviarConta($c);
            } catch (Throwable $erro) {
                $this->registrarErro("conta do site {$c['id_usuario']}", $erro);
            }
        }
    }

    private function enviarConta(array $c): void {
        $id = (int) $c['id_usuario'];
        $email = mb_strtolower(trim((string) $c['email_usuario']));
        $nome = html_entity_decode((string) $c['nome_usuario'], ENT_QUOTES, 'UTF-8');
        $sobrenome = html_entity_decode((string) $c['sobrenome_usuario'], ENT_QUOTES, 'UTF-8');

        // já tem conta no app com esse e-mail (ex.: entrou com o Google)? então só liga
        $uid = $this->uidPorEmail($email);
        $criouLogin = false;
        if ($uid === null) {
            $uid = 'site_' . $id;
            $usuario = [
                'localId' => $uid,
                'email' => $email,
                'emailVerified' => false,
                'displayName' => trim("$nome $sobrenome"),
            ];
            // o site usa password_hash (bcrypt "$2y$"); o Firebase lê o mesmo bcrypt como "$2a$"
            $hash = (string) $c['senha_usuario'];
            if (preg_match('/^\$2[aby]\$\d{2}\$.{53}$/', $hash)) {
                $usuario['passwordHash'] = base64_encode('$2a$' . substr($hash, 4));
            }
            $resposta = $this->fs->autenticacao('accounts:batchCreate', [
                'users' => [$usuario],
                'hashAlgorithm' => 'BCRYPT',
            ]);
            if (!empty($resposta['error'])) {
                $motivo = (string) ($resposta['error'][0]['message'] ?? 'erro desconhecido');
                // corrida: alguém criou com esse e-mail agora há pouco
                $uid = $this->uidPorEmail($email);
                if ($uid === null) throw new RuntimeException("Firebase Auth recusou a conta: $motivo");
            } else {
                $criouLogin = true;
            }
        }

        // perfil no Firestore (sem CPF: as regras dizem que o CPF não fica no Firestore)
        $existente = $this->fs->obter("usuarios/$uid");
        if ($existente === null) {
            $this->fs->gravar("usuarios/$uid", [
                'uid' => $uid,
                'nome' => mb_substr($nome, 0, 60),
                'sobrenome' => mb_substr($sobrenome, 0, 60),
                'email' => $email,
                'perfil' => (string) $c['perfil_usuario'],
                'cidade' => (string) $c['cidade_usuario'],
                'estado' => (string) $c['estado_usuario'],
                'orgao' => '',
                'cargo' => '',
                'areaAtuacao' => '',
                'avisosEmail' => false,
                'telefone' => '',
                'criadoEm' => new DateTimeImmutable(),
                'mysqlUserId' => $id,
            ]);
        } else {
            $this->fs->gravar("usuarios/$uid", ['mysqlUserId' => $id], ['mysqlUserId', 'cpf']);
        }

        $this->executarSql("INSERT IGNORE INTO tb_sinc_usuario (firebase_uid, id_usuario) VALUES (?, ?)", [$uid, $id]);
        $this->resumo[$criouLogin ? 'contas_do_site' : 'contas_ligadas']++;
    }

    private function uidPorEmail(string $email): ?string {
        if ($email === '') return null;
        $resposta = $this->fs->autenticacao('accounts:lookup', ['email' => [$email]]);
        return $resposta['users'][0]['localId'] ?? null;
    }

    // ==================================================================
    // REMOÇÃO PEDIDA PELO APP ("Remover" em Minhas denúncias)
    // ==================================================================

    /**
     * O app marca removerSolicitado = true (as regras só deixam o dono marcar, e só se não
     * estiver concluída). Aqui a remoção é feita pelo MESMO método do site (apagarDenuncia),
     * que confere dono e status e apaga as respostas junto. Depois some do Firestore.
     */
    private function processarRemocoes(): void {
        foreach ($this->fs->consultar('denuncias', 'removerSolicitado', true, 20) as $doc) {
            $firebaseId = $doc['id'];
            try {
                $idDenuncia = (int) ($this->valor(
                    "SELECT id_denuncia FROM tb_sinc_denuncia WHERE firebase_id = ?", [$firebaseId]) ?: 0);

                // ainda não tinha ido para o site: basta apagar o documento
                if ($idDenuncia === 0) {
                    $this->fs->apagar("denuncias/$firebaseId");
                    $this->resumo['removidas']++;
                    continue;
                }

                $email = $this->valor(
                    "SELECT u.email_usuario FROM tb_denuncia d
                       JOIN tb_usuario u ON u.id_usuario = d.id_usuario
                      WHERE d.id_denuncia = ?", [$idDenuncia]);

                if ($email) {
                    $resposta = (new DenunciasRepositorio())->apagarDenuncia($idDenuncia, (string) $email);
                    if (empty($resposta['resposta'])) {
                        // o site recusou (ex.: concluída, ou tem chat/registros ligados): volta a aparecer no app
                        $this->fs->gravar("denuncias/$firebaseId", [], ['removerSolicitado']);
                        $this->registrarErro("remover $firebaseId",
                            new RuntimeException((string) ($resposta['mensagem'] ?? 'recusado pelo site')));
                        continue;
                    }
                }

                $this->fs->apagar("denuncias/$firebaseId");
                $this->executarSql("DELETE FROM tb_sinc_denuncia WHERE id_denuncia = ?", [$idDenuncia]);
                $this->resumo['removidas']++;
            } catch (Throwable $erro) {
                $this->registrarErro("remover $firebaseId", $erro);
            }
        }
    }

    private function importarDoApp(): void {
        $pendentes = $this->fs->consultar('denuncias', 'sincronizado', false, self::IMPORTAR_POR_RODADA);
        foreach ($pendentes as $doc) {
            try {
                $this->importarDenuncia($doc['id'], $doc['dados']);
            } catch (Throwable $erro) {
                if ($this->pdo->inTransaction()) $this->pdo->rollBack();
                $this->registrarErro("denúncia {$doc['id']}", $erro);
            }
        }
    }

    private function importarDenuncia(string $firebaseId, array $d): void {
        if (($d['origem'] ?? 'app') !== 'app') {
            $this->fs->gravar("denuncias/$firebaseId", ['sincronizado' => true], ['sincronizado']);
            return;
        }

        // já importada antes (o Firestore só não foi avisado): não duplica
        $existente = $this->valor("SELECT id_denuncia FROM tb_sinc_denuncia WHERE firebase_id = ?", [$firebaseId]);
        if ($existente) {
            $this->marcarImportada($firebaseId, (int) $existente);
            return;
        }

        $idUsuario = $this->garantirUsuario((string) ($d['usuarioUid'] ?? ''));
        if ($idUsuario === null) {
            // perfil do app sem nome/sobrenome/CPF/cidade/UF: tenta de novo na próxima rodada
            $this->resumo['aguardando_perfil']++;
            return;
        }

        $perfil = $this->valor("SELECT perfil_usuario FROM tb_usuario WHERE id_usuario = ?", [$idUsuario]);
        $perfil = $perfil === 'representante' ? 'representante' : 'municipe'; // tb_denuncia não aceita administrador

        $categoria = (string) ($d['categoria'] ?? '');
        if (!$this->valor("SELECT 1 FROM tb_categoria WHERE nome_categoria = ?", [$categoria])) {
            $categoria = self::CATEGORIA_PADRAO;
        }

        $foto = $this->baixarFoto((string) ($d['fotoUri'] ?? ''));
        $complemento = trim((string) ($d['complemento'] ?? ''));

        $this->pdo->beginTransaction();
        $sql = $this->pdo->prepare(
            "INSERT INTO tb_denuncia (
                id_usuario, titulo_denuncia, data_denuncia, descricao_denuncia,
                imagem_denuncia, nome_categoria, cidade_denuncia, estado_denuncia,
                logradouro_denuncia, numero_denuncia, bairro_denuncia, cep_denuncia,
                perfil_usuario, complemento_denuncia, anonima_denuncia
            ) VALUES (
                :usuario, :titulo, :data, :descricao,
                :imagem, :categoria, :cidade, :estado,
                :logradouro, :numero, :bairro, :cep,
                :perfil, :complemento, :anonima
            )"
        );
        $sql->bindValue(':usuario', $idUsuario, PDO::PARAM_INT);
        $sql->bindValue(':titulo', $this->texto($d['titulo'] ?? '', 60));
        $sql->bindValue(':data', $this->dataDaDenuncia($d));
        $sql->bindValue(':descricao', $this->texto($d['descricao'] ?? '', 2000));
        $sql->bindValue(':imagem', $foto, $foto === null ? PDO::PARAM_NULL : PDO::PARAM_LOB);
        $sql->bindValue(':categoria', $categoria);
        $sql->bindValue(':cidade', mb_strtoupper($this->texto($d['cidade'] ?? '', 50), 'UTF-8'));
        $sql->bindValue(':estado', strtoupper(substr((string) ($d['estado'] ?? ''), 0, 2)));
        $sql->bindValue(':logradouro', $this->texto($d['endereco'] ?? '', 150));
        $sql->bindValue(':numero', $this->texto($d['numero'] ?? '', 30));
        $sql->bindValue(':bairro', $this->texto($d['bairro'] ?? '', 80));
        $sql->bindValue(':cep', substr(preg_replace('/\D/', '', (string) ($d['cep'] ?? '')), 0, 8));
        $sql->bindValue(':perfil', $perfil);
        $sql->bindValue(':complemento', $complemento === '' ? null : $this->texto($complemento, 100),
            $complemento === '' ? PDO::PARAM_NULL : PDO::PARAM_STR);
        $sql->bindValue(':anonima', !empty($d['anonima']) ? 1 : 0, PDO::PARAM_INT);
        $sql->execute();
        $idDenuncia = (int) $this->pdo->lastInsertId();

        $this->executarSql(
            "INSERT INTO tb_sinc_denuncia (id_denuncia, firebase_id, origem, status_enviado, hash_enviado, sincronizado_em)
             VALUES (?, ?, 'app', 'pendente', NULL, NOW())",
            [$idDenuncia, $firebaseId]
        );
        NotificacoesRepositorio::avisarRepresentantes($this->pdo, $idDenuncia, $idUsuario,
            'nova_denuncia', 'Nova denúncia na sua área',
            'Uma denúncia #' . $idDenuncia . ' foi registrada na sua região.');
        $this->pdo->commit();

        $this->marcarImportada($firebaseId, $idDenuncia);
        $this->resumo['importadas']++;
    }

    private function marcarImportada(string $firebaseId, int $idDenuncia): void {
        $this->fs->gravar("denuncias/$firebaseId",
            ['sincronizado' => true, 'mysqlId' => $idDenuncia],
            ['sincronizado', 'mysqlId']);
    }

    /**
     * Devolve o id_usuario do MySQL para um usuário do app, criando-o se preciso.
     * Liga pelo e-mail quando a pessoa já tem conta no site. Retorna null se o perfil do app
     * ainda não tem o que o MySQL exige (nome, sobrenome, CPF, cidade, UF).
     */
    private function garantirUsuario(string $uid, ?array $dadosPerfil = null): ?int {
        if ($uid === '') return null;

        $id = $this->valor("SELECT id_usuario FROM tb_sinc_usuario WHERE firebase_uid = ?", [$uid]);
        if ($id) return (int) $id;

        if ($dadosPerfil === null) {
            $perfil = $this->fs->obter("usuarios/$uid");
            if ($perfil === null) {
                $this->pendencia($uid, 'não existe o documento usuarios/{uid} no Firestore');
                return null;
            }
            $dadosPerfil = $perfil['dados'];
        }
        $p = $dadosPerfil;

        // 1) já ligado antes (mysqlUserId) ou 2) mesmo e-mail de uma conta do site
        $id = null;
        if (!empty($p['mysqlUserId'])) {
            $id = $this->valor("SELECT id_usuario FROM tb_usuario WHERE id_usuario = ?", [(int) $p['mysqlUserId']]);
            if (!$id) {
                // aponta para uma conta que não existe mais no site: tira o campo, senão o app
                // acha que a conta já está no site e não mostra a opção de informar o CPF
                $this->fs->gravar("usuarios/$uid", [], ['mysqlUserId']);
                unset($p['mysqlUserId']);
            }
        }
        $email = mb_strtolower(trim((string) ($p['email'] ?? '')));
        if (!$id && $email !== '') {
            $id = $this->valor("SELECT id_usuario FROM tb_usuario WHERE email_usuario = ?", [$email]);
        }

        if ($id) $this->resumo['contas_ligadas']++;

        // 3) conta nova no site
        if (!$id) {
            $cpf = preg_replace('/\D/', '', (string) ($p['cpf'] ?? ''));
            $nome = trim((string) ($p['nome'] ?? ''));
            $sobrenome = trim((string) ($p['sobrenome'] ?? ''));
            $cidade = mb_strtoupper(trim((string) ($p['cidade'] ?? '')), 'UTF-8');
            $estado = strtoupper(trim((string) ($p['estado'] ?? '')));
            $faltando = [];
            if ($email === '') $faltando[] = 'email';
            if (strlen($cpf) !== 11) $faltando[] = $cpf === '' ? 'cpf' : 'cpf (não tem 11 números)';
            if (mb_strlen($nome) < 3) $faltando[] = 'nome (mín. 3 letras)';
            if (mb_strlen($sobrenome) < 3) $faltando[] = 'sobrenome (mín. 3 letras)';
            if ($cidade === '') $faltando[] = 'cidade';
            if (strlen($estado) !== 2) $faltando[] = 'estado';
            if ($faltando) {
                $this->pendencia($uid, 'falta ' . implode(', ', $faltando));
                return null;
            }
            // Contas só são ligadas pelo E-MAIL. CPF repetido é permitido (banco/permitir-cpf-repetido.sql):
            // e-mail diferente = conta nova no site, mesmo que o CPF já exista em outra conta.
            $this->executarSql(
                "INSERT INTO tb_usuario (nome_usuario, sobrenome_usuario, perfil_usuario, email_usuario,
                    cidade_usuario, estado_usuario, orgao_usuario, cargo_usuario, senha_usuario, cpf_usuario, area_atuacao_usuario)
                 VALUES (?, ?, 'municipe', ?, ?, ?, 'não informado', 'não informado', ?, ?, NULL)",
                [
                    // o cadastro do site guarda nome e sobrenome com htmlspecialchars
                    mb_substr(htmlspecialchars($nome, ENT_QUOTES, 'UTF-8'), 0, 20),
                    mb_substr(htmlspecialchars($sobrenome, ENT_QUOTES, 'UTF-8'), 0, 60),
                    $email,
                    mb_substr($cidade, 0, 50),
                    $estado,
                    // senha aleatória: quem veio do app entra no site pelo app/Google ou troca a senha
                    password_hash(bin2hex(random_bytes(24)), PASSWORD_BCRYPT),
                    $cpf,
                ]
            );
            $id = $this->pdo->lastInsertId();
            $this->resumo['contas_criadas']++;
        }

        $id = (int) $id;
        $this->executarSql("INSERT IGNORE INTO tb_sinc_usuario (firebase_uid, id_usuario) VALUES (?, ?)", [$uid, $id]);
        // igual às regras do Firestore: o CPF sai do Firestore e fica o mysqlUserId no lugar
        $this->fs->gravar("usuarios/$uid", ['mysqlUserId' => $id], ['mysqlUserId', 'cpf']);
        return $id;
    }

    /** Baixa a foto do Cloudinary já reduzida (JPG até 1280px) para caber no BLOB. */
    private function baixarFoto(string $url): ?string {
        if (!preg_match('#^https://res\.cloudinary\.com/[A-Za-z0-9_-]+/image/upload/#', $url)) return null;
        $url = preg_replace('#/image/upload/#', '/image/upload/c_limit,w_1280,h_1280,q_auto:good,f_jpg/', $url, 1);

        $c = curl_init($url);
        $bytes = '';
        curl_setopt_array($c, [
            CURLOPT_CONNECTTIMEOUT => 5,
            CURLOPT_TIMEOUT => 15,
            CURLOPT_FOLLOWLOCATION => false,
            CURLOPT_WRITEFUNCTION => function ($ch, $pedaco) use (&$bytes) {
                $bytes .= $pedaco;
                return strlen($bytes) > self::FOTO_MAX_BYTES ? 0 : strlen($pedaco); // 0 = aborta
            },
        ]);
        $ok = curl_exec($c);
        $status = (int) curl_getinfo($c, CURLINFO_HTTP_CODE);
        curl_close($c);
        if (!$ok || $status !== 200 || $bytes === '') return null;

        $tipo = (new finfo(FILEINFO_MIME_TYPE))->buffer($bytes);
        return in_array($tipo, ['image/jpeg', 'image/png'], true) ? $bytes : null;
    }

    private function dataDaDenuncia(array $d): string {
        $fuso = new DateTimeZone(date_default_timezone_get());
        $criado = ($d['criadoEm'] ?? null) instanceof DateTimeInterface
            ? DateTimeImmutable::createFromInterface($d['criadoEm'])->setTimezone($fuso)
            : new DateTimeImmutable('now', $fuso);
        // usa o dia que a pessoa informou (dataOcorrencia) com o horário do envio
        $dia = (string) ($d['dataOcorrencia'] ?? '');
        if (preg_match('/^\d{4}-\d{2}-\d{2}$/', $dia) && strtotime($dia) <= time()) {
            return $dia . ' ' . $criado->format('H:i:s');
        }
        return $criado->format('Y-m-d H:i:s');
    }

    // ==================================================================
    // SITE -> APP
    // ==================================================================

    private function enviarParaOApp(): void {
        $linhas = $this->pdo->query(
            "SELECT d.id_denuncia, d.titulo_denuncia, d.data_denuncia, d.descricao_denuncia,
                    (d.imagem_denuncia IS NOT NULL AND LENGTH(d.imagem_denuncia) > 0) AS tem_foto,
                    MD5(IFNULL(d.imagem_denuncia, '')) AS hash_foto,
                    d.nome_categoria, d.cidade_denuncia, d.estado_denuncia, d.logradouro_denuncia,
                    d.numero_denuncia, d.bairro_denuncia, d.cep_denuncia, d.status_denuncia,
                    d.perfil_usuario, d.complemento_denuncia, d.anonima_denuncia,
                    u.nome_usuario, u.sobrenome_usuario, u.email_usuario,
                    su.firebase_uid, s.firebase_id, s.origem, s.status_enviado, s.hash_enviado
               FROM tb_denuncia d
               JOIN tb_usuario u ON u.id_usuario = d.id_usuario
          LEFT JOIN tb_sinc_usuario su ON su.id_usuario = d.id_usuario
          LEFT JOIN tb_sinc_denuncia s ON s.id_denuncia = d.id_denuncia
           ORDER BY d.id_denuncia"
        )->fetchAll(PDO::FETCH_ASSOC);

        $escritas = 0;
        foreach ($linhas as $l) {
            if ($escritas >= self::ENVIAR_POR_RODADA) break;
            try {
                if ($l['origem'] === 'app') {
                    // denúncia que veio do app: o documento é do app; só levamos o status de volta
                    if ($l['status_denuncia'] !== $l['status_enviado']) {
                        $this->fs->gravar("denuncias/{$l['firebase_id']}",
                            ['status' => $l['status_denuncia']], ['status']);
                        $this->executarSql(
                            "UPDATE tb_sinc_denuncia SET status_enviado = ?, sincronizado_em = NOW() WHERE id_denuncia = ?",
                            [$l['status_denuncia'], $l['id_denuncia']]);
                        $this->resumo['status']++;
                        $escritas++;
                        $this->avisarMudancaDeStatus((string) ($l['firebase_uid'] ?? ''), $l['firebase_id'],
                            (string) $l['titulo_denuncia'], (string) $l['status_enviado'], (string) $l['status_denuncia']);
                    }
                    continue;
                }

                $doc = $this->documentoDoSite($l);
                $hash = md5(json_encode($doc, JSON_UNESCAPED_UNICODE) . $l['hash_foto']);
                if ($hash === $l['hash_enviado']) continue;

                $firebaseId = 'web_' . $l['id_denuncia'];
                $this->fs->gravar("denuncias/$firebaseId", $doc);
                $this->executarSql(
                    "INSERT INTO tb_sinc_denuncia (id_denuncia, firebase_id, origem, status_enviado, hash_enviado, sincronizado_em)
                     VALUES (?, ?, 'web', ?, ?, NOW())
                     ON DUPLICATE KEY UPDATE status_enviado = VALUES(status_enviado),
                        hash_enviado = VALUES(hash_enviado), sincronizado_em = NOW()",
                    [$l['id_denuncia'], $firebaseId, $l['status_denuncia'], $hash]);
                $this->resumo['enviadas']++;
                $escritas++;
                // denúncia feita no site por alguém que também usa o app: avisa a mudança de status
                if ($l['status_enviado'] !== null && $l['status_enviado'] !== $l['status_denuncia']) {
                    $this->avisarMudancaDeStatus((string) ($l['firebase_uid'] ?? ''), $firebaseId,
                        (string) $l['titulo_denuncia'], (string) $l['status_enviado'], (string) $l['status_denuncia']);
                }
            } catch (Throwable $erro) {
                $this->registrarErro("denúncia do site {$l['id_denuncia']}", $erro);
            }
        }
    }

    private const ROTULOS_STATUS = [
        'pendente' => 'Pendente', 'em analise' => 'Em análise',
        'em andamento' => 'Em andamento', 'concluida' => 'Concluída',
    ];

    /**
     * Notificação no celular do dono (FCM), mesmo com o app fechado.
     * O id é o mesmo que o app gera sozinho ("den-{doc}-{status}"), então não duplica.
     */
    private function avisarMudancaDeStatus(string $uid, string $firebaseId, string $titulo, string $antes, string $depois): void {
        if ($uid === '' || $antes === $depois) return;
        try {
            $perfil = $this->fs->obter("usuarios/$uid");
            $token = (string) ($perfil['dados']['fcmToken'] ?? '');
            if ($token === '') return; // a pessoa nunca abriu o app neste celular (ou saiu da conta)

            $titulo = $titulo !== '' ? $titulo : 'sua denúncia';
            $rotuloAntes = self::ROTULOS_STATUS[$antes] ?? ucfirst($antes);
            $rotuloDepois = self::ROTULOS_STATUS[$depois] ?? ucfirst($depois);
            $entregue = $this->fs->enviarNotificacao($token, [
                'id' => "den-$firebaseId-$depois",
                'tipo' => 'denuncia',
                'titulo' => $depois === 'concluida' ? 'Denúncia concluída ✓' : 'Status atualizado',
                'mensagem' => "\"$titulo\" mudou de $rotuloAntes para $rotuloDepois.",
                'denunciaId' => $firebaseId,
                'status' => $depois,
            ]);
            if ($entregue) {
                $this->resumo['notificacoes']++;
            } else {
                // token velho (app desinstalado, outro login): tira do perfil
                $this->fs->gravar("usuarios/$uid", [], ['fcmToken']);
            }
        } catch (Throwable $erro) {
            $this->registrarErro("notificar $firebaseId", $erro);
        }
    }

    /** Mesmo formato que o app lê em ItemRepository.converter(). */
    private function documentoDoSite(array $l): array {
        $id = (int) $l['id_denuncia'];
        $fuso = new DateTimeZone(date_default_timezone_get());
        $data = new DateTimeImmutable($l['data_denuncia'], $fuso);
        $urlSite = rtrim((string) $this->fs->config('url_site', self::URL_SITE_PADRAO), '/');
        $anonima = (int) $l['anonima_denuncia'] === 1;
        $nome = html_entity_decode((string) $l['nome_usuario'], ENT_QUOTES, 'UTF-8');
        $sobrenome = html_entity_decode((string) $l['sobrenome_usuario'], ENT_QUOTES, 'UTF-8');

        return [
            'usuarioUid' => (string) ($l['firebase_uid'] ?? ''),
            'titulo' => (string) $l['titulo_denuncia'],
            'categoria' => (string) $l['nome_categoria'],
            'descricao' => (string) $l['descricao_denuncia'],
            'endereco' => (string) $l['logradouro_denuncia'],
            // "v" muda quando a foto muda, para o celular não mostrar a foto antiga do cache
            'fotoUri' => $l['tem_foto'] ? "$urlSite/denuncia/imagem?id=$id&v=" . substr($l['hash_foto'], 0, 8) : '',
            'fotoPublicId' => '',
            'status' => (string) $l['status_denuncia'],
            'criadoEm' => $data,
            'dataOcorrencia' => $data->format('Y-m-d'),
            'rua' => (string) $l['logradouro_denuncia'],
            'numero' => (string) ($l['numero_denuncia'] ?? ''),
            'complemento' => (string) ($l['complemento_denuncia'] ?? ''),
            'bairro' => (string) $l['bairro_denuncia'],
            'cidade' => (string) $l['cidade_denuncia'],
            'estado' => (string) $l['estado_denuncia'],
            'cep' => (string) $l['cep_denuncia'],
            'anonima' => $anonima,
            'perfilUsuario' => (string) $l['perfil_usuario'],
            'autorNome' => $anonima ? 'Anônimo' : trim("$nome " . mb_substr($sobrenome, 0, 1) . '.'),
            'origem' => 'web',
            'sincronizado' => true,
            'mysqlId' => $id,
            'idDenuncia' => $id,
        ];
    }

    /** Denúncias apagadas no site somem do app também. */
    private function apagarRemovidasNoSite(): void {
        $sumiram = $this->pdo->query(
            "SELECT s.id_denuncia, s.firebase_id FROM tb_sinc_denuncia s
          LEFT JOIN tb_denuncia d ON d.id_denuncia = s.id_denuncia
              WHERE d.id_denuncia IS NULL LIMIT 20"
        )->fetchAll(PDO::FETCH_ASSOC);
        foreach ($sumiram as $s) {
            try {
                $this->fs->apagar("denuncias/{$s['firebase_id']}");
                $this->executarSql("DELETE FROM tb_sinc_denuncia WHERE id_denuncia = ?", [$s['id_denuncia']]);
                $this->resumo['apagadas']++;
            } catch (Throwable $erro) {
                $this->registrarErro("apagar {$s['firebase_id']}", $erro);
            }
        }
    }

    // ==================================================================
    // Auxiliares
    // ==================================================================

    private function texto($valor, int $limite): string {
        return mb_substr(trim((string) $valor), 0, $limite, 'UTF-8');
    }

    private function valor(string $sql, array $parametros) {
        $consulta = $this->pdo->prepare($sql);
        $consulta->execute($parametros);
        return $consulta->fetchColumn();
    }

    private function executarSql(string $sql, array $parametros): void {
        $this->pdo->prepare($sql)->execute($parametros);
    }

    /** Conta que não pôde ir para o site. Mostra só o começo do uid, sem dados pessoais. */
    private function pendencia(string $uid, string $motivo): void {
        $chave = substr($uid, 0, 6) . '…';
        $this->resumo['pendencias'][$chave] = $motivo;
    }

    private function registrarErro(string $onde, Throwable $erro): void {
        error_log("Sincronização Firebase ($onde): " . $erro->getMessage());
        // mensagem curta e sem o SQL, para aparecer na resposta
        $texto = $erro->getMessage();
        if ($erro instanceof PDOException) {
            $texto = ($erro->getCode() === '23000' && stripos($texto, 'cpf') !== false)
                ? 'CPF repetido recusado pelo banco: rode o banco/permitir-cpf-repetido.sql'
                : 'erro no banco (código ' . $erro->getCode() . ')';
        }
        $this->resumo['erros'][] = $onde . ': ' . mb_substr($texto, 0, 160);
    }
}
