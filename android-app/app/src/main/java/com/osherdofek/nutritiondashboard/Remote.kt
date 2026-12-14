package com.osherdofek.nutritiondashboard

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

internal val deploymentPattern = Regex("[A-Za-z0-9_-]{30,180}")
internal val barcodePattern = Regex("(?:[0-9]{8}|[0-9]{12,14})")
internal val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS)
    .readTimeout(65, TimeUnit.SECONDS).callTimeout(80, TimeUnit.SECONDS)
    .followRedirects(false).retryOnConnectionFailure(false).build()

internal class GoogleAccess(context: Context) {
    private val client = Identity.getAuthorizationClient(context)
    private val scopes = listOf(
        Scope("https://www.googleapis.com/auth/spreadsheets"),
        Scope("https://www.googleapis.com/auth/script.external_request"),
        Scope("https://www.googleapis.com/auth/userinfo.email")
    )
    private val request = AuthorizationRequest.builder().setRequestedScopes(scopes)
        .setOptOutIncludingGrantedScopes(true).build()
    private val revokeRequest = RevokeAccessRequest.builder().setScopes(scopes).build()

    suspend fun authorize(): AuthorizationResult = client.authorize(request).await()
    fun fromResult(data: Intent): AuthorizationResult = client.getAuthorizationResultFromIntent(data)
    suspend fun revoke() { client.revokeAccess(revokeRequest).await() }
}

internal class ScriptService(
    private val client: OkHttpClient = http,
    private val endpoint: HttpUrl = "https://script.googleapis.com/v1/scripts/".toHttpUrl()
) {
    suspend fun call(deployment: String, token: String, payload: JsonObject): Reply = withContext(Dispatchers.IO) {
        if (!deploymentPattern.matches(deployment)) return@withContext Reply(false,"CONFIG","יש להזין מזהה פריסה בהגדרות.")
        val url = endpoint.newBuilder().addPathSegment("$deployment:run").build()
        val body = buildJsonObject {
            put("function", "nutritionMobile")
            put("parameters", JsonArray(listOf(payload)))
        }.toString()
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token")
            .post(body.toRequestBody("application/json".toMediaType())).build()
        client.newCall(request).execute().use { response ->
            when (response.code) {
                401, 403 -> return@withContext Reply(false,"AUTH","נדרשת התחברות לחשבון Google המורשה.")
                404, 400 -> return@withContext Reply(false,"CONFIG","בדוק את מזהה הפריסה והרשאות Google.")
                429, in 500..599 -> throw IOException("Temporary server failure")
            }
            if (!response.isSuccessful) return@withContext Reply(false,"CONFIG","שרת Google דחה את הבקשה.")
            val value = json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
            val result = (value["response"] as? JsonObject)?.get("result")
            if (result == null) {
                val error = value["error"] as? JsonObject
                if ((error?.get("code") as? JsonPrimitive)?.intOrNull == 10 || value["done"]?.toString() == "false") {
                    throw IOException("Script timeout")
                }
                return@withContext Reply(false,"CONFIG","בדוק שגרסת ה־API המעודכנת פורסמה ושההרשאות הוגדרו.")
            }
            json.decodeFromString<Reply>(result.toString())
        }
    }
}

internal class BarcodeService(
    private val client: OkHttpClient = http,
    private val endpoint: HttpUrl = "https://world.openfoodfacts.org/".toHttpUrl()
) {
    suspend fun lookup(barcode: String): LibraryFood? = withContext(Dispatchers.IO) {
        if (!barcodePattern.matches(barcode)) return@withContext null
        val url = endpoint.newBuilder().addPathSegments("api/v2/product").addPathSegment(barcode)
            .addQueryParameter("fields","product_name,product_name_he,brands,nutriments,image_front_small_url").build()
        val req = Request.Builder().url(url).header("User-Agent",
            "NutritionDashboard/1.0 (https://github.com/OsherDOfek/NutritionDashboard-Android)").build()
        client.newCall(req).execute().use { response ->
            if (response.code == 404) return@withContext null
            if (!response.isSuccessful) throw IOException("Barcode lookup unavailable")
            val root = json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
            val product = root["product"] as? JsonObject ?: return@withContext null
            val nutrients = product["nutriments"] as? JsonObject ?: return@withContext null
            fun JsonObject.value(key: String) = (this[key] as? JsonPrimitive)?.takeUnless { it.toString() == "null" }?.content
            val name = sequenceOf(product.value("product_name_he"), product.value("product_name"), product.value("brands"))
                .firstOrNull { !it.isNullOrBlank() }?.trim()?.take(100) ?: return@withContext null
            val calories = nutrients.value("energy-kcal_100g")?.number()
                ?: nutrients.value("energy-kj_100g")?.number()?.div(4.184) ?: return@withContext null
            val protein = nutrients.value("proteins_100g")?.number() ?: return@withContext null
            val fat = nutrients.value("fat_100g")?.number() ?: return@withContext null
            if (!validText(name, 100) || calories !in 0.0..950.0 || protein !in 0.0..100.0 ||
                fat !in 0.0..100.0 || 4*protein + 9*fat > calories+35) return@withContext null
            val image = product.value("image_front_small_url")?.takeIf { it.startsWith("https://images.openfoodfacts.org/") }
            LibraryFood(name,"100 גרם",calories,protein,fat,"barcode",100.0,barcode,image)
        }
    }
}
