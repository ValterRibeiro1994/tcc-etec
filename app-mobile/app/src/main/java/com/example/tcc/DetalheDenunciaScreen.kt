package com.example.tcc

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.bumptech.glide.Glide
import com.example.tcc.databinding.ActivityDetalheDenunciaBinding
import com.example.tcc.databinding.ItemComentarioBinding
import com.google.android.material.tabs.TabLayout
import com.google.firebase.auth.FirebaseAuth
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Detalhe de uma denúncia, no estilo da página denuncia/ver?id=N do site:
 * foto (toque para ampliar), categoria, status, título, autor/data/cidade e as abas
 * Detalhes (descrição, local, informações) e Comentários (lidos do site).
 */
class DetalheDenunciaScreen : AppCompatActivity() {

    companion object {
        private const val EXTRA_ID = "firebaseId"

        fun abrir(context: Context, firebaseId: String) {
            if (firebaseId.isBlank()) return
            context.startActivity(Intent(context, DetalheDenunciaScreen::class.java).putExtra(EXTRA_ID, firebaseId))
        }
    }

    private lateinit var binding: ActivityDetalheDenunciaBinding
    private var item: Item? = null
    private var comentariosCarregados = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityDetalheDenunciaBinding.inflate(layoutInflater)
        setContentView(binding.root)
        aplicarMargensDoSistema(binding.main)

        binding.topo.txtTituloTela.text = "Denúncia"
        binding.topo.btnVoltar.setOnClickListener { finish() }

        configurarAbas()

        val id = intent.getStringExtra(EXTRA_ID).orEmpty()
        ItemRepository.buscarPorId(id,
            sucesso = { encontrado ->
                if (isFinishing || isDestroyed) return@buscarPorId
                if (encontrado == null) mostrarMensagem("Esta denúncia não existe mais.")
                else mostrar(encontrado)
            },
            erro = { mensagem ->
                if (isFinishing || isDestroyed) return@buscarPorId
                mostrarMensagem(mensagem)
            })
    }

    private fun mostrarMensagem(texto: String) {
        binding.carregando.visibility = View.GONE
        binding.conteudo.visibility = View.GONE
        binding.txtMensagem.visibility = View.VISIBLE
        binding.txtMensagem.text = texto
    }

    // ================= CABEÇALHO + ABA DETALHES =================

    private fun mostrar(d: Item) {
        item = d
        binding.carregando.visibility = View.GONE
        binding.conteudo.visibility = View.VISIBLE

        // foto
        if (d.fotoUri.isNullOrBlank()) {
            binding.imgFoto.setImageDrawable(null)
            binding.txtSemFoto.visibility = View.VISIBLE
            binding.txtAmpliar.visibility = View.GONE
        } else {
            Glide.with(this).load(d.fotoUri).centerCrop().into(binding.imgFoto)
            binding.imgFoto.setOnClickListener { ampliarFoto(d.fotoUri) }
            binding.txtAmpliar.setOnClickListener { ampliarFoto(d.fotoUri) }
        }

        // etiquetas, título e linha de autor · data · cidade
        binding.txtCategoria.text = d.categoria.ifBlank { "Sem categoria" }
        StatusDenuncia.aplicarEtiqueta(binding.txtStatus, d.status)
        binding.txtTitulo.text = d.titulo
        binding.topo.txtTituloTela.text = if (d.mysqlId > 0) "Denúncia #${d.mysqlId}" else "Denúncia"
        binding.txtMeta.text = listOf(autor(d), dataFormatada(d), d.cidade.ifBlank { null })
            .filterNotNull().joinToString("  ·  ")

        // Descrição
        binding.txtDescricao.text = d.descricao

        // Local
        binding.txtLocal.text = d.endereco.ifBlank { listOf(d.rua, d.numero).filter { it.isNotBlank() }.joinToString(", ") }
        binding.txtCidade.text = listOf(d.cidade, d.estado).filter { it.isNotBlank() }.joinToString(" - ")
        binding.txtCep.text = Regras.somenteDigitos(d.cep).takeIf { it.length == 8 }
            ?.let { "CEP ${it.substring(0, 5)}-${it.substring(5)}" } ?: ""
        binding.btnMapa.setOnClickListener { abrirMapa(d) }

        // Informações
        binding.txtNumero.text = if (d.mysqlId > 0) "Número: #${d.mysqlId}"
            else "Número: aguardando envio ao site"
        binding.txtStatusInfo.text = "Status: ${StatusDenuncia.rotulo(d.status)}"
        binding.txtDataInfo.text = "Data: ${dataFormatada(d) ?: "-"}"
        binding.txtDica.text = StatusDenuncia.explicacao(d.status)
    }

    private fun autor(d: Item): String = when {
        d.anonima -> "Anônimo"
        d.usuarioUid.isNotBlank() && d.usuarioUid == FirebaseAuth.getInstance().currentUser?.uid -> "Você"
        else -> d.autorNome.ifBlank { "Munícipe" }
    }

    private fun dataFormatada(d: Item): String? {
        val dia = runCatching { LocalDate.parse(d.dataOcorrencia) }.getOrNull()
        if (dia != null) return dia.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
        val ms = d.criadoEm?.toDate()?.time ?: return null
        return java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale("pt", "BR")).format(java.util.Date(ms))
    }

    /** Abre o endereço no app de mapas do celular (Google Maps, Waze...). */
    private fun abrirMapa(d: Item) {
        val endereco = listOf(d.endereco.ifBlank { d.rua }, d.cidade, d.estado, "Brasil")
            .filter { it.isNotBlank() }.joinToString(", ")
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(endereco)))
        runCatching { startActivity(intent) }
            .onFailure {
                startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/maps/search/?api=1&query=" + Uri.encode(endereco))))
            }
    }

    /** Foto em tela cheia; toque para fechar. */
    private fun ampliarFoto(url: String?) {
        if (url.isNullOrBlank()) return
        val dialogo = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val imagem = ImageView(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Foto ampliada. Toque para fechar"
            setOnClickListener { dialogo.dismiss() }
        }
        Glide.with(this).load(url).fitCenter().into(imagem)
        dialogo.setContentView(imagem)
        dialogo.show()
    }

    // ================= ABAS =================

    private fun configurarAbas() {
        binding.abas.addTab(binding.abas.newTab().setText("Detalhes"))
        binding.abas.addTab(binding.abas.newTab().setText("Comentários"))
        binding.abas.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(aba: TabLayout.Tab) {
                val comentarios = aba.position == 1
                binding.abaDetalhes.visibility = if (comentarios) View.GONE else View.VISIBLE
                binding.abaComentarios.visibility = if (comentarios) View.VISIBLE else View.GONE
                if (comentarios && !comentariosCarregados) carregarComentarios()
            }
            override fun onTabUnselected(aba: TabLayout.Tab) {}
            override fun onTabReselected(aba: TabLayout.Tab) {}
        })
    }

    // ================= ABA COMENTÁRIOS =================

    private fun carregarComentarios() {
        val d = item ?: return
        comentariosCarregados = true

        // Comentar exige o login do site; o botão abre a mesma denúncia lá
        binding.btnComentarNoSite.visibility = if (d.mysqlId > 0) View.VISIBLE else View.GONE
        binding.btnComentarNoSite.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("${SiteConfig.URL}/denuncia/ver?id=${d.mysqlId}")))
        }

        if (d.mysqlId <= 0) {
            binding.txtComentariosVazio.text =
                "Os comentários aparecem aqui quando a denúncia chegar ao site (leva alguns instantes)."
            return
        }

        binding.txtComentariosVazio.text = "Carregando comentários…"
        ItemRepository.buscarComentarios(d.mysqlId,
            sucesso = { lista ->
                if (isFinishing || isDestroyed) return@buscarComentarios
                binding.abas.getTabAt(1)?.text = "Comentários (${lista.size})"
                binding.txtComentariosVazio.visibility = if (lista.isEmpty()) View.VISIBLE else View.GONE
                binding.txtComentariosVazio.text = "Nenhum comentário ainda."
                binding.listaComentarios.removeAllViews()
                val inflador = LayoutInflater.from(this)
                lista.forEach { c ->
                    val v = ItemComentarioBinding.inflate(inflador, binding.listaComentarios, false)
                    v.txtAutorComentario.text = c.autor
                    v.txtTextoComentario.text = c.texto
                    v.txtDataComentario.text = c.data
                    v.txtPerfilComentario.visibility = if (c.representante) View.VISIBLE else View.GONE
                    binding.listaComentarios.addView(v.root)
                }
            },
            erro = { mensagem ->
                if (isFinishing || isDestroyed) return@buscarComentarios
                comentariosCarregados = false   // tenta de novo ao voltar para a aba
                binding.txtComentariosVazio.visibility = View.VISIBLE
                binding.txtComentariosVazio.text = mensagem
            })
    }
}
