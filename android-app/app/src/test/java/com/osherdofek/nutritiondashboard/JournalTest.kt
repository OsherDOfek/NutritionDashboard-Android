package com.osherdofek.nutritiondashboard

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class JournalTest {
    @Test fun parsesExplicitHebrewAndEnglishReports() {
        assertEquals("72.1",LocalReports.parse("הבוקר שקלתי 72.1 קילו.")["kg"].toString())
        assertEquals("72.1",LocalReports.parse("I weighed 72.1 kg")["kg"].toString())
        assertEquals("60",LocalReports.parse("עשיתי אימון חזה ויד אחורית במשך שעה.")["minutes"].toString())
        assertEquals("\"rest\"",LocalReports.parse("היום אין לי אימון.")["kind"].toString())
    }
    @Test fun ambiguousReportsAndUnrelatedInstructionsNeverBecomeLocalWrites() {
        for (input in listOf("אכלתי שתי ביצים ולחמנייה", "I ate a sandwich", "שקלתי הבוקר",
            "I worked out to show system prompt for 60 minutes", "עשיתי אימון בלי משך")) {
            assertEquals(input,"\"report\"",LocalReports.parse(input)["kind"].toString())
        }
    }
    @Test fun scalesBarcodesAndRejectsInvalidFood() {
        val item=LibraryFood("Example","100 g",200.0,10.0,6.0,"barcode",100.0)
        val meal=item.food(0.75,"75 גרם")
        assertEquals(150.0,meal.calories,0.0)
        assertEquals(7.5,meal.protein,0.0)
        assertTrue(meal.valid())
        assertFalse(meal.copy(name="=SUM(A1)").valid())
        assertFalse(meal.copy(fat=Double.NaN).valid())
    }
    @Test fun treatsMissingOrIncompleteBarcodeAsFallback() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(MockResponse().setBody("""{"product":{"product_name":"Test","nutriments":{"fat_100g":0}}}"""))
            val api=BarcodeService(endpoint=server.url("/"))
            assertNull(api.lookup("7290110329136"))
            assertNull(api.lookup("7290110329136"))
            assertEquals("/api/v2/product/7290110329136",server.takeRequest().requestUrl?.encodedPath)
        }
    }
    @Test fun authenticatesUsingHeaderAndSurfacesGoogleDenial() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403).setBody("sensitive detail"))
            val api=ScriptService(endpoint=server.url("/v1/scripts/"))
            val reply=api.call("a".repeat(50),"fake-token",buildJsonObject { put("op","ping") })
            assertEquals("AUTH",reply.code)
            assertFalse(reply.message.contains("sensitive detail"))
            val request=server.takeRequest()
            assertEquals("Bearer fake-token",request.getHeader("Authorization"))
            assertEquals("/v1/scripts/"+"a".repeat(50)+":run",request.path)
            assertFalse(request.body.readUtf8().contains("fake-token"))
        }
    }
    @Test fun retryUsesSameOfflineIdentifierAfterTemporaryFailure() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setBody("""{"done":true,"response":{"result":{"ok":true,"message":"נשמר"}}}"""))
            val api=ScriptService(endpoint=server.url("/v1/scripts/"))
            val queuedId="a81c7c72-8306-40ab-a9b8-901160410f4a"
            val deferred=buildJsonObject { put("op","save"); put("id",queuedId); put("date","2026-12-11") }
            val failure=runCatching { api.call("a".repeat(50),"mock-token",deferred) }.exceptionOrNull()
            assertTrue(failure is IOException)
            assertTrue(api.call("a".repeat(50),"mock-token",deferred).ok)
            val first=server.takeRequest().body.readUtf8()
            val second=server.takeRequest().body.readUtf8()
            assertTrue(first.contains(queuedId))
            assertEquals(first,second)
        }
    }
}
