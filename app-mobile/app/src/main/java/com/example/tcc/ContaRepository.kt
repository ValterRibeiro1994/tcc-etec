package com.example.tcc

import android.content.Context
import android.content.Intent
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions

/** Ações da tela Configurações sobre a conta do usuário logado. */
object ContaRepository {

    const val SENHA_MIN = 8

    private val auth get() = FirebaseAuth.getInstance()
    private val db get() = FirebaseFirestore.getInstance()

    /** Quem entrou com o Google não tem senha no Firebase. */
    fun temSenha(usuario: FirebaseUser?): Boolean =
        usuario?.providerData?.any { it.providerId == EmailAuthProvider.PROVIDER_ID } == true

    fun temGoogle(usuario: FirebaseUser?): Boolean =
        usuario?.providerData?.any { it.providerId == GoogleAuthProvider.PROVIDER_ID } == true

    // ---------------------------------------------------------------
    // Formas de entrar: uma conta só, com e-mail/senha E Google.
    // Vincular mantém o MESMO uid, então perfil, denúncias, notificações e a conta
    // do site continuam os mesmos, entrando por qualquer uma das formas.
    // ---------------------------------------------------------------

    /** Conecta uma Conta Google à conta logada. [idToken] vem do seletor do Google. */
    fun conectarGoogle(idToken: String, sucesso: () -> Unit, erro: (String) -> Unit) {
        val usuario = auth.currentUser ?: run { erro("Faça login novamente."); return }
        usuario.linkWithCredential(GoogleAuthProvider.getCredential(idToken, null))
            .addOnSuccessListener { sucesso() }
            .addOnFailureListener { e ->
                erro(
                    if (e is FirebaseAuthUserCollisionException)
                        "Essa Conta Google já é outra conta no app. Para conectar aqui, entre nela, " +
                            "exclua a conta em Configurações e depois tente de novo."
                    else traduzir(e)
                )
            }
    }

    /** Para quem entrou com o Google: cria uma senha para também entrar com e-mail e senha. */
    fun criarSenha(senha: String, confirmacao: String, sucesso: () -> Unit, erro: (String) -> Unit) {
        val usuario = auth.currentUser ?: run { erro("Faça login novamente."); return }
        val email = usuario.email ?: run { erro("Sua conta não tem e-mail."); return }
        when {
            senha.length < SENHA_MIN -> { erro("A senha deve ter pelo menos $SENHA_MIN caracteres."); return }
            senha != confirmacao -> { erro("A confirmação não é igual à senha."); return }
        }
        usuario.linkWithCredential(EmailAuthProvider.getCredential(email, senha))
            .addOnSuccessListener { sucesso() }
            .addOnFailureListener { e ->
                erro(
                    if (e is FirebaseAuthUserCollisionException)
                        "Já existe outra conta com o e-mail $email. Exclua aquela conta antes de criar a senha aqui."
                    else traduzir(e)
                )
            }
    }

    fun lerLocalizacao(resultado: (estado: String, cidade: String) -> Unit) {
        val uid = auth.currentUser?.uid ?: return
        db.collection("usuarios").document(uid).get()
            .addOnSuccessListener { doc ->
                resultado(doc.getString("estado").orEmpty(), doc.getString("cidade").orEmpty())
            }
    }

    fun salvarLocalizacao(estado: String, cidade: String, sucesso: () -> Unit, erro: (String) -> Unit) {
        val uid = auth.currentUser?.uid ?: run { erro("Faça login novamente."); return }
        val uf = estado.trim().uppercase()
        val nomeCidade = cidade.trim()
        when {
            uf !in Regras.UFS -> { erro("Escolha um estado."); return }
            nomeCidade.length < 2 || nomeCidade.length > Regras.CIDADE_MAX -> {
                erro("Informe a cidade (até ${Regras.CIDADE_MAX} letras)."); return
            }
        }
        db.collection("usuarios").document(uid)
            .set(mapOf("estado" to uf, "cidade" to nomeCidade), SetOptions.merge())
            .addOnSuccessListener { sucesso() }
            .addOnFailureListener { erro(it.localizedMessage ?: "Erro ao salvar a localização.") }
    }

    /**
     * O Firebase só troca o e-mail depois que o usuário clica no link enviado para o NOVO
     * endereço (verifyBeforeUpdateEmail). Antes disso, confirma a senha atual.
     */
    fun alterarEmail(novoEmail: String, senhaAtual: String, sucesso: () -> Unit, erro: (String) -> Unit) {
        val email = novoEmail.trim()
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches() || email.length > 120) {
            erro("Digite um e-mail válido."); return
        }
        if (email.equals(auth.currentUser?.email, ignoreCase = true)) {
            erro("Esse já é o seu e-mail."); return
        }
        reautenticar(senhaAtual, erro) { usuario ->
            usuario.verifyBeforeUpdateEmail(email)
                .addOnSuccessListener { sucesso() }
                .addOnFailureListener { erro(traduzir(it)) }
        }
    }

    fun alterarSenha(
        senhaAtual: String, novaSenha: String, confirmacao: String,
        sucesso: () -> Unit, erro: (String) -> Unit
    ) {
        when {
            novaSenha.length < SENHA_MIN -> { erro("A nova senha deve ter pelo menos $SENHA_MIN caracteres."); return }
            novaSenha != confirmacao -> { erro("A confirmação não é igual à nova senha."); return }
            novaSenha == senhaAtual -> { erro("A nova senha deve ser diferente da atual."); return }
        }
        reautenticar(senhaAtual, erro) { usuario ->
            usuario.updatePassword(novaSenha)
                .addOnSuccessListener { sucesso() }
                .addOnFailureListener { erro(traduzir(it)) }
        }
    }

    /**
     * Apaga o perfil (usuarios/{uid}) e a conta de login. As denúncias já feitas continuam
     * no Mural, porque são públicas e podem estar sendo atendidas.
     */
    fun excluirConta(senhaAtual: String, sucesso: () -> Unit, erro: (String) -> Unit) {
        reautenticar(senhaAtual, erro) { usuario -> apagar(usuario, sucesso, erro) }
    }

    /**
     * Conta do Google não tem senha: a confirmação é entrar de novo com o Google.
     * [idToken] vem do seletor de contas do Google (Credential Manager).
     */
    fun excluirContaGoogle(idToken: String, sucesso: () -> Unit, erro: (String) -> Unit) {
        val usuario = auth.currentUser ?: run { erro("Faça login novamente."); return }
        usuario.reauthenticate(GoogleAuthProvider.getCredential(idToken, null))
            .addOnSuccessListener { apagar(usuario, sucesso, erro) }
            .addOnFailureListener { erro(traduzir(it)) }
    }

    private fun apagar(usuario: FirebaseUser, sucesso: () -> Unit, erro: (String) -> Unit) {
        db.collection("usuarios").document(usuario.uid).delete()
            .addOnCompleteListener {
                // mesmo se o perfil já não existir (ou as regras negarem), segue para apagar o login
                usuario.delete()
                    .addOnSuccessListener { sucesso() }
                    .addOnFailureListener { erro(traduzir(it)) }
            }
    }

    /** Sai do Firebase, limpa os dados salvos no celular e volta para o login. */
    fun sair(context: Context) {
        val app = context.applicationContext
        var saiu = false
        val concluir = {
            if (!saiu) {
                saiu = true
                auth.signOut()
                app.getSharedPreferences("DadosDoUsuario", Context.MODE_PRIVATE).edit().clear().apply()
                app.startActivity(
                    Intent(app, LoginScreen::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                )
            }
        }
        // tira o token deste celular do perfil ANTES de sair (depois não teria mais permissão);
        // sem internet o Firestore não responde, então sai assim mesmo depois de 3 s
        TokenFcm.remover(concluir)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(concluir, 3000)
    }

    private fun reautenticar(senha: String, erro: (String) -> Unit, depois: (FirebaseUser) -> Unit) {
        val usuario = auth.currentUser ?: run { erro("Faça login novamente."); return }
        val email = usuario.email ?: run { erro("Conta sem e-mail."); return }
        if (!temSenha(usuario)) {
            erro("Sua conta entra com o Google e não tem senha. Faça essa alteração na sua Conta Google.")
            return
        }
        if (senha.isEmpty()) { erro("Digite sua senha atual."); return }
        usuario.reauthenticate(EmailAuthProvider.getCredential(email, senha))
            .addOnSuccessListener { depois(usuario) }
            .addOnFailureListener { erro(traduzir(it)) }
    }

    private fun traduzir(e: Exception): String = when {
        e is FirebaseAuthException && e.errorCode == "ERROR_USER_MISMATCH" ->
            "Escolha a mesma Conta Google com que você entrou no app."
        e is FirebaseAuthWeakPasswordException -> "Senha muito fraca. Use pelo menos $SENHA_MIN caracteres."
        e is FirebaseAuthUserCollisionException -> "Esse e-mail já está em uso por outra conta."
        e is FirebaseAuthInvalidCredentialsException -> "Senha atual incorreta."
        e is FirebaseAuthRecentLoginRequiredException -> "Por segurança, saia e entre de novo antes de fazer isso."
        else -> e.localizedMessage ?: "Não foi possível concluir. Tente novamente."
    }
}
