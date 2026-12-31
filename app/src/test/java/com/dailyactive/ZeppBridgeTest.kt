package com.dailyactive

import com.dailyactive.data.AppSettings
import com.dailyactive.data.Session
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.PairingCode
import com.dailyactive.domain.WatchWorkout
import com.dailyactive.domain.ZeppBridgeProtocol
import com.dailyactive.zepp.LocalBridge
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.random.Random

class ZeppBridgeTest {
    private val code = "K7Q2MX4P"
    private val zone: ZoneId = ZoneOffset.UTC
    private val imported = mutableListOf<WatchWorkout>()
    private var bridge: LocalBridge? = null

    private val handler = object : LocalBridge.Handler {
        override fun summary() = """{"app":"Stryde"}"""
        override fun importWorkouts(workouts: List<WatchWorkout>): List<String> {
            imported += workouts
            return workouts.map { it.id }
        }
    }

    @After fun tearDown() {
        bridge?.stop()
    }

    private fun request(method: String, path: String, auth: String? = "Bearer $code", body: String = "", host: String? = "127.0.0.1:47630") =
        LocalBridge.Request(method, path, buildMap { auth?.let { put("authorization", it) }; host?.let { put("host", it) } }, body)

    private fun newBridge(port: Int = 0, now: () -> Long = { 1_800_000_000_000 }) =
        LocalBridge(port = port, code = { code }, handler = handler, clock = now)

    // ---- pairing code ----------------------------------------------------------------------

    @Test fun generatedCodesUseTheUnambiguousAlphabet() {
        val random = Random(42)
        repeat(200) {
            val c = PairingCode.generate(random)
            assertEquals(PairingCode.LENGTH, c.length)
            assertTrue(c, c.all { it in PairingCode.ALPHABET })
            assertFalse(c.any { it in "01OIL" })
        }
    }

    @Test fun codeMatchingIgnoresCaseSpacesAndDashes() {
        assertTrue(PairingCode.matches(code, "k7q2 mx4p"))
        assertTrue(PairingCode.matches(code, "K7Q2-MX4P"))
        assertFalse(PairingCode.matches(code, "K7Q2MX4Q"))
        assertFalse(PairingCode.matches(code, ""))
        assertFalse(PairingCode.matches(code, null))
        // An unset or short code never matches, not even itself.
        assertFalse(PairingCode.matches("", ""))
        assertFalse(PairingCode.matches(null, null))
        assertFalse(PairingCode.matches("ABC", "ABC"))
        assertEquals("K7Q2 MX4P", PairingCode.grouped(code))
    }

    @Test fun bearerHeaderParsing() {
        assertEquals(code, PairingCode.fromAuthorization("Bearer $code"))
        assertEquals(code, PairingCode.fromAuthorization("bearer   $code  "))
        assertNull(PairingCode.fromAuthorization("Basic abc"))
        assertNull(PairingCode.fromAuthorization("Bearer "))
        assertNull(PairingCode.fromAuthorization(null))
    }

    // ---- token check and routing -------------------------------------------------------------

    @Test fun requestsWithoutTheRightCodeAreRejected() {
        val b = newBridge()
        assertEquals(401, b.handle(request("GET", "/v1/summary", auth = null)).status)
        assertEquals(401, b.handle(request("GET", "/v1/summary", auth = "Bearer WRONGCOD")).status)
        assertEquals(200, b.handle(request("GET", "/v1/summary")).status)
    }

    @Test fun repeatedWrongCodesLockOutForAMinute() {
        var now = 1_800_000_000_000
        val b = newBridge(now = { now })
        repeat(10) { assertEquals(401, b.handle(request("GET", "/v1/summary", auth = "Bearer GUESS${it}AA")).status) }
        // Even the right code is refused while locked out, so guessing can't continue.
        assertEquals(429, b.handle(request("GET", "/v1/summary")).status)
        now += 61_000
        assertEquals(200, b.handle(request("GET", "/v1/summary")).status)
    }

    @Test fun foreignHostHeadersAreRefused() {
        val b = newBridge()
        assertEquals(403, b.handle(request("GET", "/v1/summary", host = "evil.example:47630")).status)
        assertEquals(200, b.handle(request("GET", "/v1/summary", host = "localhost:47630")).status)
        assertEquals(200, b.handle(request("GET", "/v1/summary", host = null)).status)
    }

    @Test fun unknownRoutesAndMethods() {
        val b = newBridge()
        assertEquals(404, b.handle(request("GET", "/v1/secrets")).status)
        assertEquals(405, b.handle(request("DELETE", "/v1/workouts")).status)
        assertEquals(200, b.handle(request("GET", "/v1/summary?x=1")).status)
    }

    // ---- payload parsing -------------------------------------------------------------------

    private val now = 1_800_000_000_000L
    private fun workoutJson(id: String, start: Long = now - 3_600_000, duration: Int = 1800, extra: String = "") =
        """{"id":"$id","typeId":"jogging","startAt":$start,"endAt":${start + duration * 1000L},"durationSec":$duration,"distanceM":4200.5,"avgHr":141,"maxHr":172$extra}"""

    @Test fun uploadParsingKeepsGoodWorkoutsAndDropsNonsense() {
        val body = """{"workouts":[
            ${workoutJson("a", extra = ""","future":"ignored"""")},
            ${workoutJson("negative", duration = -5)},
            ${workoutJson("dayLong", duration = 90_000)},
            ${workoutJson("future", start = now + 3_600_000)},
            ${workoutJson("")}
        ]}"""
        val parsed = ZeppBridgeProtocol.parseUpload(body, now)
        assertEquals(listOf("a"), parsed.map { it.id })
        assertEquals(4200.5, parsed[0].distanceM!!, 0.001)
        assertEquals(141, parsed[0].avgHr)
    }

    @Test(expected = IllegalArgumentException::class)
    fun malformedUploadIsABadRequest() {
        ZeppBridgeProtocol.parseUpload("{not json", now)
    }

    @Test fun nullOptionalFieldsAreFine() {
        val body = """{"workouts":[{"id":"g","typeId":"gym","startAt":${now - 60_000},"durationSec":600,"distanceM":null,"avgHr":null,"maxHr":null}]}"""
        val w = ZeppBridgeProtocol.parseUpload(body, now).single()
        assertNull(w.distanceM)
        assertNull(w.avgHr)
    }

    @Test fun postedWorkoutsReachTheHandler() {
        val b = newBridge()
        val r = b.handle(request("POST", "/v1/workouts", body = """{"workouts":[${workoutJson("a")}]}"""))
        assertEquals(200, r.status)
        assertEquals("""{"accepted":["a"]}""", r.body)
        assertEquals(400, b.handle(request("POST", "/v1/workouts", body = "nope")).status)
    }

    @Test fun workoutBecomesAZeppSession() {
        val w = WatchWorkout("a", "jogging", startAt = now, durationSec = 1800, distanceM = 4200.0, avgHr = 141, maxHr = 172)
        val s = ZeppBridgeProtocol.toSession(w, setOf("jogging", "walking"), "walking")
        assertEquals("zepp", s.source)
        assertEquals("jogging", s.typeId)
        assertEquals(1800, s.durationSec)
        assertEquals("Recorded on Zepp watch. Avg 141 bpm, max 172 bpm", s.notes)
        // A type deleted since the last sync falls back instead of losing the minutes.
        assertEquals("walking", ZeppBridgeProtocol.toSession(w.copy(typeId = "kayak"), setOf("walking"), "walking").typeId)
        assertNull(ZeppBridgeProtocol.toSession(w.copy(distanceM = 0.0), setOf("jogging"), "walking").distanceM)
    }

    @Test fun duplicatesAreRecognisedBySourceTypeAndStart() {
        val w = WatchWorkout("a", "jogging", startAt = now, durationSec = 1800)
        val s = ZeppBridgeProtocol.toSession(w, setOf("jogging"), "walking")
        assertTrue(ZeppBridgeProtocol.isDuplicate(s, listOf(s.copy(id = 9))))
        assertFalse(ZeppBridgeProtocol.isDuplicate(s, listOf(s.copy(source = "manual"))))
        assertFalse(ZeppBridgeProtocol.isDuplicate(s, listOf(s.copy(startAt = now + 1))))
    }

    @Test fun summaryMatchesHomesNumbers() {
        val today = LocalDate.of(2027, 1, 6) // a Wednesday
        val types = BuiltInTypes.all
        fun session(day: LocalDate, type: String, minutes: Int) = Session(
            typeId = type, startAt = day.atTime(7, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
            epochDay = day.toEpochDay(), durationSec = minutes * 60,
        )
        val sessions = listOf(
            session(today, "jogging", 12), session(today, "motorcycle", 60),
            session(today.minusDays(1), "hiking", 40), session(today.minusDays(2), "jogging", 25),
        )
        val s = ZeppBridgeProtocol.summary(sessions, types, AppSettings(activeDayMinutes = 20, useMiles = true), today.atTime(18, 0).toInstant(ZoneOffset.UTC), zone)
        assertEquals("Stryde", s.app)
        assertEquals(12, s.today.minutes) // the motorcycle ride doesn't count
        assertEquals(20, s.today.goalMinutes)
        assertEquals(2, s.streak) // Monday and Tuesday; today isn't active yet
        assertEquals(listOf(true, true, false, false, false, false, false), s.week.days)
        assertEquals(2, s.week.todayIndex)
        assertTrue(s.useMiles)
        assertTrue(s.types.all { t -> types.first { it.id == t.id }.enabled })
        assertTrue(s.types.all { it.color in 0..0xFFFFFF })
        val json = ZeppBridgeProtocol.encode(s)
        assertTrue(json, json.contains("\"app\":\"Stryde\"") && json.contains("\"todayIndex\":2"))
    }

    // ---- HTTP parsing ----------------------------------------------------------------------

    @Test fun readsARequestWithABody() {
        val raw = "POST /v1/workouts HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: Bearer X\r\nContent-Length: 5\r\n\r\nhello"
        val r = LocalBridge.readRequest(ByteArrayInputStream(raw.toByteArray()))!!
        assertEquals("POST", r.method)
        assertEquals("/v1/workouts", r.path)
        assertEquals("Bearer X", r.headers["authorization"])
        assertEquals("hello", r.body)
    }

    @Test fun rejectsMalformedAndOversizedRequests() {
        fun parse(s: String) = LocalBridge.readRequest(ByteArrayInputStream(s.toByteArray()))
        assertNull(parse("GARBAGE\r\n\r\n"))
        assertNull(parse("GET /v1/summary HTTP/1.1\r\nContent-Length: ${LocalBridge.MAX_BODY_BYTES + 1}\r\n\r\n"))
        assertNull(parse("GET /v1/summary HTTP/1.1\r\nContent-Length: abc\r\n\r\n"))
        assertNull(parse("POST /v1/workouts HTTP/1.1\r\nContent-Length: 10\r\n\r\nshort"))
        assertNull(parse("GET /" + "a".repeat(9000) + " HTTP/1.1\r\n\r\n"))
    }

    // ---- the real socket ------------------------------------------------------------------

    @Test fun listensOnLoopbackOnly() {
        val b = newBridge().also { bridge = it; it.start() }
        assertTrue(b.running)
        assertEquals("127.0.0.1", b.boundAddress?.hostAddress)
        // No other interface of this machine accepts the connection.
        val external = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
        for (address in external) {
            val connected = runCatching { Socket().use { it.connect(InetSocketAddress(address, b.localPort), 300) } }.isSuccess
            assertFalse("bridge reachable on $address", connected)
        }
    }

    @Test fun answersOverHttp() {
        val b = newBridge().also { bridge = it; it.start() }
        fun call(path: String, auth: String?, method: String = "GET", body: String? = null): Pair<Int, String> {
            val c = URL("http://127.0.0.1:${b.localPort}$path").openConnection() as HttpURLConnection
            c.requestMethod = method
            auth?.let { c.setRequestProperty("Authorization", it) }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = c.responseCode
            val text = (if (status < 400) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
            c.disconnect()
            return status to text
        }
        assertEquals(401, call("/v1/summary", null).first)
        assertEquals(200 to """{"app":"Stryde"}""", call("/v1/summary", "Bearer $code"))
        val (status, text) = call("/v1/workouts", "Bearer $code", "POST", """{"workouts":[${workoutJson("z1", start = System.currentTimeMillis() - 60_000)}]}""")
        assertEquals(200, status)
        assertEquals("""{"accepted":["z1"]}""", text)
        assertEquals(listOf("z1"), imported.map { it.id })
        b.stop()
        assertFalse(b.running)
    }
}
