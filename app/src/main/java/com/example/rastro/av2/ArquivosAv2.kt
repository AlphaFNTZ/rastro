package com.example.rastro.av2

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Chave dos registros no AndroidKeyStore: AES-256, só GCM, não exportável (o material da chave nunca
 * entra na memória do aplicativo; cifrar e decifrar acontecem dentro do Keystore). Quem copia os
 * arquivos por USB leva texto cifrado sem a chave.
 */
object CofreAndroid {
    private const val ALIAS = "rastro.registros.v1"
    @Volatile private var instancia: Cofre? = null

    /** @throws CofreException se o Keystore não puder criar ou abrir a chave: quem chama NÃO deve gravar em claro. */
    fun obter(): Cofre = instancia ?: synchronized(this) {
        instancia ?: try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (!ks.containsAlias(ALIAS)) {
                KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                    init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                }.generateKey()
            }
            CofreAesGcm(ks.getKey(ALIAS, null) as SecretKey, ivDoProvedor = true).also { instancia = it }
        } catch (e: Exception) { throw CofreException("Keystore indisponível: ${e.message}", e) }
    }
}

/**
 * Escritor de um registro CSV por anexação. Com [cofre], grava "<nome>.cif" cifrado linha a linha
 * ([RegistroCifrado]); sem ele, grava em claro. Seguro para concorrência.
 */
class EscritorRegistro(dir: File, private val nome: String, cabecalho: String, private val cofre: Cofre?) {
    val arquivo: File = File(dir, if (cofre != null) nome + RegistroCifrado.EXTENSAO else nome)
    private var w: BufferedWriter? = null
    @Volatile var erro: String? = null; private set

    init {
        try {
            w = arquivo.bufferedWriter()
            if (cofre != null) { w!!.write(RegistroCifrado.MARCA); w!!.newLine() }
            escrever(cabecalho)
        } catch (e: IOException) { erro = e.message; fechar() }
    }

    @Synchronized fun escrever(linha: String) {
        val saida = w ?: return
        try {
            saida.write(if (cofre != null) RegistroCifrado.cifrarLinha(cofre, linha, nome) else linha)
            saida.newLine(); saida.flush()
        } catch (e: IOException) { erro = e.message } catch (e: CofreException) { erro = e.message }
    }

    @Synchronized fun fechar() { try { w?.close() } catch (e: IOException) { } ; w = null }
}

object ArquivosAv2 {
    fun pastaRegistros(context: Context): File = File(context.getExternalFilesDir(null) ?: context.filesDir, "registros").also { it.mkdirs() }
    fun pastaExportados(context: Context): File = File(pastaRegistros(context), "exportados").also { it.mkdirs() }
    /** Onde procurar o modelo de linguagem (nunca versionado): pasta do app, depois o caminho do roteiro da disciplina. */
    fun pastasModelo(context: Context): List<File> = listOf(
        File(context.getExternalFilesDir(null) ?: context.filesDir, "modelo"), File("/data/local/tmp/edgenode"))

    fun modelo(context: Context): File? = pastasModelo(context).firstNotNullOfOrNull { dir ->
        runCatching { dir.listFiles { f -> f.isFile && f.name.endsWith(".litertlm") && f.canRead() }?.maxByOrNull { it.lastModified() } }.getOrNull()
    }

    /** Nome original (sem ".cif") de um registro. */
    fun nomeClaro(f: File): String = f.name.removeSuffix(RegistroCifrado.EXTENSAO)

    /** Registros com o prefixo dado, cifrados ou não, do mais novo para o mais antigo. */
    fun listar(context: Context, prefixo: String): List<File> =
        pastaRegistros(context).listFiles { f -> f.isFile && f.name.startsWith(prefixo) && (f.name.endsWith(".csv") || f.name.endsWith(".csv" + RegistroCifrado.EXTENSAO)) }
            ?.sortedByDescending { nomeClaro(it) }.orEmpty()

    /** Texto em claro de um registro, decifrando se preciso. A última linha incompleta é tolerada. */
    @Throws(CofreException::class, IOException::class)
    fun lerTexto(f: File): String {
        val texto = f.readText()
        return if (RegistroCifrado.cifrado(texto)) RegistroCifrado.decifrar(CofreAndroid.obter(), texto, nomeClaro(f)) else texto
    }

    /**
     * Exporta em claro, para a pasta "exportados", todos os registros cifrados. É um ato deliberado do
     * usuário para levar os dados à análise; os exportados devem ser apagados depois de copiados.
     * @return (arquivos exportados, arquivos que falharam).
     */
    fun exportar(context: Context): Pair<Int, Int> {
        var ok = 0; var falhas = 0
        val destino = pastaExportados(context)
        pastaRegistros(context).listFiles { f -> f.isFile && f.name.endsWith(RegistroCifrado.EXTENSAO) }?.forEach { f ->
            try { File(destino, nomeClaro(f)).writeText(lerTexto(f)); ok++ } catch (e: Exception) { falhas++ }
        }
        return Pair(ok, falhas)
    }

    fun apagarExportados(context: Context): Int = pastaExportados(context).listFiles()?.count { it.delete() } ?: 0

    /** Registros com posição que ainda estão em claro (por exemplo, a caminhada copiada por adb para a demonstração). */
    private val COM_POSICAO = Regex("^(gnss|observacoes)_.*\\.csv$")

    /**
     * Cifra no lugar os registros com posição que estão em claro na pasta de registros (não nos exportados):
     * grava "<nome>.cif", confere que decifra igual e só então apaga o original.
     * @return quantos arquivos foram cifrados.
     */
    fun cifrarPendentes(context: Context, cofre: Cofre): Int {
        var n = 0
        pastaRegistros(context).listFiles { f -> f.isFile && COM_POSICAO.matches(f.name) }?.forEach { f ->
            try {
                val texto = f.readText()
                if (RegistroCifrado.cifrado(texto)) return@forEach
                val destino = File(f.parentFile, f.name + RegistroCifrado.EXTENSAO)
                if (destino.exists()) return@forEach
                val temp = File(f.parentFile, f.name + ".tmp")
                temp.bufferedWriter().use { w ->
                    w.write(RegistroCifrado.MARCA); w.newLine()
                    texto.lineSequence().filter { it.isNotEmpty() }.forEach { l -> w.write(RegistroCifrado.cifrarLinha(cofre, l, f.name)); w.newLine() }
                }
                val conferido = RegistroCifrado.decifrar(cofre, temp.readText(), f.name, tolerarUltimaLinha = false)
                if (conferido == texto.lineSequence().filter { it.isNotEmpty() }.joinToString("\n", postfix = "\n") && temp.renameTo(destino)) {
                    f.delete(); n++
                } else temp.delete()
            } catch (e: Exception) { File(f.parentFile, f.name + ".tmp").delete() }
        }
        return n
    }
}
