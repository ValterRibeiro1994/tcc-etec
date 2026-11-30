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
