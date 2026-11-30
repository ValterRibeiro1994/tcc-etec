package com.example.tcc

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Recebe as notificações que o site manda pelo Firebase Cloud Messaging, mesmo com o app fechado.
 *
 * O site envia mensagens só de DADOS (sem o bloco "notification"), com prioridade alta.
 * Assim o Android sempre chama onMessageReceived, e o app decide: guarda na lista de
 * Notificações e mostra na barra só se a pessoa deixou as notificações ligadas.
 */
class MensagensFcm : FirebaseMessagingService() {

    override fun onMessageReceived(mensagem: RemoteMessage) {
        val dados = mensagem.data
        val titulo = dados["titulo"].orEmpty()
        val texto = dados["mensagem"].orEmpty()
        if (titulo.isBlank() && texto.isBlank()) return

        Notificacoes.registrarRecebida(
            ctx = this,
            id = dados["id"] ?: "push-${System.currentTimeMillis()}",
            tipo = dados["tipo"] ?: "denuncia",
            titulo = titulo,
            mensagem = texto,
            denunciaId = dados["denunciaId"].orEmpty(),
            statusNovo = dados["status"].orEmpty()
        )
    }

    // O token muda de vez em quando (reinstalação, limpeza de dados): avisa o perfil
    override fun onNewToken(token: String) {
        TokenFcm.salvar(token)
    }
}

/** Guarda no perfil (usuarios/{uid}.fcmToken) o endereço deste celular para o site mandar notificações. */
object TokenFcm {

    /** Chame depois do login (o app chama ao abrir o Mural e o Perfil). */
    fun registrar() {
        if (FirebaseAuth.getInstance().currentUser == null) return
        FirebaseMessaging.getInstance().token.addOnSuccessListener { salvar(it) }
    }

    fun salvar(token: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        FirebaseFirestore.getInstance().collection("usuarios").document(uid)
            .set(mapOf("fcmToken" to token), SetOptions.merge())
    }

    /** Ao sair da conta: este celular para de receber as notificações dela. */
    fun remover(depois: () -> Unit) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: run { depois(); return }
        FirebaseFirestore.getInstance().collection("usuarios").document(uid)
            .update("fcmToken", FieldValue.delete())
            .addOnCompleteListener { depois() }
    }
}
