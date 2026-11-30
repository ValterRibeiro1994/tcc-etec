package com.example.tcc

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Notificações na barra do celular. O usuário escolhe em Configurações (ou no aviso do Perfil);
 * no Android 13+ o sistema também precisa liberar a permissão POST_NOTIFICATIONS.
 */
object NotificacoesCelular {

    private const val CANAL = "denuncias"
    private const val PREFS = "Notificacoes"
    private const val CHAVE_ATIVAS = "celular_ativas"
    private const val CHAVE_PERGUNTOU = "celular_perguntou"

    /** O usuário quer receber (escolha dentro do app). */
    fun desejadas(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(CHAVE_ATIVAS, false)

    fun definirDesejadas(ctx: Context, ativas: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(CHAVE_ATIVAS, ativas).apply()
        if (ativas) criarCanal(ctx)
    }

    /** O sistema deixa o app mostrar notificações (permissão + não bloqueadas nos ajustes). */
    fun permitidasPeloSistema(ctx: Context): Boolean {
        val permissao = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        return permissao && NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    fun precisaPedirPermissao(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun ativas(ctx: Context): Boolean = desejadas(ctx) && permitidasPeloSistema(ctx)

    /** Para perguntar só uma vez no Perfil. */
    fun jaPerguntou(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(CHAVE_PERGUNTOU, false)

    fun marcarPerguntado(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(CHAVE_PERGUNTOU, true).apply()
    }

    /** Abre a tela do Android com as notificações deste app (quando a permissão foi negada de vez). */
    fun abrirAjustesDoSistema(ctx: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
    }

    private fun criarCanal(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val canal = NotificationChannel(CANAL, "Denúncias e novidades", NotificationManager.IMPORTANCE_DEFAULT)
            .apply { description = "Mudanças no status das suas denúncias e novidades do app" }
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
    }

    /** Mostra os avisos na barra do celular; tocar abre a tela de Notificações. */
    fun mostrar(ctx: Context, notificacoes: List<Notificacao>) {
        if (notificacoes.isEmpty() || !ativas(ctx)) return
        criarCanal(ctx)

        val abrir = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, NotificacoesScreen::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val gerenciador = NotificationManagerCompat.from(ctx)
        notificacoes.forEach { n ->
            val aviso = NotificationCompat.Builder(ctx, CANAL)
                .setSmallIcon(R.drawable.ic_notificacao)
                .setContentTitle(n.titulo)
                .setContentText(n.mensagem)
                .setStyle(NotificationCompat.BigTextStyle().bigText(n.mensagem))
                .setContentIntent(abrir)
                .setAutoCancel(true)
                .build()
            try {
                gerenciador.notify(n.id.hashCode(), aviso)
            } catch (_: SecurityException) {
                // permissão retirada nos ajustes enquanto o app estava aberto
            }
        }
    }
}
