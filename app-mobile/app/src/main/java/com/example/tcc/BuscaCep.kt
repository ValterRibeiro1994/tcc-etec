package com.example.tcc

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Endereço devolvido pela ViaCEP. Campos podem vir vazios em CEP "geral" de cidade pequena. */
data class EnderecoCep(
    val rua: String,
    val bairro: String,
    val cidade: String,
    val estado: String
)

/**
 * Consulta de CEP na ViaCEP (https://viacep.com.br), gratuita e sem chave.
 * Roda fora da tela principal e devolve o resultado na tela principal.
 */
object BuscaCep {

    private val executor = Executors.newSingleThreadExecutor()
    private val principal = Handler(Looper.getMainLooper())

    fun buscar(cep: String, sucesso: (EnderecoCep) -> Unit, erro: (String) -> Unit) {
        val digitos = Regras.somenteDigitos(cep)
        if (digitos.length != 8) { erro("O CEP deve ter 8 números."); return }

        executor.execute {
            val resultado = runCatching {
                val conexao = URL("https://viacep.com.br/ws/$digitos/json/").openConnection() as HttpURLConnection
                try {
                    conexao.connectTimeout = 8000
                    conexao.readTimeout = 8000
                    if (conexao.responseCode != 200) error("CEP inválido.")
                    val json = JSONObject(conexao.inputStream.bufferedReader().use { it.readText() })
                    // CEP com formato certo mas que não existe: {"erro": true} (ou "true")
                    if (json.optString("erro").equals("true", ignoreCase = true)) error("CEP não encontrado.")
                    EnderecoCep(
                        rua = json.optString("logradouro").trim(),
                        bairro = json.optString("bairro").trim(),
                        cidade = json.optString("localidade").trim(),
                        estado = json.optString("uf").trim().uppercase()
                    )
                } finally {
                    conexao.disconnect()
                }
            }
            principal.post {
                resultado.fold(
                    onSuccess = sucesso,
                    onFailure = { e ->
                        erro(
                            if (e is java.io.IOException) "Sem conexão para buscar o CEP. Preencha o endereço manualmente."
                            else e.message ?: "Não foi possível buscar o CEP."
                        )
                    }
                )
            }
        }
    }
}
