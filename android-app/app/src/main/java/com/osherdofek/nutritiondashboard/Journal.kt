package com.osherdofek.nutritiondashboard

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.common.api.CommonStatusCodes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.time.LocalDate
import java.util.UUID

@Entity
data class CachedJournal(@PrimaryKey val key: Int = 0, val data: String)

@Entity
data class QueuedReport(
    @PrimaryKey val id: String, val date: String, val entry: String, val caption: String, val created: Long,
    val error: String? = null, val retryable: Boolean = false
)

@Entity
data class SavedFood(@PrimaryKey val id: String, val data: String, val favorite: Boolean, val recipe: Boolean)

@Entity
data class CachedBarcode(@PrimaryKey val barcode: String, val data: String, val time: Long)

@Dao
interface JournalDao {
    @Query("SELECT * FROM CachedJournal LIMIT 1") fun observeJournal(): kotlinx.coroutines.flow.Flow<CachedJournal?>
    @Query("SELECT * FROM CachedJournal LIMIT 1") suspend fun journal(): CachedJournal?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putJournal(value: CachedJournal)
    @Query("DELETE FROM CachedJournal") suspend fun clearJournal()

    @Query("SELECT * FROM QueuedReport ORDER BY created, id") fun observeReports(): kotlinx.coroutines.flow.Flow<List<QueuedReport>>
    @Query("SELECT * FROM QueuedReport WHERE error IS NULL ORDER BY created, id") suspend fun pending(): List<QueuedReport>
    @Query("SELECT COUNT(*) FROM QueuedReport") suspend fun reportCount(): Int
    @Query("SELECT COUNT(*) FROM QueuedReport WHERE date = :date AND entry = :entry AND error IS NULL")
    suspend fun identicalPending(date: String, entry: String): Int
    @Insert suspend fun enqueue(report: QueuedReport)
    @Query("UPDATE QueuedReport SET error = :message, retryable = :retryable WHERE id = :id")
    suspend fun setError(id: String, message: String?, retryable: Boolean)
    @Query("DELETE FROM QueuedReport WHERE id = :id") suspend fun remove(id: String)
    @Query("DELETE FROM QueuedReport") suspend fun clearQueue()

    @Query("SELECT * FROM SavedFood ORDER BY favorite DESC, id") fun observeFoods(): kotlinx.coroutines.flow.Flow<List<SavedFood>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveFood(food: SavedFood)
    @Query("DELETE FROM SavedFood WHERE id = :id") suspend fun removeFood(id: String)
    @Query("DELETE FROM SavedFood") suspend fun clearFoods()
    @Query("SELECT * FROM CachedBarcode WHERE barcode = :barcode") suspend fun getBarcode(barcode: String): CachedBarcode?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putBarcode(code: CachedBarcode)
    @Query("DELETE FROM CachedBarcode") suspend fun clearBarcodes()
}

@Database(entities = [CachedJournal::class, QueuedReport::class, SavedFood::class, CachedBarcode::class],
    version = 1, exportSchema = false)
abstract class NutritionDb : RoomDatabase() { abstract fun journalDao(): JournalDao }

class NutritionApplication : Application() {
    internal val journal by lazy { JournalRepository(this) }
}

internal class JournalRepository(private val app: Context) {
    private val db = Room.databaseBuilder(app, NutritionDb::class.java, "private-journal.db").build()
    val dao = db.journalDao()
    private val prefs = app.getSharedPreferences("connection", Context.MODE_PRIVATE)
    val deployment = MutableStateFlow(prefs.getString("deployment", "").orEmpty())
    val connected = MutableStateFlow(false)
    val notice = MutableStateFlow("")
    val access = GoogleAccess(app)
    private val service = ScriptService()
    private val barcodeService = BarcodeService()
    private val syncLock = Mutex()
    private val queueLock = Mutex()
    private var currentToken: String? = null
    private var tokenAt: Long = 0

    fun schedule() {
        val work = OneTimeWorkRequestBuilder<JournalSync>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(app).enqueueUniqueWork("nutrition.sync", ExistingWorkPolicy.APPEND_OR_REPLACE, work)
    }

    suspend fun configure(value: String): Boolean = syncLock.withLock {
        if (!deploymentPattern.matches(value)) {
            notice.value = "יש להזין מזהה פריסה תקין."
            return false
        }
        if (value == deployment.value) return true
        queueLock.withLock {
            if (dao.reportCount() > 0 && deployment.value.isNotBlank()) {
                notice.value = "יש לסנכרן או להסיר דיווחים ממתינים לפני החלפת הפריסה."
                return false
            }
            currentToken = null
            connected.value = false
            dao.clearJournal()
            prefs.edit().putString("deployment", value).apply()
            deployment.value = value
            true
        }
    }

    suspend fun verify(result: AuthorizationResult) = syncLock.withLock {
        val token = result.accessToken
        if (token == null || deployment.value.isBlank()) {
            notice.value = "יש להשלים את הגדרת החיבור ולבחור בחשבון המורשה."
            return@withLock
        }
        val reply = service.call(deployment.value, token, buildJsonObject { put("op", "ping") })
        connected.value = reply.ok
        notice.value = reply.message
        currentToken = if (reply.ok) token else null
        tokenAt = System.currentTimeMillis()
        if (reply.ok) schedule()
    }

    suspend fun disconnect() = syncLock.withLock {
        try { access.revoke() } catch (error: CancellationException) { throw error }
        catch (_: Exception) { notice.value = "ניתוק מקומי הושלם. אפשר לבטל את הגישה גם בחשבון Google." }
        queueLock.withLock {
            db.clearAllTables()
            currentToken = null
            connected.value = false
            prefs.edit().remove("deployment").apply()
            deployment.value = ""
        }
    }

    suspend fun enqueue(entry: JsonObject, caption: String, date: LocalDate) {
        val data = entry.toString()
        queueLock.withLock {
            if (dao.identicalPending(date.toString(),data) > 0) return@withLock
            dao.enqueue(QueuedReport(UUID.randomUUID().toString(),date.toString(),data,caption,System.currentTimeMillis()))
        }
        notice.value = "הדיווח מחכה לסנכרון."
        if (deployment.value.isNotBlank()) schedule()
    }

    private suspend fun token(): String? {
        val now = System.currentTimeMillis()
        if (now-tokenAt in 0..1_200_000) currentToken?.let { return it }
        val auth = access.authorize()
        if (auth.hasResolution()) return null
        return auth.accessToken?.also { currentToken=it; tokenAt=now }
    }

    private suspend fun call(body: JsonObject): Reply? {
        if (deployment.value.isBlank()) return null
        val bearer = token()
        if (bearer == null) {
            connected.value = false
            notice.value = "ממתין להתחברות לחשבון Google."
            return null
        }
        return service.call(deployment.value,bearer,body).also {
            if (it.code in listOf("AUTH","CONFIG")) {
                currentToken = null
                connected.value = false
                notice.value = it.message
            } else connected.value = true
        }
    }

    suspend fun sync(): Boolean = syncLock.withLock {
        var lastMessage: String? = null
        var retry = false
        for (report in dao.pending()) {
            val payload = buildJsonObject {
                put("op", "save"); put("id",report.id); put("date",report.date)
                put("entry", json.decodeFromString<JsonObject>(report.entry))
            }
            val reply = call(payload) ?: return true
            if (reply.ok) {
                dao.remove(report.id)
                lastMessage = reply.message
            } else if (reply.code in listOf("RETRY","BUSY")) {
                retry = true
                lastMessage = reply.message
                // Preserve journal order, including two updates to the same daily weight.
                break
            } else if (reply.code in listOf("AUTH","CONFIG")) {
                return true
            } else {
                dao.setError(report.id,reply.message,reply.code in listOf("AI_CONFIG","AI_ERROR","DATE","LIMIT"))
                lastMessage = reply.message
            }
        }
        if (lastMessage != null) notice.value = lastMessage
        val snapshot = call(buildJsonObject { put("op","snapshot") }) ?: return true
        snapshot.snapshot?.let { dao.putJournal(CachedJournal(data=json.encodeToString(Snapshot.serializer(),it))) }
        if (!snapshot.ok) notice.value = snapshot.message
        !retry && snapshot.code != "RETRY"
    }

    suspend fun retry(id: String) {
        dao.setError(id,null,false)
        schedule()
    }

    suspend fun discardRejected(id: String) = syncLock.withLock {
        dao.remove(id)
    }

    suspend fun image(text: String, images: List<String>): Reply = syncLock.withLock {
        call(buildJsonObject {
            put("op","image"); put("text",text); put("images",JsonArray(images.map(::JsonPrimitive)))
        }) ?: Reply(false,"AUTH","יש להתחבר בהגדרות כדי לנתח תמונות.")
    }

    suspend fun barcode(code: String): LibraryFood? {
        val library = dao.journal()?.let { json.decodeFromString<Snapshot>(it.data).library }.orEmpty()
        library.firstOrNull { it.barcode == code && it.grams != null && it.grams > 0 }?.let { return it }
        val now = System.currentTimeMillis()
        dao.getBarcode(code)?.takeIf { now-it.time in 0..2_592_000_000L }?.let {
            return json.decodeFromString<LibraryFood>(it.data)
        }
        return barcodeService.lookup(code)?.also {
            dao.putBarcode(CachedBarcode(code,json.encodeToString(LibraryFood.serializer(),it),now))
        }
    }
}

class JournalSync(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val journal = (applicationContext as NutritionApplication).journal
        return try {
            if (journal.sync()) Result.success() else Result.retry()
        } catch (error: CancellationException) {
            throw error
        } catch (_: IOException) {
            journal.notice.value = "אין חיבור לשרת. דיווחים ממתינים לסנכרון."
            Result.retry()
        } catch (error: com.google.android.gms.common.api.ApiException) {
            if (error.statusCode == CommonStatusCodes.NETWORK_ERROR) return Result.retry()
            journal.connected.value = false
            journal.notice.value = "Google לא הצליחה לאמת את החיבור. אפשר להתחבר מחדש בהגדרות."
            Result.success()
        } catch (_: Exception) {
            journal.notice.value = "הסנכרון נכשל. אפשר לנסות שוב."
            Result.failure()
        }
    }
}

internal data class JournalState(
    val snapshot: Snapshot? = null, val queue: List<QueuedReport> = emptyList(),
    val foods: List<Pair<SavedFood,LibraryFood>> = emptyList(), val connected: Boolean = false,
    val notice: String = ""
)

class JournalViewModel(application: Application) : AndroidViewModel(application) {
    internal val repo = (application as NutritionApplication).journal
    private val dao = repo.dao
    internal val state = combine(
        dao.observeJournal().map { cached -> cached?.let { json.decodeFromString<Snapshot>(it.data) } },
        dao.observeReports(),
        dao.observeFoods().map { rows -> rows.map { it to json.decodeFromString<LibraryFood>(it.data) } },
        repo.connected, repo.notice, ::JournalState
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), JournalState())
    internal val busy = MutableStateFlow(false)
    internal val proposal = MutableStateFlow<Proposal?>(null)
    internal val scanned = MutableStateFlow<LibraryFood?>(null)

    fun refresh() = repo.schedule()
    internal fun submit(entry: JsonObject, caption: String, date: LocalDate = today()) = launchAction {
        repo.enqueue(entry,caption,date)
    }
    internal fun image(text: String, images: List<android.net.Uri>) = launchAction {
        proposal.value = null
        val compressed = try { compressImages(getApplication(),images) } catch (_: IOException) {
            repo.notice.value = "לא ניתן לקרוא את התמונות. בחר תמונות אחרות ונסה שוב."
            return@launchAction
        }
        val reply = repo.image(text.trim(),compressed)
        proposal.value = reply.proposal
        repo.notice.value = reply.message.ifBlank { "הניתוח מוכן לאישור." }
    }
    internal fun barcode(code: String) = launchAction {
        scanned.value = null
        val product = repo.barcode(code)
        scanned.value = product
        repo.notice.value = if (product == null) "לא נמצא ערך תזונתי אמין. אפשר לצלם או להזין ידנית." else ""
    }
    fun startConnection(deployment: String, onResolution: (android.app.PendingIntent) -> Unit) = launchAction {
        if (!repo.configure(deployment.trim())) return@launchAction
        val auth = repo.access.authorize()
        if (auth.hasResolution()) auth.pendingIntent?.let(onResolution) else repo.verify(auth)
    }
    fun finishConnection(intent: Intent?) {
        if (intent != null) launchAction { repo.verify(repo.access.fromResult(intent)) }
        else repo.notice.value = "החיבור ל־Google לא הושלם."
    }
    fun disconnect() = launchAction { withContextIo { repo.disconnect() } }
    fun retry(id: String) = launchAction { repo.retry(id) }
    fun discard(id: String) = launchAction { repo.discardRejected(id) }
    internal fun saveFavorite(product: LibraryFood, recipe: Boolean) = launchAction {
        val id = (if (recipe) "recipe:" else "favorite:")+product.name.lowercase()+"|"+product.quantity
        dao.saveFood(SavedFood(id,json.encodeToString(LibraryFood.serializer(),product),true,recipe))
        repo.notice.value = "נשמר בספריית המזון."
    }
    fun removeFavorite(id: String) = launchAction { dao.removeFood(id) }
    internal fun launchAction(action: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try { action() }
            catch (error: CancellationException) { throw error }
            catch (_: IOException) { repo.notice.value = "אין חיבור לשרת. נסה שוב בחיבור זמין." }
            catch (_: com.google.android.gms.common.api.ApiException) { repo.notice.value = "Google לא אישרה את החיבור. בדוק את החשבון ואת הגדרת ה־OAuth." }
            catch (_: Exception) { repo.notice.value = "הפעולה נכשלה. אפשר לנסות שוב." }
            finally { busy.value = false }
        }
    }
}

private suspend fun withContextIo(action: suspend () -> Unit) =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { action() }
