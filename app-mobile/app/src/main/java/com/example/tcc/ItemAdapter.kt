package com.example.tcc

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.tcc.databinding.ItemCardBinding

/**
 * Cartões de denúncia (Mural e Minhas denúncias).
 * ListAdapter + DiffUtil: ao recarregar, só os cartões que mudaram são redesenhados
 * (antes, notifyDataSetChanged redesenhava e baixava de novo todas as fotos).
 */
class ItemAdapter(
    /** Só "Minhas denúncias" passa isto: mostra o botão Remover nos cartões. */
    private val aoRemover: ((Item) -> Unit)? = null,
    /** Toque no cartão: por padrão abre o detalhe da denúncia. */
    private val aoTocar: ((View, Item) -> Unit) = { v, item -> DetalheDenunciaScreen.abrir(v.context, item.firebaseId) }
) : ListAdapter<Item, ItemAdapter.ItemViewHolder>(Diferenca) {

    class ItemViewHolder(val b: ItemCardBinding) : RecyclerView.ViewHolder(b.root)

    private object Diferenca : DiffUtil.ItemCallback<Item>() {
        override fun areItemsTheSame(antigo: Item, novo: Item) =
            antigo.firebaseId.isNotBlank() && antigo.firebaseId == novo.firebaseId
        override fun areContentsTheSame(antigo: Item, novo: Item) = antigo == novo
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ItemViewHolder(ItemCardBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ItemViewHolder, position: Int) {
        val item = getItem(position)
        with(holder.b) {
            cardTitulo.text = item.titulo
            cardCategoria.text = item.categoria
            cardDescricao.text = item.descricao
            cardEndereco.text = item.endereco
            StatusDenuncia.aplicarEtiqueta(cardStatus, item.status)
            cardTempo.text = StatusDenuncia.tempoRelativo(item.criadoEm)

            root.setOnClickListener { aoTocar(it, item) }

            // igual ao site: denúncia concluída não pode ser removida
            val podeRemover = aoRemover != null && !StatusDenuncia.concluida(item.status)
            btnRemoverDenuncia.visibility = if (podeRemover) View.VISIBLE else View.GONE
            btnRemoverDenuncia.setOnClickListener { aoRemover?.invoke(item) }

            // O Glide baixa (Cloudinary, site ou base64), guarda em cache e mostra.
            // Sem foto: limpa, para o cartão reciclado não mostrar a foto de outra denúncia.
            if (item.fotoUri.isNullOrBlank()) {
                Glide.with(cardFoto).clear(cardFoto)
                cardFoto.setImageDrawable(null)
            } else {
                Glide.with(cardFoto).load(item.fotoUri).centerCrop().into(cardFoto)
            }
        }
    }

    /** Mantido para as telas existentes: troca a lista calculando só as diferenças. */
    fun atualizarLista(novaLista: List<Item>) = submitList(novaLista)
}
