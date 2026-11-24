package com.example.rastro.av2

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Falha de cifra ou de autenticação: o dado foi alterado, a chave é outra ou o formato é inválido. */
class CofreException(mensagem: String, causa: Throwable? = null) : Exception(mensagem, causa)

/** Contrato de cifra autenticada em repouso. [aad] amarra o texto cifrado ao seu contexto (o nome do arquivo). */
interface Cofre {
    @Throws(CofreException::class) fun cifrar(claro: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray
    @Throws(CofreException::class) fun decifrar(cifrado: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray
}

/**
 * AES-256-GCM. Saída = IV (12 bytes) ‖ texto cifrado ‖ etiqueta de autenticação (16 bytes).
 *
 * O IV é novo a cada cifragem: com a mesma chave, repetir o IV em GCM revela o XOR de dois textos e
 * permite forjar a etiqueta. Com chave do AndroidKeyStore é o próprio provedor que sorteia o IV
 * ([ivDoProvedor] = true, o Keystore recusa IV escolhido pelo chamador); com chave em memória (testes
 * na JVM) o IV vem de [SecureRandom]. A chave nunca é gravada por esta classe.
 */
class CofreAesGcm(private val chave: SecretKey, private val ivDoProvedor: Boolean = false, private val aleatorio: SecureRandom = SecureRandom()) : Cofre {
    override fun cifrar(claro: ByteArray, aad: ByteArray): ByteArray = try {
        val c = Cipher.getInstance(TRANSFORMACAO)
        if (ivDoProvedor) c.init(Cipher.ENCRYPT_MODE, chave)
        else c.init(Cipher.ENCRYPT_MODE, chave, GCMParameterSpec(ETIQUETA_BITS, ByteArray(IV_BYTES).also(aleatorio::nextBytes)))
        if (aad.isNotEmpty()) c.updateAAD(aad)
        val iv = c.iv
        if (iv.size != IV_BYTES) throw CofreException("IV de tamanho inesperado: ${iv.size}")
        iv + c.doFinal(claro)
    } catch (e: GeneralSecurityException) { throw CofreException("falha ao cifrar", e) }

    override fun decifrar(cifrado: ByteArray, aad: ByteArray): ByteArray {
        if (cifrado.size < IV_BYTES + ETIQUETA_BITS / 8) throw CofreException("texto cifrado curto demais")
        return try {
            val c = Cipher.getInstance(TRANSFORMACAO)
            c.init(Cipher.DECRYPT_MODE, chave, GCMParameterSpec(ETIQUETA_BITS, cifrado, 0, IV_BYTES))
            if (aad.isNotEmpty()) c.updateAAD(aad)
            c.doFinal(cifrado, IV_BYTES, cifrado.size - IV_BYTES)
        } catch (e: GeneralSecurityException) { throw CofreException("falha ao decifrar: dado alterado, contexto errado ou chave diferente", e) }
    }

    companion object {
        const val TRANSFORMACAO = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val ETIQUETA_BITS = 128
    }
}

/**
 * Registro de texto cifrado linha a linha, para arquivos que crescem por anexação (um fixo por segundo).
 * Formato: a primeira linha é o cabeçalho em claro "# RASTRO-CIF1"; cada linha seguinte é
 * Base64(IV ‖ cifrado ‖ etiqueta) de UMA linha do registro original. O nome do arquivo entra como AAD:
 * uma linha copiada para outro arquivo não decifra.
 */
object RegistroCifrado {
    const val MARCA = "# RASTRO-CIF1"
    const val EXTENSAO = ".cif"

    fun cifrarLinha(cofre: Cofre, linha: String, nomeArquivo: String): String =
        Base64.getEncoder().encodeToString(cofre.cifrar(linha.toByteArray(Charsets.UTF_8), nomeArquivo.toByteArray(Charsets.UTF_8)))

    fun decifrarLinha(cofre: Cofre, linha: String, nomeArquivo: String): String = try {
        String(cofre.decifrar(Base64.getDecoder().decode(linha.trim()), nomeArquivo.toByteArray(Charsets.UTF_8)), Charsets.UTF_8)
    } catch (e: IllegalArgumentException) { throw CofreException("linha não é Base64", e) }

    fun cifrado(texto: String): Boolean = texto.startsWith(MARCA)

    /**
     * Devolve o registro em claro. Uma última linha que não decifra é tolerada só com
     * [tolerarUltimaLinha] (gravação interrompida no meio da linha); qualquer outra falha é erro.
     */
    fun decifrar(cofre: Cofre, texto: String, nomeArquivo: String, tolerarUltimaLinha: Boolean = true): String {
        val linhas = texto.lines().drop(1).filter { it.isNotBlank() }
        val saida = StringBuilder()
        linhas.forEachIndexed { i, l ->
            try { saida.append(decifrarLinha(cofre, l, nomeArquivo)).append('\n') }
            catch (e: CofreException) { if (!(tolerarUltimaLinha && i == linhas.lastIndex)) throw CofreException("linha ${i + 2}: ${e.message}", e) }
        }
        return saida.toString()
    }
}
