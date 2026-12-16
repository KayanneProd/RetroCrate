package com.kayanne.retrocrate.data.source.ia

import com.kayanne.retrocrate.data.network.HttpClient
import com.kayanne.retrocrate.data.persistence.ArchiveAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.Request
import java.io.IOException

/**
 * Signs in to archive.org the way its own command-line tool does: the email and password go once,
 * over HTTPS, to archive.org's sign-in service, which answers with the session cookies its website
 * uses. Only those cookies are kept (in [ArchiveAccount]); the password is dropped right away.
 */
object ArchiveSignIn {

    sealed interface Result {
        data class SignedIn(val account: ArchiveAccount) : Result
        /** archive.org said no: [message] is its reason, worded for people. */
        data class Refused(val message: String) : Result
        data object Offline : Result
    }

    private const val URL = "https://archive.org/services/xauthn/?op=login"
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun signIn(email: String, password: String): Result = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(URL)
            .post(FormBody.Builder().add("email", email.trim()).add("password", password).build())
            .build()
        try {
            HttpClient.get().newCall(request).execute().use { response ->
                parse(response.body?.string().orEmpty(), email.trim())
            }
        } catch (e: IOException) {
            Result.Offline
        }
    }

    /** Reads the sign-in service's answer. Internal for tests. */
    internal fun parse(body: String, email: String): Result {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return Result.Refused(GENERIC)
        val success = root["success"]?.jsonPrimitive?.contentOrNull == "true"
        val values = root["values"] as? JsonObject
        val cookies = values?.get("cookies") as? JsonObject
        val user = cookies?.get("logged-in-user")?.jsonPrimitive?.contentOrNull
        val sig = cookies?.get("logged-in-sig")?.jsonPrimitive?.contentOrNull
        if (success && !user.isNullOrBlank() && !sig.isNullOrBlank()) {
            val shown = values["email"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: email
            return Result.SignedIn(ArchiveAccount(shown, user, sig))
        }
        return Result.Refused(reasonFor(values?.get("reason")?.jsonPrimitive?.contentOrNull))
    }

    // archive.org names its reasons in code-like words ("account_not_found", "account_bad_password").
    // They're turned into plain sentences by what they say, so a new reason still reads sensibly.
    private fun reasonFor(reason: String?): String {
        val r = reason.orEmpty().lowercase()
        return when {
            "password" in r -> "That password doesn't match this archive.org account."
            "not_found" in r || "notfound" in r -> "archive.org has no account with that email."
            "verif" in r || "lock" in r || "disabled" in r ->
                "archive.org can't sign this account in yet. Check your email from archive.org, then try again."
            else -> GENERIC
        }
    }

    private const val GENERIC = "archive.org didn't accept that email and password."
}
