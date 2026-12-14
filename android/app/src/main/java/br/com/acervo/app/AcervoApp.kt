package br.com.acervo.app

import android.app.Application
import br.com.acervo.app.data.BuscaSemantica

class AcervoApp : Application() {
    val buscaSemantica by lazy { BuscaSemantica(this) }
}
