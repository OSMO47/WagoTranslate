package com.cake.screentranslate

import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * ซิงก์สมุดคำศัพท์กับ Google Sheet ใน Drive ของผู้ใช้
 * ใช้แค่ scope drive.file: แอปสร้าง Sheet ผ่าน Drive (อัปโหลด CSV แล้วให้แปลง) และดึงกลับเป็น CSV
 * ผู้ใช้เปิดแก้/เพิ่มคำใน Sheet ได้ แอปจะรวมกลับ (3-way merge: ลบฝั่งไหนก็ลบตาม)
 */
object GoogleSync {

    const val SHEET_NAME = "WagoTranslate คำศัพท์"
    private const val DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
    private const val SHEET_MIME = "application/vnd.google-apps.spreadsheet"
    private val HEADER = listOf("คำ/ประโยค", "คำอ่าน", "ความหมาย", "ภาษา", "ชนิด", "ระดับความจำ (0-5)", "เพิ่มเมื่อ")

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var pending: Job? = null

    /** ข้อความสถานะสำหรับ UI */
    val status = MutableStateFlow("")
    val email = MutableStateFlow<String?>(null)

    private fun p(ctx: Context) = ctx.getSharedPreferences("gsync", Context.MODE_PRIVATE)

    fun init(ctx: Context) {
        email.value = p(ctx).getString("email", null)
        val last = p(ctx).getLong("last", 0L)
        if (email.value != null && status.value.isEmpty()) {
            status.value = if (last > 0) "ซิงก์ล่าสุด ${fmt(last)}" else "ยังไม่ได้ซิงก์"
        }
    }

    fun signedIn(ctx: Context) = p(ctx).getString("email", null) != null
    fun fileId(ctx: Context) = p(ctx).getString("file", null)
    fun sheetUrl(ctx: Context) = fileId(ctx)?.let { "https://docs.google.com/spreadsheets/d/$it/edit" }

    private fun fmt(t: Long) = SimpleDateFormat("d MMM HH:mm", Locale("th")).format(Date(t))

    fun request(): AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(DRIVE_FILE), Scope("email")))
        .build()

    /** หลังล็อกอินสำเร็จ */
    suspend fun onAuthorized(ctx: Context, r: AuthorizationResult) {
        val token = r.accessToken ?: throw IOException("ไม่ได้รับ access token")
        @Suppress("DEPRECATION")
        val mail = r.toGoogleSignInAccount()?.email ?: fetchEmail(token) ?: "บัญชี Google"
        p(ctx).edit().putString("email", mail).apply()
        email.value = mail
        sync(ctx)
    }

    fun signOut(ctx: Context) {
        // เก็บ file id ไว้ ถ้าล็อกอินบัญชีเดิมจะใช้ Sheet เดิมต่อ
        p(ctx).edit().remove("email").remove("base").remove("last").apply()
        email.value = null
        status.value = ""
    }

    /** ขอ token แบบเงียบ (ไม่มีหน้าจอ) คืน null ถ้าต้องล็อกอินใหม่ */
    private suspend fun silentToken(ctx: Context): String? {
        val r = Identity.getAuthorizationClient(ctx).authorize(request()).await()
        return if (r.hasResolution()) null else r.accessToken
    }

    /** เรียกเมื่อสมุดคำศัพท์เปลี่ยน: รอ 4 วินาทีแล้วค่อยซิงก์ (รวบหลายครั้งเป็นครั้งเดียว) */
    fun schedule(ctx: Context) {
        if (!signedIn(ctx)) return
        val app = ctx.applicationContext
        pending?.cancel()
        pending = io.launch {
            delay(4000)
            sync(app)
        }
    }

    fun syncInBackground(ctx: Context) {
        if (!signedIn(ctx)) return
        val app = ctx.applicationContext
        io.launch { sync(app) }
    }

    suspend fun sync(ctx: Context): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!signedIn(ctx)) return@withContext false
            status.value = "กำลังซิงก์…"
            try {
                val token = silentToken(ctx) ?: run {
                    status.value = "ต้องล็อกอิน Google ใหม่"
                    return@withContext false
                }
                var id = fileId(ctx)?.takeIf { exists(token, it) } ?: findSheet(token)
                val local = VocabStore.all(ctx)
                val merged: List<VocabStore.Entry>
                if (id == null) {
                    merged = local
                    id = createSheet(token, toCsv(merged))
                } else {
                    val remote = parseCsv(exportCsv(token, id))
                    merged = merge(local, remote, base(ctx))
                    updateSheet(token, id, toCsv(merged))
                }
                VocabStore.replaceAll(ctx, merged)
                val now = System.currentTimeMillis()
                p(ctx).edit()
                    .putString("file", id)
                    .putString("base", JSONArray(merged.map { it.text }).toString())
                    .putLong("last", now)
                    .apply()
                status.value = "ซิงก์แล้ว ${merged.size} คำ · ${fmt(now)}"
                true
            } catch (e: Exception) {
                status.value = "ซิงก์ไม่สำเร็จ: ${e.message?.take(120)}"
                false
            }
        }
    }

    private fun base(ctx: Context): Set<String>? {
        val raw = p(ctx).getString("base", null) ?: return null
        val a = JSONArray(raw)
        return (0 until a.length()).map { a.getString(it) }.toSet()
    }

    /** รวม 3 ทาง: ถ้าคำเคยซิงก์แล้วหายไปจากฝั่งไหน = ถูกลบฝั่งนั้น */
    private fun merge(
        local: List<VocabStore.Entry>, remote: List<VocabStore.Entry>, base: Set<String>?
    ): List<VocabStore.Entry> {
        val l = local.associateBy { it.text }
        val r = remote.associateBy { it.text }
        val out = mutableListOf<VocabStore.Entry>()
        val keys = LinkedHashSet<String>().apply { addAll(l.keys); addAll(r.keys) }
        for (k in keys) {
            val le = l[k]
            val re = r[k]
            val wasSynced = base?.contains(k) == true
            when {
                le != null && re != null -> out += le.copy(
                    // คำอ่าน/ความหมาย: เชื่อ Sheet (ผู้ใช้อาจแก้เอง) ระดับความจำ: เชื่อแอป
                    reading = re.reading.ifBlank { le.reading },
                    meaning = re.meaning.ifBlank { le.meaning }
                )
                le != null -> if (!wasSynced) out += le
                re != null -> if (!wasSynced) out += re
            }
        }
        return out.sortedByDescending { it.added }
    }

    // ---------------- CSV ----------------

    private fun esc(s: String) = "\"" + s.replace("\"", "\"\"") + "\""

    private fun toCsv(list: List<VocabStore.Entry>): String = buildString {
        append(HEADER.joinToString(",") { esc(it) }).append("\r\n")
        for (e in list) {
            append(
                listOf(
                    e.text, e.reading, e.meaning, e.lang,
                    if (e.kind == "word") "คำ" else "ประโยค", e.box.toString(), e.added.toString()
                ).joinToString(",") { esc(it) }
            ).append("\r\n")
        }
    }

    private fun parseCsv(csv: String): List<VocabStore.Entry> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var q = false
        var i = 0
        val s = csv.removePrefix("﻿")
        while (i < s.length) {
            val c = s[i]
            if (q) {
                if (c == '"') {
                    if (i + 1 < s.length && s[i + 1] == '"') { cell.append('"'); i++ } else q = false
                } else cell.append(c)
            } else when (c) {
                '"' -> q = true
                ',' -> { row.add(cell.toString()); cell.setLength(0) }
                '\r' -> {}
                '\n' -> { row.add(cell.toString()); cell.setLength(0); rows.add(row); row = mutableListOf() }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row.add(cell.toString()); rows.add(row) }

        val jp = Regex("[\\u3040-\\u30ff\\u4e00-\\u9fff]")
        return rows.drop(1).mapNotNull { r ->
            val text = r.getOrNull(0)?.trim().orEmpty()
            if (text.isEmpty()) return@mapNotNull null
            val lang = r.getOrNull(3)?.trim()?.lowercase()?.takeIf { it == "ja" || it == "en" }
                ?: if (jp.containsMatchIn(text)) "ja" else "en"
            val kindRaw = r.getOrNull(4)?.trim().orEmpty()
            val kind = when (kindRaw) {
                "คำ", "word" -> "word"
                "ประโยค", "sentence" -> "sentence"
                else -> if (text.length <= 8) "word" else "sentence"
            }
            VocabStore.Entry(
                text = text,
                reading = r.getOrNull(1)?.trim().orEmpty(),
                meaning = r.getOrNull(2)?.trim().orEmpty(),
                lang = lang,
                kind = kind,
                box = r.getOrNull(5)?.trim()?.toIntOrNull()?.coerceIn(0, 5) ?: 0,
                added = r.getOrNull(6)?.trim()?.toLongOrNull() ?: System.currentTimeMillis()
            )
        }
    }

    // ---------------- Drive REST ----------------

    private fun open(url: String, token: String, method: String = "GET"): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 30000
            setRequestProperty("Authorization", "Bearer $token")
            if (method == "PATCH") {
                requestMethod = "POST"
                setRequestProperty("X-HTTP-Method-Override", "PATCH")
            } else requestMethod = method
        }

    private fun HttpURLConnection.body(): String {
        val code = responseCode
        val txt = (if (code in 200..299) inputStream else errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        disconnect()
        if (code !in 200..299) throw IOException("HTTP $code ${txt.take(160)}")
        return txt
    }

    private fun fetchEmail(token: String): String? = try {
        JSONObject(open("https://www.googleapis.com/oauth2/v3/userinfo", token).body()).optString("email", null)
    } catch (e: Exception) {
        null
    }

    private fun exists(token: String, id: String): Boolean = try {
        val o = JSONObject(open("https://www.googleapis.com/drive/v3/files/$id?fields=id,trashed", token).body())
        !o.optBoolean("trashed", false)
    } catch (e: Exception) {
        false
    }

    private fun findSheet(token: String): String? {
        val q = URLEncoder.encode("name = '$SHEET_NAME' and mimeType = '$SHEET_MIME' and trashed = false", "UTF-8")
        val o = JSONObject(open("https://www.googleapis.com/drive/v3/files?q=$q&fields=files(id)&spaces=drive", token).body())
        val files = o.getJSONArray("files")
        return if (files.length() > 0) files.getJSONObject(0).getString("id") else null
    }

    private fun createSheet(token: String, csv: String): String {
        val boundary = "wago${System.currentTimeMillis()}"
        val meta = JSONObject().put("name", SHEET_NAME).put("mimeType", SHEET_MIME).toString()
        val body = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n" +
            "--$boundary\r\nContent-Type: text/csv; charset=UTF-8\r\n\r\n$csv\r\n--$boundary--\r\n"
        val c = open("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id", token, "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        return JSONObject(c.body()).getString("id")
    }

    private fun updateSheet(token: String, id: String, csv: String) {
        val c = open("https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media&fields=id", token, "PATCH")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "text/csv; charset=UTF-8")
        c.outputStream.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
        c.body()
    }

    private fun exportCsv(token: String, id: String): String =
        open("https://www.googleapis.com/drive/v3/files/$id/export?mimeType=text/csv", token).body()
}
