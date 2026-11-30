package com.example.tcc

import android.text.format.DateUtils
import com.google.firebase.Timestamp
import java.text.Normalizer

/**
 * Status usados pelo site/MySQL: "pendente", "em analise", "em andamento", "concluida".
 * Aqui eles viram texto bonito para a tela e o tempo vira "há 5 minutos".
 */
object StatusDenuncia {

    /** Tira acentos, "_" e maiúsculas: "Em_Análise" -> "em analise". */
    fun normalizar(status: String): String =
        Normalizer.normalize(status, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace('_', ' ')
            .trim()
            .lowercase()

    fun rotulo(status: String): String = when (normalizar(status)) {
        "", "pendente" -> "Pendente"
        "em analise", "analise" -> "Em análise"
        "em andamento", "andamento" -> "Em andamento"
        "concluida", "resolvida" -> "Concluída"
        else -> status.trim().replaceFirstChar { it.uppercase() }
    }

    fun concluida(status: String): Boolean =
        normalizar(status) in setOf("concluida", "resolvida")

    /** Cor de fundo da etiqueta de status (o texto usa R.color.status_texto). */
    fun corEtiqueta(status: String): Int = when (normalizar(status)) {
        "em analise", "analise" -> R.color.status_analise
        "em andamento", "andamento" -> R.color.status_andamento
        "concluida", "resolvida" -> R.color.status_concluida
        else -> R.color.status_pendente
    }

    /** Pinta uma etiqueta (TextView com fundo arredondado) com o texto e a cor do status. */
    fun aplicarEtiqueta(etiqueta: android.widget.TextView, status: String) {
        val ctx = etiqueta.context
        etiqueta.text = rotulo(status)
        etiqueta.backgroundTintList = androidx.core.content.ContextCompat.getColorStateList(ctx, corEtiqueta(status))
        etiqueta.setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.status_texto))
    }

    /** O que esperar em cada etapa (aparece no detalhe da denúncia). */
    fun explicacao(status: String): String = when (normalizar(status)) {
        "em analise", "analise" -> "Um representante da prefeitura está analisando a sua denúncia."
        "em andamento", "andamento" -> "A prefeitura já está trabalhando para resolver o problema."
        "concluida", "resolvida" -> "O problema foi resolvido. Obrigado por ajudar a cidade!"
        else -> "A denúncia foi recebida e aguarda a análise de um representante da prefeitura."
    }

    /** "agora", "há 5 minutos", "há 2 dias"... no idioma do celular. */
    fun tempoRelativo(criadoEm: Timestamp?): String {
        val ms = criadoEm?.toDate()?.time ?: return ""
        return tempoRelativo(ms)
    }

    fun tempoRelativo(ms: Long): String {
        val agora = System.currentTimeMillis()
        if (agora - ms < DateUtils.MINUTE_IN_MILLIS) return "agora"
        return DateUtils.getRelativeTimeSpanString(ms, agora, DateUtils.MINUTE_IN_MILLIS).toString()
    }
}
