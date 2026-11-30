package com.example.tcc

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.tcc.databinding.ActivityNotificacoesBinding
import com.example.tcc.databinding.ItemNotificacaoBinding

/** Avisos de novidades do app e de mudanças no status das denúncias do usuário. */
class NotificacoesScreen : AppCompatActivity() {

    private lateinit var binding: ActivityNotificacoesBinding
    private val adapter = NotificacaoAdapter { notificacao ->
        // aviso de denúncia: abre o detalhe dela (ou "Minhas denúncias" se não souber qual é)
        if (notificacao.tipo == "denuncia") {
            if (notificacao.denunciaId.isNotBlank()) DetalheDenunciaScreen.abrir(this, notificacao.denunciaId)
            else startActivity(Intent(this, MinhasDenunciasScreen::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityNotificacoesBinding.inflate(layoutInflater)
        setContentView(binding.root)
        aplicarMargensDoSistema(binding.main)

        binding.topo.txtTituloTela.text = "Notificações"
        binding.topo.btnVoltar.setOnClickListener { finish() }
        binding.topo.btnAcaoTopo.text = "Limpar"
        binding.topo.btnAcaoTopo.setOnClickListener { confirmarLimpar() }

        binding.recyclerNotificacoes.layoutManager = LinearLayoutManager(this)
        binding.recyclerNotificacoes.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        Notificacoes.sincronizarNovidades(this)
        mostrar()

        // Busca as denúncias para ver se algum status mudou desde a última vez
        ItemRepository.buscarMinhas(
            sucesso = { lista ->
                if (isFinishing || isDestroyed) return@buscarMinhas
                Notificacoes.verificarDenuncias(this, lista)
                mostrar()
            },
            erro = { _ -> }
        )
    }

    // Ao sair da tela, o que foi visto conta como lido
    override fun onPause() {
        super.onPause()
        Notificacoes.marcarTodasComoLidas(this)
    }

    private fun mostrar() {
        val lista = Notificacoes.listar(this)
        adapter.atualizar(lista)
        val vazia = lista.isEmpty()
        binding.txtSemNotificacoes.visibility = if (vazia) View.VISIBLE else View.GONE
        binding.recyclerNotificacoes.visibility = if (vazia) View.GONE else View.VISIBLE
        binding.topo.btnAcaoTopo.visibility = if (vazia) View.GONE else View.VISIBLE
    }

    private fun confirmarLimpar() {
        AlertDialog.Builder(this)
            .setTitle("Limpar notificações")
            .setMessage("Apagar todas as notificações desta lista?")
            .setPositiveButton("Limpar") { _, _ ->
                Notificacoes.limpar(this)
                mostrar()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}

class NotificacaoAdapter(
    private val aoClicar: (Notificacao) -> Unit
) : RecyclerView.Adapter<NotificacaoAdapter.VH>() {

    private var lista: List<Notificacao> = emptyList()

    class VH(val b: ItemNotificacaoBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemNotificacaoBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val n = lista[position]
        with(holder.b) {
            txtIcone.text = if (n.tipo == "denuncia") "☷" else "📢"
            txtTitulo.text = n.titulo
            txtTitulo.setTypeface(null, if (n.lida) Typeface.NORMAL else Typeface.BOLD)
            txtMensagem.text = n.mensagem
            txtQuando.text = StatusDenuncia.tempoRelativo(n.criadaEm)
            pontoNaoLida.visibility = if (n.lida) View.GONE else View.VISIBLE
            root.setOnClickListener { aoClicar(n) }
        }
    }

    override fun getItemCount() = lista.size

    fun atualizar(nova: List<Notificacao>) {
        lista = nova
        notifyDataSetChanged()
    }
}
