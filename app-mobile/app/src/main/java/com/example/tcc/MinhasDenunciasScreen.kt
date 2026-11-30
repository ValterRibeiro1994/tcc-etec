package com.example.tcc

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.tcc.databinding.ActivityMinhasDenunciasBinding

/** Lista só as denúncias feitas pelo usuário logado, com o status de cada uma. */
class MinhasDenunciasScreen : AppCompatActivity() {

    private lateinit var binding: ActivityMinhasDenunciasBinding
    private val adapter = ItemAdapter(emptyList()) { item -> confirmarRemocao(item) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityMinhasDenunciasBinding.inflate(layoutInflater)
        setContentView(binding.root)
        aplicarMargensDoSistema(binding.main)

        binding.topo.txtTituloTela.text = "Minhas denúncias"
        binding.topo.btnVoltar.setOnClickListener { finish() }

        binding.recyclerMinhas.layoutManager = LinearLayoutManager(this)
        binding.recyclerMinhas.adapter = adapter

        binding.btnFazerDenuncia.setOnClickListener {
            startActivity(Intent(this, ComplaintScreen::class.java))
        }
    }

    // Recarrega ao voltar (ex.: depois de criar uma denúncia nova)
    override fun onResume() {
        super.onResume()
        carregar()
    }

    private fun confirmarRemocao(item: Item) {
        AlertDialog.Builder(this)
            .setTitle("Remover denúncia?")
            .setMessage("\"${item.titulo}\" será removida do app e do site, junto com as respostas. Não dá para desfazer.")
            .setPositiveButton("Remover") { _, _ ->
                ItemRepository.solicitarRemocao(item, {
                    if (isFinishing || isDestroyed) return@solicitarRemocao
                    Toast.makeText(this, "Denúncia removida.", Toast.LENGTH_SHORT).show()
                    carregar()
                }, { mensagem ->
                    if (isFinishing || isDestroyed) return@solicitarRemocao
                    Toast.makeText(this, mensagem, Toast.LENGTH_LONG).show()
                })
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun carregar() {
        ItemRepository.buscarMinhas(
            sucesso = { lista ->
                if (isFinishing || isDestroyed) return@buscarMinhas
                val ordenada = lista.sortedByDescending { it.criadoEm?.seconds ?: 0L }
                adapter.atualizarLista(ordenada)
                Notificacoes.verificarDenuncias(this, ordenada)

                val vazia = ordenada.isEmpty()
                binding.areaVazia.visibility = if (vazia) View.VISIBLE else View.GONE
                binding.recyclerMinhas.visibility = if (vazia) View.GONE else View.VISIBLE
                binding.txtResumo.visibility = if (vazia) View.GONE else View.VISIBLE

                val concluidas = ordenada.count { StatusDenuncia.concluida(it.status) }
                binding.txtResumo.text = when (ordenada.size) {
                    1 -> "1 denúncia · $concluidas concluída"
                    else -> "${ordenada.size} denúncias · $concluidas concluídas"
                }
            },
            erro = { mensagem ->
                if (isFinishing || isDestroyed) return@buscarMinhas
                adapter.atualizarLista(emptyList())
                binding.recyclerMinhas.visibility = View.GONE
                binding.txtResumo.visibility = View.GONE
                binding.areaVazia.visibility = View.VISIBLE
                binding.txtVazio.text = "Não foi possível carregar suas denúncias.\n$mensagem"
            }
        )
    }
}

/** Mesmo ajuste de barras do sistema que as outras telas usam. */
fun aplicarMargensDoSistema(raiz: View) {
    ViewCompat.setOnApplyWindowInsetsListener(raiz) { v, insets ->
        val barras = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        v.setPadding(barras.left, barras.top, barras.right, barras.bottom)
        insets
    }
}
