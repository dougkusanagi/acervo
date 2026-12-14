import java.net.URI
import java.security.MessageDigest

val revisao = "2c4055b12046f11709e9df2c122e59ffbdc2f900"
val arquivos = mapOf(
    "onnx/model_quantized.onnx" to "66fc00f5f29afcaff34092e1bdd20008ca3918265a82fb9695a551e510cc4ebc",
    "tokenizer.json" to "b60b6b43406a48bf3638526314f3d232d97058bc93472ff2de930d43686fa441",
)
val pasta = layout.buildDirectory.dir("generated/minilm")
val prepararModelo = tasks.register("prepararModelo") {
    inputs.property("arquivos", arquivos)
    outputs.dir(pasta)
    doLast {
        val modelo = "Xenova/paraphrase-multilingual-MiniLM-L12-v2"
        val cache = File(System.getProperty("user.home"), ".cache/huggingface/hub/models--${modelo.replace("/", "--")}/snapshots/$revisao")
        arquivos.forEach { (nome, hash) ->
            val destino = pasta.get().file(nome.substringAfterLast('/')).asFile
            destino.parentFile.mkdirs()
            val local = cache.resolve(nome)
            val fonte = if (local.isFile) local.inputStream()
                else URI("https://huggingface.co/$modelo/resolve/$revisao/$nome").toURL().openStream()
            val digest = MessageDigest.getInstance("SHA-256")
            java.security.DigestInputStream(fonte, digest).use { input ->
                destino.outputStream().use { input.copyTo(it) }
            }
            check(digest.digest().joinToString("") { "%02x".format(it) } == hash) { "Modelo inválido: $nome" }
        }
    }
}
tasks.named("preBuild") { dependsOn(prepararModelo) }
