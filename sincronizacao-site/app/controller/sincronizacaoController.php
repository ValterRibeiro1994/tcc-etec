<?php

// Rota:
//   GET ./sincronizacao/executar -> roda a sincronização app <-> site (no máximo 1x por minuto).
//
// É pública de propósito: o app chama depois de enviar uma denúncia e ao abrir o Mural.
// Não recebe nenhum dado e a trava de 1 minuto impede abuso; a resposta só diz se rodou.
class SincronizacaoController {

    public function executar(array $requisicao) {
        if ($requisicao['metodo'] !== 'GET') {
            return RespostaProcesso::resposta('Método inválido');
        }
        $resultado = SincronizacaoFirebase::talvezExecutar();
        return RespostaProcesso::resposta(
            mensagem: $resultado['executou'] ? 'Sincronização concluída' : ($resultado['motivo'] ?? 'Não executou'),
            resposta: (bool) $resultado['executou'],
            // pendências e erros mostram só o começo do uid e o motivo, sem dados pessoais
            dados: array_intersect_key($resultado, array_flip([
                    'contas_criadas', 'contas_ligadas', 'contas_incompletas', 'contas_do_site',
                    'importadas', 'aguardando_perfil', 'enviadas', 'status', 'apagadas', 'removidas', 'notificacoes',
                    'pendencias', 'erros', 'ultimo_erro_fatal',
                ]))
        );
    }
}
