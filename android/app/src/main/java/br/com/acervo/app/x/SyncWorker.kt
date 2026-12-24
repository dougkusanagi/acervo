package br.com.acervo.app.x

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import br.com.acervo.app.data.BancoLocal
import br.com.acervo.app.data.ErroNuvem
import br.com.acervo.app.data.NuvemClient
import br.com.acervo.app.data.Preferencias
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = Preferencias(applicationContext)
        val contaId = prefs.contaAtivaId ?: return Result.success()
        val banco = BancoLocal(applicationContext)

        if (prefs.syncAutomaticaX && prefs.lerSessaoX() != null) {
            ImportadorX.importar(contaId, banco, prefs, maxPaginas = 3)
        }

        if (prefs.sessaoNuvem(contaId).isNotEmpty()) {
            try {
                NuvemClient.sincronizarConta(contaId, banco, prefs)
            } catch (e: Exception) {
                // Sessão encerrada: repetir não resolve; Conexões pede para entrar de novo.
                if (e is ErroNuvem && e.codigo == "sessao") return Result.success()
                return Result.retry()
            }
        }
        return Result.success()
    }

    companion object {
        private const val NOME_TRABALHO = "acervo_sync_periodico"

        fun agendar(context: Context, ativo: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!ativo) {
                wm.cancelUniqueWork(NOME_TRABALHO)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(NOME_TRABALHO, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}
