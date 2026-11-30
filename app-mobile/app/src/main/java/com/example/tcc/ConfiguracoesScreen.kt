package com.example.tcc

import android.Manifest
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.lifecycleScope
import com.example.tcc.databinding.ActivityConfiguracoesBinding
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.material.button.MaterialButton
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch

/**
 * Configurações, no mesmo formato da página do site:
 * aparência, notificações no celular, estado e cidade, e-mail, senha, sair e excluir conta.
 */
class ConfiguracoesScreen : AppCompatActivity() {

    private lateinit var binding: ActivityConfiguracoesBinding

    /** Evita que mudar o interruptor pelo código dispare o listener de novo. */
    private var atualizandoSwitch = false

    // Resposta da janela do Android "Permitir que RelateSBC envie notificações?"
    private val pedirPermissao =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { permitiu ->
            if (permitiu) {
                NotificacoesCelular.definirDesejadas(this, true)
                Toast.makeText(this, "Notificações ativadas!", Toast.LENGTH_SHORT).show()
            } else {
                NotificacoesCelular.definirDesejadas(this, false)
                // negou de vez: o Android não mostra mais a janela, só pelos ajustes
                if (!shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                    oferecerAjustesDoSistema()
                }
            }
            atualizarNotificacoes()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityConfiguracoesBinding.inflate(layoutInflater)
        setContentView(binding.root)
        aplicarMargensDoSistema(binding.main)

        binding.topo.txtTituloTela.text = "Configurações"
        binding.topo.btnVoltar.setOnClickListener { finish() }

        configurarAparencia()
        configurarNotificacoes()
        configurarLocalizacao()
        configurarCpf()
        configurarFormasDeEntrar()
        configurarConta()

        val versao = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }
            .getOrNull() ?: "1.0"
        binding.txtVersao.text = "RelateSBC · versão $versao\nTermos de Uso e Privacidade"
        binding.txtVersao.setOnClickListener { Termos.mostrar(this) }
    }

    // Ao voltar dos ajustes do Android, mostra o estado real das notificações
    override fun onResume() {
        super.onResume()
        atualizarNotificacoes()
    }

    // ================= APARÊNCIA =================

    private fun configurarAparencia() {
        // Marca o estado salvo ANTES de ligar o listener, senão ele dispara sozinho
        binding.switchModoEscuro.isChecked = TemaApp.modoEscuroAtivo(this)
        binding.switchModoEscuro.setOnCheckedChangeListener { _, ligado ->
            TemaApp.salvarModoEscuro(this, ligado)
            TemaApp.aplicarTema(ligado)
        }
    }

    // ================= NOTIFICAÇÕES =================

    private fun configurarNotificacoes() {
        binding.switchNotificacoesCelular.setOnCheckedChangeListener { _, ligado ->
            if (atualizandoSwitch) return@setOnCheckedChangeListener
            if (ligado) ativarNotificacoes() else {
                NotificacoesCelular.definirDesejadas(this, false)
                atualizarNotificacoes()
            }
        }
        binding.txtStatusNotificacoes.setOnClickListener {
            if (NotificacoesCelular.desejadas(this) && !NotificacoesCelular.permitidasPeloSistema(this)) {
                NotificacoesCelular.abrirAjustesDoSistema(this)
            }
        }
    }

    private fun ativarNotificacoes() {
        when {
            NotificacoesCelular.permitidasPeloSistema(this) -> {
                NotificacoesCelular.definirDesejadas(this, true)
                atualizarNotificacoes()
            }
            // Android 13+: pergunta "Permitir notificações?"
            NotificacoesCelular.precisaPedirPermissao() ->
                pedirPermissao.launch(Manifest.permission.POST_NOTIFICATIONS)
            // Android antigo com notificações bloqueadas nos ajustes
            else -> {
                NotificacoesCelular.definirDesejadas(this, true)
                oferecerAjustesDoSistema()
                atualizarNotificacoes()
            }
        }
    }

    private fun oferecerAjustesDoSistema() {
        AlertDialog.Builder(this)
            .setTitle("Notificações bloqueadas")
            .setMessage("As notificações do RelateSBC estão desligadas nos ajustes do celular. Quer abrir os ajustes para liberar?")
            .setPositiveButton("Abrir ajustes") { _, _ ->
                NotificacoesCelular.definirDesejadas(this, true)
                NotificacoesCelular.abrirAjustesDoSistema(this)
            }
            .setNegativeButton("Agora não", null)
            .show()
    }

    private fun atualizarNotificacoes() {
        val desejadas = NotificacoesCelular.desejadas(this)
        val permitidas = NotificacoesCelular.permitidasPeloSistema(this)

        atualizandoSwitch = true
        binding.switchNotificacoesCelular.isChecked = desejadas && permitidas
        atualizandoSwitch = false

        binding.txtStatusNotificacoes.text = when {
            desejadas && permitidas -> "Notificações ativadas."
            desejadas -> "Bloqueadas nos ajustes do celular. Toque aqui para liberar."
            else -> "Notificações desativadas."
        }
    }

    // ================= ESTADO E CIDADE =================

    private fun configurarLocalizacao() {
        val opcoes = UFS_COM_NOME.map { (uf, nome) -> "$uf - $nome" }
        binding.edtEstado.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, opcoes))

        ContaRepository.lerLocalizacao { estado, cidade ->
            if (isFinishing || isDestroyed) return@lerLocalizacao
            opcoes.firstOrNull { it.startsWith("$estado ") }?.let { binding.edtEstado.setText(it, false) }
            if (binding.edtCidade.text.isNullOrBlank()) binding.edtCidade.setText(cidade)
        }

        binding.btnSalvarLocalizacao.setOnClickListener { botao ->
            val uf = binding.edtEstado.text.toString().substringBefore(" -").trim()
            executar(botao as MaterialButton, "Localização salva!") { ok, falha ->
                ContaRepository.salvarLocalizacao(uf, binding.edtCidade.text.toString(), ok, falha)
            }
        }
    }

    // ================= CPF =================

    /** O cartão só aparece para quem ainda não tem CPF (ex.: entrou com o Google). */
    private fun configurarCpf() {
        UsuarioRepository().cpfPendente { precisa ->
            if (isFinishing || isDestroyed) return@cpfPendente
            binding.cardCpf.visibility = if (precisa) View.VISIBLE else View.GONE
        }

        binding.btnSalvarCpf.setOnClickListener { botao ->
            binding.campoCpf.error = null
            executar(botao as MaterialButton, null) { ok, falha ->
                UsuarioRepository().salvarCpf(binding.edtCpf.text.toString(), {
                    binding.cardCpf.visibility = View.GONE
                    Toast.makeText(this, "CPF salvo! Sua conta e suas denúncias vão para o site em instantes.",
                        Toast.LENGTH_LONG).show()
                    // pede ao site para levar a conta (e as denúncias que estavam esperando) agora
                    ItemRepository.pedirSincronizacao()
                    ok()
                }, { mensagem ->
                    binding.campoCpf.error = mensagem
                    falha(mensagem)
                })
            }
        }
    }

    // ================= CONTA =================

    private fun configurarConta() {
        val usuario = FirebaseAuth.getInstance().currentUser
        val email = usuario?.email.orEmpty()
        binding.txtContaConectada.text =
            if (email.isNotBlank()) "Encerra a sessão neste celular.\nConectado como $email"
            else "Encerra a sessão neste celular."

        // Conta do Google não tem senha: esconde os campos de senha.
        // O botão de excluir continua; a confirmação vira "entrar de novo com o Google".
        val contaGoogle = !ContaRepository.temSenha(usuario)
        if (contaGoogle) {
            val aviso = "Sua conta entra com o Google. E-mail e senha são alterados na sua Conta Google."
            binding.txtEmailAtual.text = aviso
            listOf(binding.campoNovoEmail, binding.campoSenhaEmail, binding.btnAlterarEmail,
                binding.campoSenhaAtual, binding.campoNovaSenha, binding.campoConfirmarSenha,
                binding.btnAlterarSenha, binding.campoSenhaExcluir
            ).forEach { it.visibility = View.GONE }
            binding.txtExcluirInstrucao.text =
                "Essa ação não pode ser desfeita. Para confirmar, escolha de novo a sua Conta Google."
        } else if (email.isNotBlank()) {
            binding.txtEmailAtual.text = "E-mail atual: $email\nDigite o novo e-mail e confirme com a sua senha."
        }

        binding.btnAlterarEmail.setOnClickListener { botao ->
            val novo = binding.edtNovoEmail.text.toString()
            executar(botao as MaterialButton, null) { ok, falha ->
                ContaRepository.alterarEmail(novo, binding.edtSenhaEmail.text.toString(), {
                    binding.edtSenhaEmail.text = null
                    AlertDialog.Builder(this)
                        .setTitle("Confirme o novo e-mail")
                        .setMessage("Enviamos um link para ${novo.trim()}. O e-mail só muda depois que você abrir esse link. Depois, entre de novo com o e-mail novo.")
                        .setPositiveButton("OK", null)
                        .show()
                    ok()
                }, falha)
            }
        }

        binding.btnAlterarSenha.setOnClickListener { botao ->
            executar(botao as MaterialButton, "Senha alterada!") { ok, falha ->
                ContaRepository.alterarSenha(
                    binding.edtSenhaAtual.text.toString(),
                    binding.edtNovaSenha.text.toString(),
                    binding.edtConfirmarSenha.text.toString(),
                    {
                        binding.edtSenhaAtual.text = null
                        binding.edtNovaSenha.text = null
                        binding.edtConfirmarSenha.text = null
                        ok()
                    }, falha
                )
            }
        }

        binding.btnSair.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Sair da conta")
                .setMessage("Deseja sair da sua conta neste celular?")
                .setPositiveButton("Sair") { _, _ -> ContaRepository.sair(this) }
                .setNegativeButton("Cancelar", null)
                .show()
        }

        binding.btnExcluirConta.setOnClickListener { botao ->
            if (contaGoogle) {
                confirmarExclusaoGoogle(botao as MaterialButton)
                return@setOnClickListener
            }
            val senha = binding.edtSenhaExcluir.text.toString()
            if (senha.isEmpty()) {
                binding.campoSenhaExcluir.error = "Digite sua senha para confirmar."
                return@setOnClickListener
            }
            binding.campoSenhaExcluir.error = null
            AlertDialog.Builder(this)
                .setTitle("Excluir conta?")
                .setMessage("Sua conta e seus dados de perfil serão apagados e não será possível recuperá-los. As denúncias que você já fez continuam no Mural.")
                .setPositiveButton("Excluir") { _, _ ->
                    executar(botao as MaterialButton, null) { _, falha ->
                        ContaRepository.excluirConta(senha, {
                            Toast.makeText(this, "Conta excluída.", Toast.LENGTH_LONG).show()
                            ContaRepository.sair(this)
                        }, falha)
                    }
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }
    }

    // Mesmo texto do diálogo de quem tem senha
    private val avisoExclusao =
        "Sua conta e seus dados de perfil serão apagados e não será possível recuperá-los. As denúncias que você já fez continuam no Mural."

    /** Conta Google: confirma, abre o seletor de contas do Google e então apaga. */
    private fun confirmarExclusaoGoogle(botao: MaterialButton) {
        AlertDialog.Builder(this)
            .setTitle("Excluir conta?")
            .setMessage("$avisoExclusao\n\nNa próxima tela, escolha a sua Conta Google para confirmar.")
            .setPositiveButton("Continuar") { _, _ -> excluirComGoogle(botao) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun excluirComGoogle(botao: MaterialButton) {
        escolherContaGoogle(botao) { idToken ->
            executar(botao, null) { _, falha ->
                ContaRepository.excluirContaGoogle(idToken, {
                    Toast.makeText(this@ConfiguracoesScreen, "Conta excluída.", Toast.LENGTH_LONG).show()
                    ContaRepository.sair(this@ConfiguracoesScreen)
                }, falha)
            }
        }
    }

    /**
     * Abre o seletor de contas do Google e entrega o idToken da conta escolhida.
     * Se a pessoa fechar o seletor, não faz nada; erros viram um aviso na tela.
     */
    private fun escolherContaGoogle(botao: MaterialButton, aoEscolher: (idToken: String) -> Unit) {
        val pedido = GetCredentialRequest.Builder()
            .addCredentialOption(
                GetSignInWithGoogleOption.Builder(getString(R.string.default_web_client_id)).build()
            )
            .build()

        botao.isEnabled = false
        lifecycleScope.launch {
            val idToken = try {
                val credencial = CredentialManager.create(this@ConfiguracoesScreen)
                    .getCredential(this@ConfiguracoesScreen, pedido).credential
                if (credencial is CustomCredential &&
                    credencial.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) GoogleIdTokenCredential.createFrom(credencial.data).idToken else null
            } catch (_: GetCredentialCancellationException) {
                botao.isEnabled = true
                return@launch   // fechou o seletor: não faz nada
            } catch (e: Exception) {
                botao.isEnabled = true
                Toast.makeText(this@ConfiguracoesScreen,
                    "Não foi possível falar com o Google: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                return@launch
            }
            botao.isEnabled = true

            if (idToken == null) {
                Toast.makeText(this@ConfiguracoesScreen, "Credencial Google inválida.", Toast.LENGTH_LONG).show()
                return@launch
            }
            aoEscolher(idToken)
        }
    }

    // ================= FORMAS DE ENTRAR =================

    private fun configurarFormasDeEntrar() {
        val usuario = FirebaseAuth.getInstance().currentUser
        val temSenha = ContaRepository.temSenha(usuario)
        val temGoogle = ContaRepository.temGoogle(usuario)

        binding.txtProvedorSenhaStatus.text =
            if (temSenha) "✓ Conectado (${usuario?.email.orEmpty()})" else "Não conectado. Crie uma senha para entrar também com e-mail."
        binding.layoutCriarSenha.visibility = if (temSenha) View.GONE else View.VISIBLE

        val emailGoogle = usuario?.providerData
            ?.firstOrNull { it.providerId == com.google.firebase.auth.GoogleAuthProvider.PROVIDER_ID }?.email
        binding.txtProvedorGoogleStatus.text =
            if (temGoogle) "✓ Conectado${emailGoogle?.let { " ($it)" } ?: ""}" else "Não conectado"
        binding.btnConectarGoogle.visibility = if (temGoogle) View.GONE else View.VISIBLE

        binding.btnConectarGoogle.setOnClickListener { botao ->
            escolherContaGoogle(botao as MaterialButton) { idToken ->
                executar(botao, null) { ok, falha ->
                    ContaRepository.conectarGoogle(idToken, {
                        Toast.makeText(this, "Google conectado! Agora você pode entrar por ele também.",
                            Toast.LENGTH_LONG).show()
                        ok()
                        recreate()   // atualiza o cartão e os campos que dependem da forma de entrar
                    }, falha)
                }
            }
        }

        binding.btnCriarSenha.setOnClickListener { botao ->
            executar(botao as MaterialButton, null) { ok, falha ->
                ContaRepository.criarSenha(
                    binding.edtCriarSenha.text.toString(),
                    binding.edtCriarSenhaConfirmar.text.toString(),
                    {
                        Toast.makeText(this, "Senha criada! Agora você também entra com e-mail e senha.",
                            Toast.LENGTH_LONG).show()
                        ok()
                        recreate()   // mostra "Alterar e-mail/senha", que agora valem para esta conta
                    }, falha
                )
            }
        }
    }

    /** Desliga o botão enquanto espera o Firebase e mostra o resultado. */
    private fun executar(
        botao: MaterialButton,
        mensagemSucesso: String?,
        acao: (ok: () -> Unit, falha: (String) -> Unit) -> Unit
    ) {
        botao.isEnabled = false
        acao({
            if (isFinishing || isDestroyed) return@acao
            botao.isEnabled = true
            mensagemSucesso?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
        }, { erro ->
            if (isFinishing || isDestroyed) return@acao
            botao.isEnabled = true
            Toast.makeText(this, erro, Toast.LENGTH_LONG).show()
        })
    }

    companion object {
        private val UFS_COM_NOME = listOf(
            "AC" to "Acre", "AL" to "Alagoas", "AP" to "Amapá", "AM" to "Amazonas",
            "BA" to "Bahia", "CE" to "Ceará", "DF" to "Distrito Federal", "ES" to "Espírito Santo",
            "GO" to "Goiás", "MA" to "Maranhão", "MT" to "Mato Grosso", "MS" to "Mato Grosso do Sul",
            "MG" to "Minas Gerais", "PA" to "Pará", "PB" to "Paraíba", "PR" to "Paraná",
            "PE" to "Pernambuco", "PI" to "Piauí", "RJ" to "Rio de Janeiro", "RN" to "Rio Grande do Norte",
            "RS" to "Rio Grande do Sul", "RO" to "Rondônia", "RR" to "Roraima", "SC" to "Santa Catarina",
            "SP" to "São Paulo", "SE" to "Sergipe", "TO" to "Tocantins"
        )
    }
}
