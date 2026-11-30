package com.example.tcc

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.tcc.databinding.ActivityUsersScreenBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

class UsersScreen : AppCompatActivity() {

    private lateinit var binding: ActivityUsersScreenBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        binding = ActivityUsersScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { v, insets ->

            val systemBars =
                insets.getInsets(
                    WindowInsetsCompat.Type.systemBars()
                )

            v.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                systemBars.bottom
            )

            insets
        }

        // Antes só lia o que o login do Google salvava no celular; quem entrava com e-mail
        // via "Usuário / Email não informado". Agora mostra o salvo e busca o perfil no Firebase.
        val sharedPref = getSharedPreferences("DadosDoUsuario", Context.MODE_PRIVATE)
        mostrarUsuario(
            sharedPref.getString("Nome_salvo", "").orEmpty(),
            FirebaseAuth.getInstance().currentUser?.email
                ?: sharedPref.getString("email_salvo", "").orEmpty()
        )
        carregarPerfil()

        carregarEstatisticas()

        binding.btnLogout.setOnClickListener {
            // Antes só trocava de tela; agora sai do Firebase de verdade
            ContaRepository.sair(this)
            finish()
        }

        perguntarNotificacoesUmaVez()

        binding.btnMain.setOnClickListener {

            val intent =
                Intent(
                    this,
                    MainActivity::class.java
                )

            startActivity(intent)

            finish()
        }

        binding.btnDenuncia.setOnClickListener {

            val intent =
                Intent(
                    this,
                    ComplaintScreen::class.java
                )

            startActivity(intent)

            finish()
        }

        binding.btnUser.setOnClickListener {

        }


        binding.btnMinhasDenuncias.setOnClickListener {
            startActivity(Intent(this, MinhasDenunciasScreen::class.java))
        }

        binding.btnNotificacoes.setOnClickListener {
            startActivity(Intent(this, NotificacoesScreen::class.java))
        }

        binding.btnConfiguracoes.setOnClickListener {
            startActivity(Intent(this, ConfiguracoesScreen::class.java))
        }
    }

    private fun mostrarUsuario(nome: String, email: String) {
        binding.txtName.text = nome.ifBlank { "Usuário" }
        binding.txtEmail.text = email.ifBlank { "Email não informado" }
        binding.txtInicial.text = nome.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "U"
    }

    /** Nome do perfil (usuarios/{uid}) e e-mail do login; guarda no celular para abrir mais rápido. */
    private fun carregarPerfil() {
        val usuario = FirebaseAuth.getInstance().currentUser ?: return
        FirebaseFirestore.getInstance().collection("usuarios").document(usuario.uid).get()
            .addOnSuccessListener { doc ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                val nome = listOf(doc.getString("nome"), doc.getString("sobrenome"))
                    .filterNot { it.isNullOrBlank() }.joinToString(" ")
                    .ifBlank { usuario.displayName.orEmpty() }
                val email = usuario.email ?: doc.getString("email").orEmpty()
                mostrarUsuario(nome, email)
                getSharedPreferences("DadosDoUsuario", Context.MODE_PRIVATE).edit()
                    .putString("Nome_salvo", nome)
                    .putString("email_salvo", email)
                    .apply()
            }
    }

    private fun carregarEstatisticas() {
        ItemRepository.buscarMinhas(
            sucesso = { denuncias ->
                if (isFinishing || isDestroyed) return@buscarMinhas
                val total = denuncias.size
                // O site usa "concluida"; "resolvida" fica por compatibilidade
                val resolvidas = denuncias.count { StatusDenuncia.concluida(it.status) }
                val andamento = total - resolvidas

                binding.txtSolicitacoes.text = total.toString()
                binding.txtResolvidas.text = resolvidas.toString()
                binding.txtAndamento.text = andamento.toString()

                // Aproveita a mesma busca para gerar avisos de mudança de status
                Notificacoes.verificarDenuncias(this, denuncias)
                atualizarBotaoNotificacoes()
            },
            erro = { _ -> }
        )
    }

    // Resposta da janela do Android "Permitir notificações?"
    private val pedirPermissaoNotificacao =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { permitiu ->
            NotificacoesCelular.definirDesejadas(this, permitiu)
            Toast.makeText(
                this,
                if (permitiu) "Notificações ativadas!" else "Tudo bem. Você pode ativar depois em Configurações.",
                Toast.LENGTH_SHORT
            ).show()
        }

    /** Na primeira vez que abre o Perfil, pergunta se pode mandar notificações no celular. */
    private fun perguntarNotificacoesUmaVez() {
        if (NotificacoesCelular.jaPerguntou(this) || NotificacoesCelular.desejadas(this)) return
        NotificacoesCelular.marcarPerguntado(this)

        AlertDialog.Builder(this)
            .setTitle("Ativar notificações?")
            .setMessage("Podemos avisar no seu celular quando o status de uma denúncia sua mudar e quando houver novidades no app.")
            .setPositiveButton("Ativar") { _, _ ->
                if (NotificacoesCelular.permitidasPeloSistema(this)) {
                    NotificacoesCelular.definirDesejadas(this, true)
                    Toast.makeText(this, "Notificações ativadas!", Toast.LENGTH_SHORT).show()
                } else if (NotificacoesCelular.precisaPedirPermissao()) {
                    pedirPermissaoNotificacao.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    // Android antigo com notificações bloqueadas nos ajustes
                    NotificacoesCelular.definirDesejadas(this, true)
                    NotificacoesCelular.abrirAjustesDoSistema(this)
                }
            }
            .setNegativeButton("Agora não") { _, _ ->
                Toast.makeText(this, "Você pode ativar depois em Configurações.", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun atualizarBotaoNotificacoes() {
        val naoLidas = Notificacoes.naoLidas(this)
        binding.btnNotificacoes.text =
            if (naoLidas > 0) "🔔   Notificações ($naoLidas)" else "🔔   Notificações"
    }

    override fun onResume() {
        super.onResume()

        Notificacoes.sincronizarNovidades(this)
        atualizarBotaoNotificacoes()
        TokenFcm.registrar()
        carregarEstatisticas()
    }
}