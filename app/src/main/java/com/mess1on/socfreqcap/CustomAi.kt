// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
package com.mess1on.socfreqcap

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import java.security.KeyStore
import java.util.Timer
import java.util.TimerTask
import java.util.concurrent.Semaphore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

/**
 * User supplied OpenAI compatible provider: storage of an encrypted key, a model list,
 * a synthetic self test and one validated suggestion call.
 *
 * Rules that are enforced here and in CustomPolicy:
 *  - the endpoint must be plain HTTPS without user info, query, fragment or dot segments,
 *    and mirrors or redirects are never followed;
 *  - the key is kept as AES-256-GCM ciphertext produced by a non exportable Android
 *    Keystore key whose additional authenticated data is the canonical endpoint, so it
 *    cannot be moved to another address and is never written or logged in clear text;
 *  - only whitelisted, non identifying fields reach the provider: no installation id,
 *    request id, token, account, app package or local path;
 *  - the model never decides scope, target, strategy or domain; those are re-attached
 *    from the validated request after the reply passed strict validation.
 *
 * [saved] only reads four preference strings on the calling thread and never decrypts.
 * [models], [test] and [suggest] block and belong on a worker thread.
 */
internal object CustomAi {
    private const val PREFS = "soc_custom_ai"
    private const val K_BASE = "base"
    private const val K_BOUND = "bound"
    private const val K_MODEL = "model"
    private const val K_SEALED = "sealed"
    private const val ALIAS = "soc-custom-ai"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    private const val CHAT_PATH = "/chat/completions"
    private const val MODELS_PATH = "/models"
    private const val CHAT_LIMIT = 65536
    private const val MODEL_LIST_LIMIT = 131072
    private const val CHAT_SECONDS = 25
    private const val MODELS_SECONDS = 12
    private const val CONNECT_SECONDS = 8
    private const val PROMPT_BOUND = 8192
    private const val PROMPT_OVERHEAD = 512
    private const val REPLY_CHARS = 4096
    private const val USER_AGENT = "Soc-Freqcap"

    private val slots = Semaphore(2)
    private val watchdog = Timer("sf-custom-ai", true)

    private class Fetch(val code: String) : Exception()

    // ------------------------------------------------------------ configuration

    /** Enabled provider, or null. Reads four stored strings only; never touches the Keystore. */
    fun saved(context: Context): Pair<String, String>? {
        val prefs = (context.applicationContext ?: context).getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val base = prefs.getString(K_BASE, null) ?: return null
        val bound = prefs.getString(K_BOUND, null) ?: return null
        val model = prefs.getString(K_MODEL, null) ?: return null
        val sealed = prefs.getString(K_SEALED, null) ?: return null
        if (base != bound || sealed.isEmpty() || base.length > 1024 || !base.startsWith("https://")) return null
        if (!modelOk(model)) return null
        return base to model
    }

    /**
     * Stores the provider. A blank key is only accepted when the canonical endpoint equals
     * the saved one, because the stored ciphertext is bound to that endpoint.
     */
    fun save(context: Context, base: String, model: String, key: String) {
        val canonical = try {
            canonicalBase(base)
        } catch (_: PolicyError) {
            throw IllegalArgumentException("Invalid service address")
        }
        val cleanModel = model.trim()
        if (!modelOk(cleanModel)) throw IllegalArgumentException("Invalid model id")
        val app = context.applicationContext ?: context
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var secret = key.trim()
        if (secret.isEmpty()) {
            val bound = prefs.getString(K_BOUND, null)
            val stored = prefs.getString(K_SEALED, null)
            val reused = if (bound == canonical && !stored.isNullOrEmpty()) decrypt(stored, canonical) else null
            secret = reused ?: throw IllegalArgumentException("Re-enter the key after changing the service address")
        } else if (!keyOk(secret)) {
            throw IllegalArgumentException("Invalid key format")
        }
        val sealed = seal(secret, canonical) ?: throw IllegalStateException("Unable to protect the key")
        val stored = prefs.edit()
            .putString(K_BASE, canonical)
            .putString(K_BOUND, canonical)
            .putString(K_MODEL, cleanModel)
            .putString(K_SEALED, sealed)
            .commit()
        if (!stored) throw IllegalStateException("Unable to store the configuration")
    }

    /** Removes the configuration and destroys the Keystore key that protected the key. */
    fun clear(context: Context) {
        val app = context.applicationContext ?: context
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().remove(K_BASE).remove(K_BOUND).remove(K_MODEL).remove(K_SEALED).commit()
        runCatching {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (store.containsAlias(ALIAS)) store.deleteEntry(ALIAS)
        }
    }

    // ------------------------------------------------------------ calls

    /** Lists model ids from `{base}/models`; an empty list means "type the id by hand". */
    fun models(context: Context, base: String, key: String): List<String> {
        try {
            val canonical = canonicalBase(base)
            val app = context.applicationContext ?: context
            val secret = resolveKey(app, canonical, key) ?: return emptyList()
            if (!slots.tryAcquire()) return emptyList()
            try {
                val raw = fetch(canonical + MODELS_PATH, "GET", secret, null, MODELS_SECONDS, MODEL_LIST_LIMIT)
                return modelsFrom(parseJ(raw, MODEL_LIST_LIMIT))
            } finally {
                slots.release()
            }
        } catch (_: PolicyError) {
            return emptyList()
        } catch (_: JsonFailure) {
            return emptyList()
        } catch (_: Exception) {
            return emptyList()
        }
    }

    /**
     * Sends one synthetic, device free sample and requires a fully valid answer.
     * A blank key reuses the saved key when the endpoint matches.
     */
    fun test(context: Context, base: String, model: String, key: String): Boolean {
        try {
            val canonical = canonicalBase(base)
            val cleanModel = model.trim()
            if (!modelOk(cleanModel)) return false
            val app = context.applicationContext ?: context
            val secret = resolveKey(app, canonical, key) ?: return false
            if (!slots.tryAcquire()) return false
            try {
                val (plan, reply) = converse(canonical, cleanModel, secret, syntheticInput())
                recommendation(plan, reply)
                return true
            } finally {
                slots.release()
            }
        } catch (_: PolicyError) {
            return false
        } catch (_: JsonFailure) {
            return false
        } catch (_: Exception) {
            return false
        }
    }

    /**
     * Produces the same wire shape the built-in service stores: `{"recommendation": {...}}`,
     * ready for SocCloud.suggestion to re-validate. Any failure is reported as
     * `{"ok": false, "error": CODE}` and never carries provider text, the endpoint or the key.
     */
    fun suggest(context: Context, input: JSONObject): JSONObject {
        val app = context.applicationContext ?: context
        try {
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val base = prefs.getString(K_BASE, null)
            val bound = prefs.getString(K_BOUND, null)
            val model = prefs.getString(K_MODEL, null)
            val sealed = prefs.getString(K_SEALED, null)
            if (base == null || model == null || sealed.isNullOrEmpty()) throw PolicyError("AI_KEY_MISSING")
            if (bound != base || !modelOk(model)) throw PolicyError("AI_KEY_MISSING")
            val secret = decrypt(sealed, base) ?: throw PolicyError("AI_KEY_MISSING")
            val request = fromOrg(input)
            if (!slots.tryAcquire()) throw PolicyError("AI_BUSY")
            try {
                val (plan, reply) = converse(base, model, secret, request)
                val advice = recommendation(plan, reply)
                return JSONObject().put("recommendation", toOrg(advice))
            } finally {
                slots.release()
            }
        } catch (error: PolicyError) {
            return failure(error.code)
        } catch (_: JsonFailure) {
            return failure("AI_INVALID_RESPONSE")
        } catch (_: Exception) {
            return failure("AI_UPSTREAM_FAILED")
        }
    }

    private fun failure(code: String): JSONObject = JSONObject().put("ok", false).put("error", code)

    // ------------------------------------------------------------ exchange

    private fun resolveKey(context: Context, canonical: String, provided: String): String? {
        val given = provided.trim()
        if (given.isNotEmpty()) return if (keyOk(given)) given else null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(K_BOUND, null) != canonical) return null
        val sealed = prefs.getString(K_SEALED, null) ?: return null
        return decrypt(sealed, canonical)
    }

    /**
     * One validated request: shorter frequency tables are tried first when a context bearing
     * request would exceed the prompt bound. No bytes are sent before that bound is met.
     */
    private fun converse(base: String, model: String, secret: String, input: J): Pair<Plan, String> {
        var last: Plan? = null
        for (keep in intArrayOf(Int.MAX_VALUE, 5, 3, 2, 0)) {
            val plan = planFor(input, keep)
            last = plan
            val body = bodyFor(plan, model).toByteArray(Charsets.UTF_8)
            if (body.size + PROMPT_OVERHEAD > PROMPT_BOUND) {
                if (plan.payload.has("context")) continue
                throw PolicyError(if (plan.goal.isNotEmpty()) "CONTEXT_TOO_LARGE" else "AI_UPSTREAM_FAILED")
            }
            val raw = fetch(base + CHAT_PATH, "POST", secret, body, CHAT_SECONDS, CHAT_LIMIT)
            return plan to replyContent(raw)
        }
        throw PolicyError(if (last?.goal?.isNotEmpty() == true) "CONTEXT_TOO_LARGE" else "AI_UPSTREAM_FAILED")
    }

    private fun replyContent(raw: String): String {
        val root = try {
            parseJ(raw, CHAT_LIMIT)
        } catch (_: JsonFailure) {
            throw PolicyError("AI_INVALID_RESPONSE")
        }
        val envelope = root as? J.Obj ?: throw PolicyError("AI_INVALID_RESPONSE")
        val choices = envelope.fields["choices"] as? J.Arr ?: throw PolicyError("AI_INVALID_RESPONSE")
        if (choices.items.size != 1) throw PolicyError("AI_INVALID_RESPONSE")
        val choice = choices.items[0] as? J.Obj ?: throw PolicyError("AI_INVALID_RESPONSE")
        if ((choice.fields["finish_reason"] as? J.Str)?.value != "stop") throw PolicyError("AI_INVALID_RESPONSE")
        val message = choice.fields["message"] as? J.Obj ?: throw PolicyError("AI_INVALID_RESPONSE")
        val refusal = message.fields["refusal"]
        if (refusal != null && refusal !is J.Null && !(refusal is J.Str && refusal.value.isEmpty())) {
            throw PolicyError("AI_INVALID_RESPONSE")
        }
        // Tool and function calls are never accepted, even as an extra field.
        for (name in listOf("tool_calls", "function_call")) {
            val call = message.fields[name]
            if (call != null && call !is J.Null && !(call is J.Arr && call.items.isEmpty())) {
                throw PolicyError("AI_INVALID_RESPONSE")
            }
        }
        val text = (message.fields["content"] as? J.Str)?.value ?: throw PolicyError("AI_INVALID_RESPONSE")
        if (text.length > REPLY_CHARS) throw PolicyError("AI_INVALID_RESPONSE")
        return text
    }

    private fun fetch(url: String, method: String, key: String, body: ByteArray?, seconds: Int, limit: Int): String {
        val connection = try {
            URL(url).openConnection() as? HttpsURLConnection ?: throw Fetch("AI_UPSTREAM_FAILED")
        } catch (_: IOException) {
            throw Fetch("NETWORK_ERROR")
        } catch (_: IllegalArgumentException) {
            throw Fetch("AI_UPSTREAM_FAILED")
        }
        val timer = object : TimerTask() {
            override fun run() { runCatching { connection.disconnect() } }
        }
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = CONNECT_SECONDS * 1000
            connection.readTimeout = seconds * 1000
            connection.requestMethod = method
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Connection", "close")
            // Only the bearer header carries the key; nothing here is ever logged.
            connection.setRequestProperty("Authorization", "Bearer " + key)
            watchdog.schedule(timer, seconds * 1000L + 2000L)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val status = connection.responseCode
            if (status !in 200..299) {
                // Redirects (3xx) are rejected here together with every other non 2xx answer.
                runCatching { connection.errorStream?.close() }
                throw Fetch(
                    when (status) {
                        401, 403 -> "AI_AUTH_FAILED"
                        429 -> "AI_RATE_LIMITED"
                        402 -> "AI_QUOTA_EXCEEDED"
                        else -> "AI_UPSTREAM_FAILED"
                    }
                )
            }
            if (connection.contentType?.substringBefore(';')?.trim()?.lowercase() != "application/json") {
                throw Fetch("AI_UPSTREAM_FAILED")
            }
            val declared = connection.getHeaderField("Content-Length")?.trim()?.toLongOrNull()
            if (declared != null && declared > limit) throw Fetch("AI_INVALID_RESPONSE")
            val bytes = ByteArrayOutputStream()
            connection.inputStream.use { stream ->
                val buffer = ByteArray(4096)
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    if (bytes.size() + read > limit) throw Fetch("AI_INVALID_RESPONSE")
                    bytes.write(buffer, 0, read)
                }
            }
            return strictUtf8(bytes.toByteArray()) ?: throw Fetch("AI_INVALID_RESPONSE")
        } catch (error: Fetch) {
            throw error
        } catch (_: IOException) {
            throw Fetch("NETWORK_ERROR")
        } catch (_: RuntimeException) {
            throw Fetch("AI_UPSTREAM_FAILED")
        } finally {
            timer.cancel()
            runCatching { connection.disconnect() }
        }
    }

    // ------------------------------------------------------------ keystore

    private fun secretKey(create: Boolean): SecretKey? = runCatching {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val entry = store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry
        if (entry != null) return@runCatching entry.secretKey
        if (!create) return@runCatching null
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        generator.generateKey()
    }.getOrNull()

    private fun seal(plain: String, aad: String): String? = runCatching {
        val key = secretKey(true) ?: return@runCatching null
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val sealed = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val raw = ByteArray(iv.size + sealed.size)
        System.arraycopy(iv, 0, raw, 0, iv.size)
        System.arraycopy(sealed, 0, raw, iv.size, sealed.size)
        Base64.encodeToString(raw, Base64.NO_WRAP)
    }.getOrNull()

    private fun decrypt(sealed: String, aad: String): String? = runCatching {
        val raw = Base64.decode(sealed, Base64.NO_WRAP) ?: return@runCatching null
        if (raw.size <= IV_BYTES + TAG_BITS / 8) return@runCatching null
        val key = secretKey(false) ?: return@runCatching null
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, raw.copyOfRange(0, IV_BYTES)))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val plain = strictUtf8(cipher.doFinal(raw.copyOfRange(IV_BYTES, raw.size))) ?: return@runCatching null
        plain.takeIf { keyOk(it) }
    }.getOrNull()

    // ------------------------------------------------------------ bridge

    private fun fromOrg(value: Any?): J = when (value) {
        null, JSONObject.NULL -> J.Null
        is Boolean -> J.Bool(value)
        is Int -> J.Num(value.toLong(), value.toDouble())
        is Long -> J.Num(value, value.toDouble())
        is Double -> if (value.isFinite()) J.Num(null, value) else J.Null
        is Float -> if (value.isFinite()) J.Num(null, value.toDouble()) else J.Null
        is Number -> if (value.toDouble().isFinite()) J.Num(null, value.toDouble()) else J.Null
        is String -> J.Str(value)
        is JSONObject -> {
            val fields = LinkedHashMap<String, J>()
            val names = value.keys()
            while (names.hasNext()) {
                val name = names.next()
                fields[name] = fromOrg(value.opt(name))
            }
            J.Obj(fields)
        }
        is JSONArray -> J.Arr((0 until value.length()).map { index -> fromOrg(value.opt(index)) })
        else -> J.Null
    }

    private fun toOrg(value: J): Any = when (value) {
        is J.Null -> JSONObject.NULL
        is J.Bool -> value.value
        is J.Str -> value.value
        is J.Num -> {
            val integral = value.integral
            if (integral == null) value.real
            else if (integral in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) integral.toInt()
            else integral
        }
        is J.Arr -> JSONArray().also { array -> for (item in value.items) array.put(toOrg(item)) }
        is J.Obj -> JSONObject().also { obj ->
            for ((name, item) in value.fields) obj.put(name, toOrg(item))
        }
    }
}
