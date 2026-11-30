package com.example.tcc

import android.app.Activity
import android.text.method.LinkMovementMethod
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.text.HtmlCompat

/**
 * Termos de Uso e Política de Privacidade do RelateSBC.
 * Ao mudar o texto de forma importante, troque a VERSAO: ela fica gravada no perfil
 * (termosVersao) junto com a data do aceite (termosAceitosEm).
 */
object Termos {

    const val VERSAO = "2026-11"

    private val TEXTO = """
        <h3>Termos de Uso</h3>
        <p><b>Versão $VERSAO</b> · RelateSBC é um projeto de TCC (Etec) para registrar e acompanhar
        denúncias de problemas urbanos, como buracos, iluminação e coleta de lixo.</p>

        <p><b>1. Aceite.</b> Ao criar uma conta você declara que leu e concorda com estes termos.
        Se não concordar, não crie a conta.</p>

        <p><b>2. Conta.</b> Você é responsável pelos dados informados e por manter sua senha em
        segredo. A mesma conta vale no app e no site.</p>

        <p><b>3. Uso permitido.</b> Registre apenas situações reais, com informações verdadeiras.
        É proibido enviar conteúdo ofensivo, discriminatório, falso, com dados de terceiros ou
        fotos que exponham pessoas sem autorização.</p>

        <p><b>4. Denúncias públicas.</b> Título, descrição, categoria, endereço, foto e status das
        denúncias aparecem no Mural para todos os usuários. Seu nome não aparece quando você marca a
        denúncia como anônima.</p>

        <p><b>5. Moderação.</b> Representantes e administradores podem alterar o status, responder e
        remover denúncias ou contas que descumpram estes termos.</p>

        <p><b>6. Sem garantia de atendimento.</b> O RelateSBC encaminha as denúncias, mas não substitui
        os canais oficiais da prefeitura e não garante prazo ou solução. Em emergências, ligue
        190 (Polícia), 192 (SAMU) ou 193 (Bombeiros).</p>

        <h3>Política de Privacidade</h3>

        <p><b>7. Dados coletados.</b> Nome, sobrenome, e-mail, CPF, cidade e estado do cadastro;
        as denúncias e fotos que você envia; e o identificador do celular para notificações.</p>

        <p><b>8. Para que usamos.</b> Para identificar sua conta, evitar denúncias falsas, mostrar e
        encaminhar as denúncias e avisar sobre mudanças de status. Não vendemos seus dados.</p>

        <p><b>9. Onde ficam.</b> No Firebase (Google), no Cloudinary (fotos) e no banco de dados do site.
        O CPF não é mostrado a outros usuários.</p>

        <p><b>10. Seus direitos (LGPD).</b> Você pode ver e corrigir seus dados em Configurações, remover
        suas denúncias não concluídas e excluir sua conta a qualquer momento.</p>

        <p><b>11. Mudanças.</b> Estes termos podem ser atualizados; a versão nova vale a partir da
        publicação no app.</p>
    """.trimIndent()

    /**
     * Mostra os termos. Com [aoAceitar], o diálogo tem "Aceito" e "Não aceito";
     * sem, é só para leitura (botão "Fechar").
     */
    fun mostrar(activity: Activity, aoAceitar: (() -> Unit)? = null, aoRecusar: (() -> Unit)? = null) {
        val dp = activity.resources.displayMetrics.density
        val texto = TextView(activity).apply {
            text = HtmlCompat.fromHtml(TEXTO, HtmlCompat.FROM_HTML_MODE_COMPACT)
            setTextColor(ContextCompat.getColor(activity, R.color.sbc_texto))
            textSize = 14f
            movementMethod = LinkMovementMethod.getInstance()
            val p = (20 * dp).toInt()
            setPadding(p, (8 * dp).toInt(), p, 0)
        }
        val construtor = AlertDialog.Builder(activity)
            .setTitle("Termos de Uso e Privacidade")
            .setView(ScrollView(activity).apply { addView(texto) })

        if (aoAceitar == null) {
            construtor.setPositiveButton("Fechar", null)
        } else {
            construtor
                .setCancelable(false)
                .setPositiveButton("Aceito") { _, _ -> aoAceitar() }
                .setNegativeButton("Não aceito") { _, _ -> aoRecusar?.invoke() }
        }
        construtor.show()
    }
}
