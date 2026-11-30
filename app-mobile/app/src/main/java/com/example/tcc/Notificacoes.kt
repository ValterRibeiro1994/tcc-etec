package com.example.tcc

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

data class Notificacao(
    val id: String,
    /** "app" = novidade do aplicativo; "denuncia" = algo mudou numa denúncia do usuário */
    val tipo: String,
    val titulo: String,
    val mensagem: String,
    val criadaEm: Long,
    val lida: Boolean = false,
    /** firebaseId da denúncia, quando o aviso é sobre uma denúncia */
    val denunciaId: String = ""
)

/**
 * Notificações dentro do app, guardadas no celular (SharedPreferences), separadas por usuário.
 *
 * - Novidades do app: a lista NOVIDADES_APP abaixo. Para avisar uma atualização nova,
 *   basta acrescentar um item com um id novo: ele aparece como não lido para todo mundo.
 * - Denúncias: o app lembra o último status visto de cada denúncia do usuário. Quando o
 *   status muda (ex.: o representante passou para "em andamento" no site), vira um aviso.
 */
object Notificacoes {

    private data class Novidade(val id: String, val titulo: String, val mensagem: String)

    // A mais nova primeiro. Não reutilize ids.
    private val NOVIDADES_APP = listOf(
        Novidade(
            "app-1.0-perfil",
            "Novidades no seu perfil",
            "Agora você encontra \"Minhas denúncias\", \"Notificações\" e \"Configurações\" na tela de perfil."
        ),
        Novidade(
            "app-1.0-fotos",
            "Fotos das denúncias",
            "O Mural agora mostra as fotos das denúncias, inclusive as que foram feitas pelo site."
        ),
        Novidade(
            "app-1.0-filtros",
            "Filtros do Mural",
            "O Mural e o formulário agora usam as mesmas categorias do site, como Buracos e Pavimentação e Coleta de Lixo."
        ),
        Novidade(
            "app-1.0-modo-escuro",
            "Modo escuro",
            "Ative o modo escuro em Perfil › Configurações."
        )
    )

    private const val PREFS = "Notificacoes"
    private const val MAX_ITENS = 100
    private val gson = Gson()
    private val tipoLista = object : TypeToken<List<Notificacao>>() {}.type
    private val tipoMapa = object : TypeToken<Map<String, String>>() {}.type

    private fun uid(): String = FirebaseAuth.getInstance().currentUser?.uid ?: "anonimo"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------- Leitura ----------

    fun listar(ctx: Context): List<Notificacao> =
        ler(ctx).sortedByDescending { it.criadaEm }

    fun naoLidas(ctx: Context): Int = ler(ctx).count { !it.lida }

    fun marcarTodasComoLidas(ctx: Context) {
        val lista = ler(ctx)
        if (lista.any { !it.lida }) salvar(ctx, lista.map { it.copy(lida = true) })
    }

    fun limpar(ctx: Context) = salvar(ctx, emptyList())

    // ---------- Geração ----------

    /** Acrescenta as novidades do app que este usuário ainda não recebeu. */
    fun sincronizarNovidades(ctx: Context) {
        val chave = "novidades_${uid()}"
        val jaRecebidas = prefs(ctx).getStringSet(chave, emptySet()).orEmpty()
        val novas = NOVIDADES_APP.filter { it.id !in jaRecebidas }
        if (novas.isEmpty()) return

        val agora = System.currentTimeMillis()
        // a primeira da lista fica com o horário mais recente
        val itens = novas.mapIndexed { i, n ->
            Notificacao(id = n.id, tipo = "app", titulo = n.titulo, mensagem = n.mensagem, criadaEm = agora - i)
        }
        salvar(ctx, ler(ctx) + itens)
        prefs(ctx).edit().putStringSet(chave, jaRecebidas + novas.map { it.id }).apply()

        // Na primeira vez são as novidades "de boas-vindas": ficam só na lista do app
        if (jaRecebidas.isNotEmpty()) NotificacoesCelular.mostrar(ctx, itens)
    }

    /**
     * Compara o status atual das denúncias do usuário com o último visto e gera avisos.
     * Na primeira vez só guarda os status (para não encher a lista com denúncias antigas).
     */
    fun verificarDenuncias(ctx: Context, denuncias: List<Item>) {
        val chave = "status_${uid()}"
        val textoSalvo = prefs(ctx).getString(chave, null)
        val anterior: Map<String, String> =
            textoSalvo?.let { runCatching { gson.fromJson<Map<String, String>>(it, tipoMapa) }.getOrNull() }
                ?: emptyMap()
        val primeiraVez = textoSalvo == null

        val atual = denuncias
            .filter { it.firebaseId.isNotBlank() }
            .associate { it.firebaseId to StatusDenuncia.normalizar(it.status) }

        if (!primeiraVez) {
            val agora = System.currentTimeMillis()
            val novos = mutableListOf<Notificacao>()
            denuncias.filter { it.firebaseId.isNotBlank() }.forEach { d ->
                val antes = anterior[d.firebaseId]
                val depois = atual[d.firebaseId] ?: return@forEach
                val titulo = d.titulo.ifBlank { "sua denúncia" }
                when {
                    antes == null -> novos += Notificacao(
                        id = "den-${d.firebaseId}-recebida",
                        tipo = "denuncia",
                        titulo = "Denúncia registrada",
                        mensagem = "\"$titulo\" foi recebida e está ${StatusDenuncia.rotulo(d.status).lowercase()}.",
                        criadaEm = agora,
                        denunciaId = d.firebaseId
                    )
                    antes != depois -> novos += Notificacao(
                        id = "den-${d.firebaseId}-$depois",
                        tipo = "denuncia",
                        titulo = if (StatusDenuncia.concluida(d.status)) "Denúncia concluída ✓" else "Status atualizado",
                        mensagem = "\"$titulo\" mudou de ${StatusDenuncia.rotulo(antes)} para ${StatusDenuncia.rotulo(d.status)}.",
                        criadaEm = agora,
                        denunciaId = d.firebaseId
                    )
                }
            }
            if (novos.isNotEmpty()) {
                // o mesmo status de novo (ex.: voltou e foi de novo) substitui o aviso antigo
                val ids = novos.map { it.id }.toSet()
                salvar(ctx, ler(ctx).filter { it.id !in ids } + novos)
                // e também na barra do celular, se o usuário ativou
                NotificacoesCelular.mostrar(ctx, novos)
            }
        }

        prefs(ctx).edit().putString(chave, gson.toJson(atual)).apply()
    }

    /**
     * Notificação que chegou pelo FCM (mandada pelo site, mesmo com o app fechado).
     * Guarda na lista, mostra na barra (se ativado) e atualiza o último status visto,
     * para verificarDenuncias() não avisar a mesma mudança de novo quando o app abrir.
     */
    fun registrarRecebida(
        ctx: Context, id: String, tipo: String, titulo: String, mensagem: String,
        denunciaId: String, statusNovo: String
    ) {
        val nova = Notificacao(
            id = id, tipo = tipo, titulo = titulo, mensagem = mensagem,
            criadaEm = System.currentTimeMillis(), denunciaId = denunciaId
        )
        salvar(ctx, ler(ctx).filter { it.id != id } + nova)

        if (denunciaId.isNotBlank() && statusNovo.isNotBlank()) {
            val chave = "status_${uid()}"
            val texto = prefs(ctx).getString(chave, null)
            if (texto != null) {   // sem base ainda: a primeira verificação cria
                val mapa = runCatching { gson.fromJson<Map<String, String>>(texto, tipoMapa) }
                    .getOrNull().orEmpty().toMutableMap()
                mapa[denunciaId] = StatusDenuncia.normalizar(statusNovo)
                prefs(ctx).edit().putString(chave, gson.toJson(mapa)).apply()
            }
        }

        NotificacoesCelular.mostrar(ctx, listOf(nova))
    }

    // ---------- Armazenamento ----------

    private fun ler(ctx: Context): List<Notificacao> {
        val texto = prefs(ctx).getString("lista_${uid()}", null) ?: return emptyList()
        return runCatching { gson.fromJson<List<Notificacao>>(texto, tipoLista) }.getOrNull().orEmpty()
    }

    private fun salvar(ctx: Context, lista: List<Notificacao>) {
        val cortada = lista.sortedByDescending { it.criadaEm }.take(MAX_ITENS)
        prefs(ctx).edit().putString("lista_${uid()}", gson.toJson(cortada)).apply()
    }
}
