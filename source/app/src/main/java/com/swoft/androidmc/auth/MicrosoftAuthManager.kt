package com.swoft.androidmc.auth

import com.swoft.androidmc.BuildConfig
import com.swoft.androidmc.nativebridge.AccountModel
import com.swoft.androidmc.nativebridge.NativeCore
import com.swoft.androidmc.net.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

data class DeviceCodePrompt(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresInSec: Int,
    val intervalSec: Int,
    val message: String
)

class MicrosoftAuthManager(
    private val clientId: String = BuildConfig.MSA_CLIENT_ID
) {
    companion object {
        private const val DEVICE_CODE_URL =
            "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode"
        private const val TOKEN_URL =
            "https://login.microsoftonline.com/consumers/oauth2/v2.0/token"
        private const val XBL_AUTH_URL =
            "https://user.auth.xboxlive.com/user/authenticate"
        private const val XSTS_AUTH_URL =
            "https://xsts.auth.xboxlive.com/xsts/authorize"
        private const val MC_LOGIN_URL =
            "https://api.minecraftservices.com/authentication/login_with_xbox"
        private const val MC_ENTITLEMENTS_URL =
            "https://api.minecraftservices.com/entitlements/mcstore"
        private const val MC_PROFILE_URL =
            "https://api.minecraftservices.com/minecraft/profile"
        private const val OAUTH_SCOPE = "XboxLive.signin offline_access"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }

    private val activeCalls: MutableSet<Call> = Collections.newSetFromMap(ConcurrentHashMap())

    fun cancelActive() {
        val snapshot = activeCalls.toList()
        snapshot.forEach { runCatching { it.cancel() } }
    }

    suspend fun requestDeviceCode(): Result<DeviceCodePrompt> = withContext(Dispatchers.IO) {
        if (clientId.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Microsoft Client ID is not configured"))
        }
        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("scope", OAUTH_SCOPE)
            .build()
        val req = Request.Builder()
            .url(DEVICE_CODE_URL)
            .post(body)
            .header("Accept", "application/json")
            .build()
        executeJson(req).mapCatching { (code, json) ->
            if (code !in 200..299) {
                val desc = json.optString("error_description").ifBlank { json.optString("error", "HTTP $code") }
                throw IllegalStateException("Microsoft sign-in failed: $desc")
            }
            val deviceCode = json.optString("device_code")
            val userCode = json.optString("user_code")
            val verifyUri = json.optString("verification_uri").ifBlank { "https://www.microsoft.com/link" }
            if (deviceCode.isBlank() || userCode.isBlank()) {
                throw IllegalStateException("Microsoft did not return a device code")
            }
            DeviceCodePrompt(
                deviceCode = deviceCode,
                userCode = userCode,
                verificationUri = verifyUri,
                expiresInSec = json.optInt("expires_in", 900).coerceAtLeast(60),
                intervalSec = json.optInt("interval", 5).coerceIn(2, 30),
                message = json.optString("message")
            )
        }
    }

    suspend fun completeDeviceCodeLogin(
        prompt: DeviceCodePrompt,
        onStatus: (String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val jobHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) cancelActive()
        }
        try {
            val deadlineMs = System.currentTimeMillis() + prompt.expiresInSec * 1000L
            var intervalSec = prompt.intervalSec
            var msaAccess = ""
            var msaRefresh = ""
            var msaExpiresIn = 3600L

            while (System.currentTimeMillis() < deadlineMs) {
                currentCoroutineContext().ensureActive()
                delay(intervalSec * 1000L)
                currentCoroutineContext().ensureActive()

                val form = FormBody.Builder()
                    .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                    .add("client_id", clientId)
                    .add("device_code", prompt.deviceCode)
                    .build()
                val req = Request.Builder()
                    .url(TOKEN_URL)
                    .post(form)
                    .header("Accept", "application/json")
                    .build()

                val (code, json) = executeJson(req).getOrThrow()
                if (code in 200..299) {
                    msaAccess = json.optString("access_token")
                    msaRefresh = json.optString("refresh_token")
                    msaExpiresIn = json.optLong("expires_in", 3600L)
                    if (msaAccess.isNotBlank()) break
                    throw IllegalStateException("Microsoft token response missing access_token")
                }

                when (json.optString("error")) {
                    "authorization_pending" -> continue
                    "slow_down" -> {
                        intervalSec = (intervalSec + 5).coerceAtMost(30)
                        continue
                    }
                    "authorization_declined", "access_denied" -> {
                        return@withContext Result.failure(IllegalStateException("Microsoft sign-in was cancelled"))
                    }
                    "expired_token" -> {
                        return@withContext Result.failure(IllegalStateException("Sign-in code expired. Please try again."))
                    }
                    "bad_verification_code" -> {
                        return@withContext Result.failure(IllegalStateException("Invalid verification code. Please try again."))
                    }
                    else -> {
                        val desc = json.optString("error_description")
                            .ifBlank { json.optString("error", "HTTP $code") }
                        return@withContext Result.failure(IllegalStateException("Microsoft auth error: $desc"))
                    }
                }
            }

            if (msaAccess.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Sign-in timed out. Please try again."))
            }

            completeXboxAndMinecraftChain(msaAccess, msaRefresh, msaExpiresIn, onStatus)
        } catch (ce: CancellationException) {
            cancelActive()
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            jobHandle.dispose()
        }
    }

    suspend fun refreshAccount(
        account: AccountModel,
        onStatus: (String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        if (account.type != "MSA") {
            return@withContext Result.failure(IllegalArgumentException("Only Microsoft accounts can be refreshed"))
        }
        val storedRefresh = NativeCore.getAccountRefreshToken(account.profileId)
        if (storedRefresh.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Session expired for ${account.profileName}. Please sign in with Microsoft again.")
            )
        }
        val jobHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) cancelActive()
        }
        try {
            onStatus("Refreshing Microsoft session...")
            val form = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("client_id", clientId)
                .add("refresh_token", storedRefresh)
                .add("scope", OAUTH_SCOPE)
                .build()
            val req = Request.Builder()
                .url(TOKEN_URL)
                .post(form)
                .header("Accept", "application/json")
                .build()
            val (code, json) = executeJson(req).getOrThrow()
            if (code !in 200..299) {
                val desc = json.optString("error_description").ifBlank { json.optString("error", "HTTP $code") }
                return@withContext Result.failure(
                    IllegalStateException("Microsoft session expired ($desc). Please sign in again.")
                )
            }
            val newAccess = json.optString("access_token")
            val newRefresh = json.optString("refresh_token").ifBlank { storedRefresh }
            val expiresIn = json.optLong("expires_in", 3600L)
            if (newAccess.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Microsoft refresh returned empty token"))
            }
            completeXboxAndMinecraftChain(newAccess, newRefresh, expiresIn, onStatus)
        } catch (ce: CancellationException) {
            cancelActive()
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            jobHandle.dispose()
        }
    }

    private suspend fun completeXboxAndMinecraftChain(
        msaAccessToken: String,
        msaRefreshToken: String,
        msaExpiresIn: Long,
        onStatus: (String) -> Unit
    ): Result<String> {
        val nowSec = System.currentTimeMillis() / 1000L

        onStatus("Authenticating with Xbox Live...")
        val xblPayload = JSONObject().apply {
            put("Properties", JSONObject().apply {
                put("AuthMethod", "RPS")
                put("SiteName", "user.auth.xboxlive.com")
                put("RpsTicket", "d=$msaAccessToken")
            })
            put("RelyingParty", "http://auth.xboxlive.com")
            put("TokenType", "JWT")
        }
        val xblReq = Request.Builder()
            .url(XBL_AUTH_URL)
            .post(xblPayload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json")
            .build()
        val (xblCode, xblJson) = executeJson(xblReq).getOrThrow()
        if (xblCode !in 200..299) {
            return Result.failure(IllegalStateException("Xbox Live authentication failed (HTTP $xblCode)"))
        }
        val xblToken = xblJson.optString("Token")
        val xblUhs = extractXuiField(xblJson, "uhs")
        val xuid = extractXuiField(xblJson, "xid")
        if (xblToken.isBlank() || xblUhs.isBlank()) {
            return Result.failure(IllegalStateException("Xbox Live response missing token or user hash"))
        }

        onStatus("Authorizing Xbox security token (XSTS)...")
        val xstsPayload = JSONObject().apply {
            put("Properties", JSONObject().apply {
                put("SandboxId", "RETAIL")
                put("UserTokens", JSONArray().put(xblToken))
            })
            put("RelyingParty", "rp://api.minecraftservices.com/")
            put("TokenType", "JWT")
        }
        val xstsReq = Request.Builder()
            .url(XSTS_AUTH_URL)
            .post(xstsPayload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json")
            .build()
        val (xstsCode, xstsJson) = executeJson(xstsReq).getOrThrow()
        if (xstsCode !in 200..299) {
            val xerr = xstsJson.optLong("XErr", 0L)
            val reason = when (xerr) {
                2148916233L -> "This Microsoft account has no Xbox profile. Sign in at xbox.com to create one first."
                2148916235L -> "Xbox Live is not available in your country or region."
                2148916236L, 2148916237L -> "Xbox account requires adult verification on xbox.com."
                2148916238L -> "Child accounts must be added to a Microsoft Family group by an adult before signing in."
                else -> "Xbox XSTS authorization failed (HTTP $xstsCode${if (xerr != 0L) ", XErr $xerr" else ""})"
            }
            return Result.failure(IllegalStateException(reason))
        }
        val xstsToken = xstsJson.optString("Token")
        val xstsUhs = extractXuiField(xstsJson, "uhs").ifBlank { xblUhs }
        val resolvedXuid = extractXuiField(xstsJson, "xid").ifBlank { xuid }
        if (xstsToken.isBlank()) {
            return Result.failure(IllegalStateException("XSTS response missing token"))
        }

        onStatus("Signing in to Minecraft Services...")
        val mcPayload = JSONObject().apply {
            put("identityToken", "XBL3.0 x=$xstsUhs;$xstsToken")
        }
        val mcReq = Request.Builder()
            .url(MC_LOGIN_URL)
            .post(mcPayload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json")
            .build()
        val (mcCode, mcJson) = executeJson(mcReq).getOrThrow()
        if (mcCode == 403) {
            return Result.failure(
                IllegalStateException(
                    "Mojang API approval pending for this Client ID (HTTP 403). " +
                        "Once Mojang approves your submission at aka.ms/mce-reviewappid, sign-in will work automatically."
                )
            )
        }
        if (mcCode !in 200..299) {
            val errMsg = mcJson.optString("errorMessage").ifBlank { mcJson.optString("error", "HTTP $mcCode") }
            return Result.failure(IllegalStateException("Minecraft Services login failed: $errMsg"))
        }
        val mcAccessToken = mcJson.optString("access_token")
        val mcExpiresIn = mcJson.optLong("expires_in", 86400L)
        if (mcAccessToken.isBlank()) {
            return Result.failure(IllegalStateException("Minecraft Services returned empty access token"))
        }

        onStatus("Verifying Minecraft: Java Edition ownership...")
        val entReq = Request.Builder()
            .url(MC_ENTITLEMENTS_URL)
            .get()
            .header("Authorization", "Bearer $mcAccessToken")
            .header("Accept", "application/json")
            .build()
        val (entCode, entJson) = executeJson(entReq).getOrThrow()
        if (entCode !in 200..299) {
            return Result.failure(IllegalStateException("Failed to verify Minecraft ownership (HTTP $entCode)"))
        }
        val entItems = entJson.optJSONArray("items")
        var hasStoreEntitlement = false
        if (entItems != null) {
            for (i in 0 until entItems.length()) {
                val itemName = entItems.optJSONObject(i)?.optString("name").orEmpty()
                if (itemName == "product_minecraft" || itemName == "game_minecraft") {
                    hasStoreEntitlement = true
                    break
                }
            }
        }

        onStatus("Fetching Mojang profile...")
        val profReq = Request.Builder()
            .url(MC_PROFILE_URL)
            .get()
            .header("Authorization", "Bearer $mcAccessToken")
            .header("Accept", "application/json")
            .build()
        val (profCode, profJson) = executeJson(profReq).getOrThrow()
        if (profCode == 404) {
            val msg = if (hasStoreEntitlement) {
                "Your account owns Minecraft, but no Java profile exists yet. Choose your username on minecraft.net first."
            } else {
                "This Microsoft account does not own Minecraft: Java Edition."
            }
            return Result.failure(IllegalStateException(msg))
        }
        if (profCode !in 200..299) {
            return Result.failure(IllegalStateException("Failed to fetch Minecraft profile (HTTP $profCode)"))
        }

        val profileId = profJson.optString("id").trim()
        val profileName = profJson.optString("name").trim()
        if (profileId.isBlank() || profileName.isBlank()) {
            return Result.failure(IllegalStateException("Mojang returned an incomplete Minecraft profile"))
        }

        var skinUrl = ""
        var skinVariant = "CLASSIC"
        val skins = profJson.optJSONArray("skins")
        if (skins != null) {
            for (i in 0 until skins.length()) {
                val sk = skins.optJSONObject(i) ?: continue
                if (sk.optString("state").equals("ACTIVE", ignoreCase = true) || skinUrl.isBlank()) {
                    skinUrl = sk.optString("url")
                    skinVariant = if (sk.optString("variant").equals("SLIM", ignoreCase = true)) "SLIM" else "CLASSIC"
                    if (sk.optString("state").equals("ACTIVE", ignoreCase = true)) break
                }
            }
        }

        val accountJson = JSONObject().apply {
            put("type", "MSA")
            put("active", true)
            put("msa", JSONObject().apply {
                put("iat", nowSec)
                put("exp", nowSec + msaExpiresIn)
                put("token", msaAccessToken)
                put("refresh_token", msaRefreshToken)
            })
            put("utoken", JSONObject().apply {
                put("iat", nowSec)
                put("token", xblToken)
                put("extra", JSONObject().apply { put("uhs", xblUhs) })
            })
            if (resolvedXuid.isNotBlank()) {
                put("xrp-main", JSONObject().apply {
                    put("iat", nowSec)
                    put("extra", JSONObject().apply { put("xuid", resolvedXuid) })
                })
            }
            put("xrp-mc", JSONObject().apply {
                put("iat", nowSec)
                put("token", xstsToken)
                put("extra", JSONObject().apply { put("uhs", xstsUhs) })
            })
            put("ygg", JSONObject().apply {
                put("iat", nowSec)
                put("exp", nowSec + mcExpiresIn)
                put("token", mcAccessToken)
            })
            put("profile", JSONObject().apply {
                put("id", profileId)
                put("name", profileName)
                put("skin", JSONObject().apply {
                    put("id", "")
                    put("url", skinUrl)
                    put("variant", skinVariant)
                })
                put("capes", JSONArray())
            })
            put("entitlement", JSONObject().apply {
                put("ownsMinecraft", true)
                put("canPlayMinecraft", true)
            })
        }

        if (!NativeCore.upsertAccountV3(accountJson)) {
            return Result.failure(IllegalStateException("Failed to save Microsoft account locally"))
        }
        return Result.success(profileName)
    }

    private fun extractXuiField(json: JSONObject, key: String): String {
        val xui = json.optJSONObject("DisplayClaims")?.optJSONArray("xui") ?: return ""
        for (i in 0 until xui.length()) {
            val v = xui.optJSONObject(i)?.optString(key).orEmpty()
            if (v.isNotBlank()) return v
        }
        return ""
    }

    private suspend fun executeJson(request: Request): Result<Pair<Int, JSONObject>> {
        currentCoroutineContext().ensureActive()
        val call = HttpClient.client.newCall(request)
        activeCalls.add(call)
        return try {
            call.execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val parsed = runCatching {
                    if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
                }.getOrDefault(JSONObject())
                Result.success(resp.code to parsed)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            activeCalls.remove(call)
        }
    }
}
