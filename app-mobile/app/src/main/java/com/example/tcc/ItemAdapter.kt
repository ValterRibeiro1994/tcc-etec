package com.example.tcc

import android.graphics.drawable.Drawable
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target

class ItemAdapter(
    private var lista: List<Item>,
    /** Só "Minhas denúncias" passa isto: mostra o botão Remover nos cartões. */
    private val aoRemover: ((Item) -> Unit)? = null
) : RecyclerView.Adapter<ItemAdapter.ItemViewHolder>() {

    class ItemViewHolder(view: View) :
        RecyclerView.ViewHolder(view) {

        val foto: ImageView =
            view.findViewById(R.id.cardFoto)

        val titulo: TextView =
            view.findViewById(R.id.cardTitulo)

        val categoria: TextView =
            view.findViewById(R.id.cardCategoria)

        val descricao: TextView =
            view.findViewById(R.id.cardDescricao)

        val endereco: TextView =
            view.findViewById(R.id.cardEndereco)

        val status: TextView =
            view.findViewById(R.id.cardStatus)

        val tempo: TextView =
            view.findViewById(R.id.cardTempo)

        val remover: View =
            view.findViewById(R.id.btnRemoverDenuncia)
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): ItemViewHolder {

        val view = LayoutInflater
            .from(parent.context)
            .inflate(
                R.layout.item_card,
                parent,
                false
            )

        return ItemViewHolder(view)
    }

    override fun onBindViewHolder(
        holder: ItemViewHolder,
        position: Int
    ) {

        val item = lista[position]

        holder.titulo.text = item.titulo
        holder.categoria.text = item.categoria
        holder.descricao.text = item.descricao
        holder.endereco.text = item.endereco

        holder.status.text = StatusDenuncia.rotulo(item.status)
        holder.tempo.text = StatusDenuncia.tempoRelativo(item.criadoEm)

        // igual ao site: denúncia concluída não pode ser removida
        val podeRemover = aoRemover != null && !StatusDenuncia.concluida(item.status)
        holder.remover.visibility = if (podeRemover) View.VISIBLE else View.GONE
        holder.remover.setOnClickListener { aoRemover?.invoke(item) }

        // setImageURI só abre arquivos do próprio celular; a foto está na
        // internet (Cloudinary), então o Glide baixa, guarda em cache e mostra.
        // Quando não há foto, limpa a imagem para o cartão reciclado não
        // mostrar a foto de outra denúncia.
        if (item.fotoUri.isNullOrBlank()) {
            Glide.with(holder.foto).clear(holder.foto)
            holder.foto.setImageDrawable(null)
        } else {
            // O Glide abre tanto link (Cloudinary) quanto "data:image/...;base64," (site)
            Glide.with(holder.foto)
                .load(item.fotoUri)
                .centerCrop()
                .listener(object : RequestListener<Drawable> {
                    override fun onLoadFailed(
                        e: GlideException?, model: Any?,
                        target: Target<Drawable>, isFirstResource: Boolean
                    ): Boolean {
                        Log.w("ItemAdapter", "Falha ao carregar foto de '${item.titulo}': ${item.fotoUri?.take(80)}", e)
                        return false
                    }

                    override fun onResourceReady(
                        resource: Drawable, model: Any, target: Target<Drawable>?,
                        dataSource: DataSource, isFirstResource: Boolean
                    ): Boolean = false
                })
                .into(holder.foto)
        }
    }

    override fun getItemCount(): Int {
        return lista.size
    }

    fun atualizarLista(novaLista: List<Item>) {
        lista = novaLista
        notifyDataSetChanged()
    }
}