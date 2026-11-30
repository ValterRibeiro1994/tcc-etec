<?php

// Cliente mínimo da API REST do Firestore, usando a CONTA DE SERVIÇO do Firebase.
// A conta de serviço não passa pelas regras do Firestore (é o "backend autorizado" que as
// regras citam), por isso a chave fica só no servidor, em app/config-firebase.php.
class FirestoreRest {

    // Firestore + Firebase Authentication (contas que vêm do site) + Cloud Messaging (notificações)
    private const ESCOPO = 'https://www.googleapis.com/auth/datastore https://www.googleapis.com/auth/identitytoolkit'
        . ' https://www.googleapis.com/auth/firebase.messaging';
    private const URL_TOKEN = 'https://oauth2.googleapis.com/token';

    private array $conta;
    private string $raiz;       // projects/{id}/databases/(default)/documents
    private string $base;       // https://firestore.googleapis.com/v1/ + raiz
    private ?string $token = null;

    public function __construct(array $conta) {
        foreach (['project_id', 'client_email', 'private_key'] as $campo) {
            if (empty($conta[$campo]) || !is_string($conta[$campo])) {
                throw new RuntimeException("config-firebase.php sem o campo '$campo'");
            }
        }
        // Se a chave foi colada entre aspas simples, os "\n" ficam como texto e o OpenSSL
        // não reconhece a chave. Aqui viram quebras de linha de verdade.
        $chave = str_replace(["\\n", "\r\n"], "\n", trim($conta['private_key']));
        if (!str_contains($chave, '-----BEGIN PRIVATE KEY-----') || !str_contains($chave, '-----END PRIVATE KEY-----')) {
            throw new RuntimeException("private key incompleta: falta o BEGIN/END PRIVATE KEY");
        }
        if (openssl_pkey_get_private($chave) === false) {
            throw new RuntimeException("private key inválida (OpenSSL não conseguiu ler)");
        }
        $conta['private_key'] = $chave;

        $this->conta = $conta;
        $this->raiz = "projects/{$conta['project_id']}/databases/(default)/documents";
        $this->base = "https://firestore.googleapis.com/v1/" . $this->raiz;
    }

    /** Lê app/config-firebase.php. Sem o arquivo, a sincronização fica desligada (retorna null). */
    public static function carregar(): ?self {
        $arquivo = __DIR__ . '/../config-firebase.php';
        if (!is_file($arquivo)) return null;
        $conta = require $arquivo;
        return is_array($conta) ? new self($conta) : null;
    }

    public function config(string $campo, $padrao = null) {
        return $this->conta[$campo] ?? $padrao;
    }

    // ------------------------------------------------------------------
    // Operações
    // ------------------------------------------------------------------

    /** Documentos de $colecao onde $campo == $valor. Cada item: ['id' => ..., 'dados' => [...]] */
    public function consultar(string $colecao, string $campo, $valor, int $limite = 50): array {
        $corpo = ['structuredQuery' => [
            'from' => [['collectionId' => $colecao]],
            'where' => ['fieldFilter' => [
                'field' => ['fieldPath' => $campo],
                'op' => 'EQUAL',
                'value' => self::codificar($valor),
            ]],
            'limit' => $limite,
        ]];
        $resposta = $this->pedir('POST', $this->base . ':runQuery', $corpo);
        $documentos = [];
        foreach ($resposta as $linha) {
            if (!isset($linha['document'])) continue;
            $documentos[] = self::lerDocumento($linha['document']);
        }
        return $documentos;
    }

    /**
     * Todos os documentos de uma coleção, de 100 em 100 (até $maximo).
     * Cada item: ['id' => ..., 'dados' => [...]]
     */
    public function listar(string $colecao, int $maximo = 1000): array {
        $documentos = [];
        $pagina = null;
        do {
            $url = $this->base . '/' . $this->caminho($colecao) . '?pageSize=100'
                . ($pagina ? '&pageToken=' . rawurlencode($pagina) : '');
            $resposta = $this->pedir('GET', $url);
            foreach ($resposta['documents'] ?? [] as $doc) $documentos[] = self::lerDocumento($doc);
            $pagina = $resposta['nextPageToken'] ?? null;
        } while ($pagina && count($documentos) < $maximo);
        return $documentos;
    }

    /** Um documento ("colecao/id") ou null se não existir. */
    public function obter(string $caminho): ?array {
        try {
            return self::lerDocumento($this->pedir('GET', $this->base . '/' . $this->caminho($caminho)));
        } catch (FirestoreNaoEncontrado $e) {
            return null;
        }
    }

    /**
     * Cria ou atualiza "colecao/id".
     * - $campos = null: substitui o documento inteiro por $dados.
     * - $campos = lista: altera só esses campos; um campo da lista que não esteja em $dados é APAGADO.
     */
    public function gravar(string $caminho, array $dados, ?array $campos = null): void {
        $url = $this->base . '/' . $this->caminho($caminho);
        if ($campos !== null) {
            $url .= '?' . implode('&', array_map(
                fn($c) => 'updateMask.fieldPaths=' . rawurlencode($c), $campos
            ));
        }
        $fields = [];
        foreach ($dados as $nome => $valor) $fields[$nome] = self::codificar($valor);
        $this->pedir('PATCH', $url, ['fields' => (object) $fields]);
    }

    public function apagar(string $caminho): void {
        try {
            $this->pedir('DELETE', $this->base . '/' . $this->caminho($caminho));
        } catch (FirestoreNaoEncontrado $e) {
            // já não existia
        }
    }

    // ------------------------------------------------------------------
    // Conversão PHP <-> valores do Firestore
    // ------------------------------------------------------------------

    public static function codificar($valor): array {
        if ($valor === null) return ['nullValue' => null];
        if (is_bool($valor)) return ['booleanValue' => $valor];
        if (is_int($valor)) return ['integerValue' => (string) $valor];
        if (is_float($valor)) return ['doubleValue' => $valor];
        if ($valor instanceof DateTimeInterface) {
            $utc = (new DateTimeImmutable('@' . $valor->getTimestamp()))->setTimezone(new DateTimeZone('UTC'));
            return ['timestampValue' => $utc->format('Y-m-d\TH:i:s\Z')];
        }
        return ['stringValue' => (string) $valor];
    }

    public static function decodificar(array $valor) {
        if (array_key_exists('nullValue', $valor)) return null;
        if (isset($valor['stringValue'])) return $valor['stringValue'];
        if (isset($valor['booleanValue'])) return (bool) $valor['booleanValue'];
        if (isset($valor['integerValue'])) return (int) $valor['integerValue'];
        if (isset($valor['doubleValue'])) return (float) $valor['doubleValue'];
        if (isset($valor['timestampValue'])) return new DateTimeImmutable($valor['timestampValue']);
        if (isset($valor['mapValue'])) {
            $mapa = [];
            foreach ($valor['mapValue']['fields'] ?? [] as $k => $v) $mapa[$k] = self::decodificar($v);
            return $mapa;
        }
        if (isset($valor['arrayValue'])) {
            return array_map([self::class, 'decodificar'], $valor['arrayValue']['values'] ?? []);
        }
        return null;
    }

    private static function lerDocumento(array $doc): array {
        $dados = [];
        foreach ($doc['fields'] ?? [] as $nome => $valor) $dados[$nome] = self::decodificar($valor);
        $partes = explode('/', $doc['name'] ?? '');
        return ['id' => end($partes), 'dados' => $dados];
    }

    private function caminho(string $caminho): string {
        // só letras, números, "_" e "-" em cada parte (ids do Firestore e "web_123")
        $partes = explode('/', trim($caminho, '/'));
        foreach ($partes as $parte) {
            if (!preg_match('/^[A-Za-z0-9_-]{1,128}$/', $parte)) {
                throw new InvalidArgumentException("Caminho do Firestore inválido: $caminho");
            }
        }
        return implode('/', $partes);
    }

    // ------------------------------------------------------------------
    // Autenticação (JWT RS256 da conta de serviço -> token OAuth2)
    // ------------------------------------------------------------------

    private function token(): string {
        if ($this->token !== null) return $this->token;

        // guarda o token por ~55 min para não pedir um novo a cada sincronização
        $cache = sys_get_temp_dir() . DIRECTORY_SEPARATOR . 'relatesbc-firestore-'
            . md5($this->conta['client_email'] . self::ESCOPO) . '.php';
        if (is_file($cache)) {
            $salvo = @include $cache;
            if (is_array($salvo) && ($salvo['expira'] ?? 0) > time() + 60) {
                return $this->token = $salvo['token'];
            }
        }

        $agora = time();
        $assertion = \Firebase\JWT\JWT::encode([
            'iss' => $this->conta['client_email'],
            'scope' => self::ESCOPO,
            'aud' => self::URL_TOKEN,
            'iat' => $agora,
            'exp' => $agora + 3600,
        ], $this->conta['private_key'], 'RS256');

        [$status, $corpo] = $this->http('POST', self::URL_TOKEN, http_build_query([
            'grant_type' => 'urn:ietf:params:oauth:grant-type:jwt-bearer',
            'assertion' => $assertion,
        ]), ['Content-Type: application/x-www-form-urlencoded']);

        $json = json_decode($corpo, true);
        if ($status !== 200 || empty($json['access_token'])) {
            throw new RuntimeException("Firebase recusou a conta de serviço (HTTP $status)");
        }
        $this->token = $json['access_token'];
        $expira = $agora + (int) ($json['expires_in'] ?? 3600);
        @file_put_contents($cache, '<?php return ' . var_export(['token' => $this->token, 'expira' => $expira], true) . ';', LOCK_EX);
        return $this->token;
    }

    /**
     * Firebase Authentication (Identity Toolkit), ex.: acao "accounts:batchCreate" ou "accounts:lookup".
     */
    public function autenticacao(string $acao, array $corpo): array {
        $url = 'https://identitytoolkit.googleapis.com/v1/projects/' . $this->conta['project_id'] . '/' . $acao;
        return $this->pedir('POST', $url, $corpo, 'Firebase Auth');
    }

    /**
     * Manda uma notificação para um celular pelo Firebase Cloud Messaging (API HTTP v1).
     * Só DADOS e prioridade alta: o app recebe mesmo fechado e decide como mostrar.
     * Retorna false quando o token não vale mais (app desinstalado / outro login).
     */
    public function enviarNotificacao(string $token, array $dados): bool {
        $url = 'https://fcm.googleapis.com/v1/projects/' . $this->conta['project_id'] . '/messages:send';
        $texto = [];
        foreach ($dados as $chave => $valor) $texto[$chave] = (string) $valor; // o FCM só aceita textos
        try {
            $this->pedir('POST', $url, ['message' => [
                'token' => $token,
                'data' => (object) $texto,
                'android' => ['priority' => 'HIGH', 'ttl' => '86400s'],
            ]], 'FCM');
            return true;
        } catch (FirestoreNaoEncontrado $e) {
            return false; // 404 UNREGISTERED: token velho
        } catch (RuntimeException $e) {
            if (stripos($e->getMessage(), 'UNREGISTERED') !== false
                || stripos($e->getMessage(), 'registration-token-not-registered') !== false
                || stripos($e->getMessage(), 'INVALID_ARGUMENT') !== false) {
                return false;
            }
            throw $e;
        }
    }

    private function pedir(string $metodo, string $url, ?array $corpo = null, string $rotulo = 'Firestore'): array {
        $cabecalhos = ['Authorization: Bearer ' . $this->token(), 'Content-Type: application/json'];
        $json = $corpo === null ? null : json_encode($corpo, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
        [$status, $resposta] = $this->http($metodo, $url, $json, $cabecalhos);
        if ($status === 404) throw new FirestoreNaoEncontrado("Não encontrado");
        if ($status < 200 || $status >= 300) {
            // o erro vem como {"error":{...}} ou, no runQuery, como [{"error":{...}}]
            $json = json_decode($resposta, true);
            $erro = $json['error'] ?? ($json[0]['error'] ?? null);
            $mensagem = is_array($erro)
                ? trim(($erro['status'] ?? '') . ': ' . ($erro['message'] ?? ''), ': ')
                : "HTTP $status " . mb_substr(trim(strip_tags($resposta)), 0, 120);
            throw new RuntimeException("$rotulo: HTTP $status - $mensagem");
        }
        return $resposta === '' ? [] : (json_decode($resposta, true) ?? []);
    }

    /** @return array{0:int,1:string} [status HTTP, corpo] */
    private function http(string $metodo, string $url, ?string $corpo, array $cabecalhos): array {
        if (function_exists('curl_init')) {
            $c = curl_init($url);
            curl_setopt_array($c, [
                CURLOPT_CUSTOMREQUEST => $metodo,
                CURLOPT_RETURNTRANSFER => true,
                CURLOPT_HTTPHEADER => $cabecalhos,
                CURLOPT_CONNECTTIMEOUT => 5,
                CURLOPT_TIMEOUT => 15,
            ]);
            if ($corpo !== null) curl_setopt($c, CURLOPT_POSTFIELDS, $corpo);
            $resposta = curl_exec($c);
            $status = (int) curl_getinfo($c, CURLINFO_HTTP_CODE);
            $erro = curl_error($c);
            curl_close($c);
            if ($resposta === false) throw new RuntimeException("Sem conexão com o Firebase: $erro");
            return [$status, (string) $resposta];
        }

        // sem cURL: usa as streams do PHP
        $contexto = stream_context_create(['http' => [
            'method' => $metodo,
            'header' => implode("\r\n", $cabecalhos),
            'content' => $corpo ?? '',
            'timeout' => 15,
            'ignore_errors' => true,
        ]]);
        $resposta = @file_get_contents($url, false, $contexto);
        if ($resposta === false) throw new RuntimeException("Sem conexão com o Firebase");
        $status = 0;
        foreach ($http_response_header ?? [] as $linha) {
            if (preg_match('#^HTTP/\S+\s+(\d{3})#', $linha, $m)) $status = (int) $m[1];
        }
        return [$status, $resposta];
    }
}

class FirestoreNaoEncontrado extends RuntimeException {}
