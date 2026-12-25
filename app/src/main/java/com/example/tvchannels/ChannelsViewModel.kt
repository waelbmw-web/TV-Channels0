package com.example.tvchannels

import android.app.Application
import android.content.Context
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

/** مصادر جاهزة: قوائم عامة ومجانية من مشروع iptv-org (بثوث متاحة للعموم). */
data class Source(val title: String, val url: String)

private const val BASE = "https://iptv-org.github.io/iptv"

val PRESET_SOURCES = listOf(
    Source("كل دول العالم", "$BASE/index.m3u"),
    Source("قنوات عربية", "$BASE/languages/ara.m3u")
)

/** مصادر مدمجة: عدة قوائم عامة معاً (يُفصل بينها بسطر جديد). */
val EXTRA_SOURCE = Source(
    "مصادر إضافية",
    "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8"
)

/** الإذاعات من دليل radio-browser.info المفتوح: رابط لكل دولة. */
private val RADIO_COUNTRIES = listOf("AU", "SA", "EG", "LB", "JO", "IQ", "SY", "PS", "AE", "KW", "QA", "MA", "TR")

val RADIO_SOURCE = Source(
    "الراديو",
    RADIO_COUNTRIES.joinToString("\n") {
        "https://de1.api.radio-browser.info/json/stations/search?countrycode=$it&hidebroken=true&order=clickcount&reverse=true&limit=150"
    }
)

private val RADIO_MIRRORS = listOf("de1", "nl1", "at1")

private const val DEFAULT_UA =
    "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"

private const val STALE_MS = 15 * 60 * 1000L
private const val DEEP_TTL_MS = 6 * 60 * 60 * 1000L

private val ARAB_COUNTRIES = setOf(
    "SA", "EG", "AE", "JO", "LB", "IQ", "SY", "PS", "KW", "QA", "BH", "OM",
    "YE", "MA", "DZ", "TN", "LY", "SD", "MR", "SO", "DJ", "KM"
)

/** عنصر في عمود الدول أو التصنيفات. */
data class Entry(
    val key: String,
    val title: String,
    val total: Int,
    val ok: Int,
    val checked: Int,
    val flag: String? = null
)

fun flagOf(code: String): String =
    if (code.length == 2 && code.all { it in 'A'..'Z' })
        String(Character.toChars(0x1F1E6 + (code[0] - 'A'))) +
            String(Character.toChars(0x1F1E6 + (code[1] - 'A')))
    else "🌐"

private val countryNames = HashMap<String, String>()

fun countryName(code: String): String = countryNames.getOrPut(code) {
    if (code.isBlank()) "غير محددة / دولية"
    else {
        val n = Locale("", code).getDisplayCountry(Locale("ar"))
        if (n.isBlank() || n == code) code else n
    }
}

class ChannelsViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("tv_prefs", Context.MODE_PRIVATE)
    private val cacheDir = app.cacheDir

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /** عميل سريع لفحص القنوات: مهلات قصيرة. */
    private val checkClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    var channels by mutableStateOf<List<Channel>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set

    var sourceUrl by mutableStateOf(
        prefs.getString("source", PRESET_SOURCES.first().url)!!.let {
            // القيمة المحفوظة من الإصدار القديم لـ"مصادر إضافية"
            if (it.startsWith("$BASE/index.m3u\n")) EXTRA_SOURCE.url else it
        }
    ); private set
    var query by mutableStateOf("")
    var favorites by mutableStateOf(prefs.getStringSet("favs", emptySet())!!.toSet()); private set
    var onlyFavorites by mutableStateOf(false)
    var onlyWorking by mutableStateOf(true)
    var playing by mutableStateOf<Channel?>(null)

    /** رابط قائمة المستخدم الخاصة (M3U أو Xtream) إن وُجدت. */
    var myListUrl by mutableStateOf(prefs.getString("mylist", "")!!); private set
    val customSource: Boolean get() = myListUrl.isNotBlank() && sourceUrl == myListUrl
    /** مصادر تُعرض كاملة دون فحص ولا إخفاء. */
    private val noCheck: Boolean
        get() = customSource || sourceUrl == EXTRA_SOURCE.url || sourceUrl == RADIO_SOURCE.url
    private val workingFilter: Boolean get() = onlyWorking && !noCheck

    /** نوع المحتوى المختار من الأيقونات السريعة (مثل "📰 أخبار")، أو null للكل. */
    var typeFilter by mutableStateOf<String?>(null); private set

    var selectedCountry by mutableStateOf<String?>(null); private set
    var selectedCategory by mutableStateOf<String?>(null); private set

    /** نتيجة الفحص لكل رابط: true يعمل، false لا يعمل. غير موجود = لم يُفحص بعد. */
    val status = mutableStateMapOf<String, Boolean>()
    private var pending by mutableIntStateOf(0)
    val checking: Boolean get() = pending > 0

    private val gate = Semaphore(10)

    /** true أثناء المشاهدة والقائمة مخفية: يتوقف فحص القنوات مؤقتاً. */
    var watching by mutableStateOf(false)
    private val inFlight = HashSet<String>()
    private var epoch = 0
    private var lastLoad = 0L

    // ---- اختبار الثبات الفعلي: هل يصل البث أسرع من وقت تشغيله؟ ----
    /** نتيجة اختبار السرعة لكل قناة (المفتاح هو رابطها الأساسي): true مستقرة، false بطيئة. */
    val deep = mutableStateMapOf<String, Boolean>()
    private val deepTs = HashMap<String, Long>()
    private val deepInFlight = HashSet<String>()
    private val deepGate = Semaphore(4)
    private var deepDirty = 0
    var stableOnly by mutableStateOf(false)
    private val stableFilter: Boolean get() = stableOnly && !noCheck

    init { loadDeep(); load() }

    // ---------- التحميل والتحديث ----------

    private fun urls(): List<String> = sourceUrl.split("\n").map { it.trim() }.filter { it.isNotBlank() }

    private fun cacheFile(url: String): File = File(cacheDir, "playlist_${url.hashCode()}.m3u")

    /** حفظ قائمة المستخدم وتفعيلها. */
    fun saveMyList(url: String) {
        myListUrl = url.trim()
        prefs.edit().putString("mylist", myListUrl).apply()
        if (myListUrl.isNotBlank()) setSource(myListUrl)
    }

    /** يبني رابط M3U من بيانات حساب Xtream (الخادم واسم المستخدم وكلمة المرور). */
    fun xtreamUrl(server: String, user: String, pass: String): String {
        var base = server.trim().trimEnd('/')
        if (!base.startsWith("http")) base = "http://$base"
        val u = java.net.URLEncoder.encode(user.trim(), "UTF-8")
        val p = java.net.URLEncoder.encode(pass.trim(), "UTF-8")
        return "$base/get.php?username=$u&password=$p&type=m3u_plus&output=ts"
    }

    fun setSource(url: String) {
        sourceUrl = url.trim()
        prefs.edit().putString("source", sourceUrl).apply()
        channels = emptyList()
        resetState()
        load()
    }

    /** زر التحديث: يعيد التحميل ويعيد فحص القنوات. */
    fun refreshAll() {
        deep.clear(); deepTs.clear()
        resetState()
        load()
    }

    /** يُستدعى عند فتح التطبيق: يحدّث القوائم إن مضى وقت على آخر تحديث. */
    fun refreshIfStale() {
        if (!loading && System.currentTimeMillis() - lastLoad > STALE_MS) load()
    }

    private fun resetState() {
        epoch++
        status.clear()
        inFlight.clear()
        selectedCountry = null
        selectedCategory = null
    }

    private fun load() {
        lastLoad = System.currentTimeMillis()
        loading = channels.isEmpty()
        error = null
        viewModelScope.launch {
            val list0 = urls()
            // 1) عرض النسخة المحفوظة فوراً لتسريع الفتح
            if (channels.isEmpty()) {
                val cached = withContext(Dispatchers.IO) {
                    list0.flatMap { u ->
                        try {
                            val f = cacheFile(u)
                            if (f.exists()) parseList(f.readText()) else emptyList()
                        } catch (e: Exception) { emptyList() }
                    }.distinctBy { it.url }
                }
                if (cached.isNotEmpty() && channels.isEmpty() && list0 == urls()) {
                    channels = cached
                    loading = false
                    autoResume()
                }
            }
            // 2) جلب القوائم الحديثة (فشل مصدر واحد لا يوقف الباقي)
            try {
                val list = withContext(Dispatchers.IO) {
                    list0.flatMap { u ->
                        try {
                            val text = download(u)
                            val parsed = parseList(text)
                            if (parsed.isNotEmpty()) {
                                try { cacheFile(u).writeText(text) } catch (_: Exception) { }
                            }
                            parsed
                        } catch (e: Exception) { emptyList() }
                    }.distinctBy { it.url }
                }
                if (list0 != urls()) return@launch
                if (list.isNotEmpty()) { channels = list; autoResume() }
                else if (channels.isEmpty()) error = "لم يتم العثور على قنوات في هذه القائمة"
            } catch (e: Exception) {
                if (channels.isEmpty()) {
                    error = "تعذّر تحميل القنوات، تحقق من الاتصال بالإنترنت أو من الرابط"
                }
            } finally {
                loading = false
            }
        }
    }

    private fun download(u: String): String {
        val tries = if ("radio-browser" in u) RADIO_MIRRORS.map { u.replace("//de1.", "//$it.") } else listOf(u)
        var last: Exception? = null
        for (t in tries) {
            try {
                val req = Request.Builder().url(t).header("User-Agent", "Qanawati/1.0").build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    return resp.body?.string().orEmpty()
                }
            } catch (e: Exception) { last = e }
        }
        throw last ?: IllegalStateException("download failed")
    }

    private fun parseList(text: String): List<Channel> =
        if (text.trimStart().startsWith("[")) parseRadio(text)
        else M3uParser.parse(text, !customSource)

    private fun parseRadio(text: String): List<Channel> {
        val arr = org.json.JSONArray(text)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val url = o.optString("url_resolved")
            val name = o.optString("name").trim()
            if (name.isEmpty() || !url.startsWith("http")) null
            else Channel(
                name, url, o.optString("favicon").ifBlank { null }, "radio",
                country = o.optString("countrycode").uppercase(),
                radio = true, hls = o.optInt("hls") == 1
            )
        }.distinctBy { it.url }
    }

    // ---------- فحص القنوات (عند الحاجة فقط) ----------

    private fun checkChannels(list: List<Channel>) {
        if (noCheck) return
        val todo = list.filter { it.url !in status && it.url !in inFlight }
        if (todo.isEmpty()) return
        val myEpoch = epoch
        todo.forEach { inFlight.add(it.url) }
        pending += todo.size
        viewModelScope.launch {
            todo.forEach { ch ->
                launch {
                    gate.withPermit {
                        snapshotFlow { watching }.first { !it }
                        if (myEpoch == epoch) {
                            val ok = check(ch)
                            status[ch.url] = ok != null
                            if (ok != null) { best[ch.key] = ok; deepTest(ch, ok) }
                            inFlight.remove(ch.url)
                        }
                    }
                    pending -= 1
                }
            }
        }
    }

    /** يفحص الرابط الأساسي ثم البدائل، ويرجع أول رابط يعمل أو null. */
    private suspend fun check(ch: Channel): String? {
        for (u in listOf(ch.url) + ch.alts) if (probe(ch, u)) return u
        return null
    }

    private suspend fun probe(ch: Channel, url: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val rb = Request.Builder().url(url)
                .header("User-Agent", ch.userAgent ?: DEFAULT_UA)
                .header("Range", "bytes=0-2047")
            ch.referrer?.let { rb.header("Referer", it) }
            checkClient.newCall(rb.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                val head = resp.body?.byteStream()?.use { s ->
                    val buf = ByteArray(1024)
                    val n = s.read(buf)
                    if (n > 0) String(buf, 0, n, Charsets.ISO_8859_1) else ""
                }.orEmpty()
                if (head.isEmpty()) return@use false
                if (ct.contains("text/html")) return@use false
                head.contains("#EXTM3U") || head.contains("<MPD") ||
                    ct.contains("video/") || ct.contains("audio/") ||
                    ct.contains("mp2t") || ct.contains("octet-stream") ||
                    ct.contains("mpegurl")
            }
        } catch (e: Exception) {
            false
        }
    }

    fun markDead(url: String) { status[url] = false }

    // ---------- اختبار الثبات ----------

    private fun loadDeep() {
        val now = System.currentTimeMillis()
        for (line in prefs.getStringSet("deep", emptySet()).orEmpty()) {
            val p = line.split("|", limit = 3)
            if (p.size != 3) continue
            val ts = p[1].toLongOrNull() ?: continue
            if (now - ts < DEEP_TTL_MS) { deep[p[2]] = p[0] == "1"; deepTs[p[2]] = ts }
        }
    }

    private fun saveDeep() {
        val now = System.currentTimeMillis()
        val lines = deep.entries.take(3000).map { "${if (it.value) 1 else 0}|${deepTs[it.key] ?: now}|${it.key}" }.toSet()
        prefs.edit().putStringSet("deep", lines).apply()
    }

    override fun onCleared() { saveDeep(); super.onCleared() }

    private fun deepTest(ch: Channel, url: String) {
        if (noCheck || playing != null || ch.key in deep || !deepInFlight.add(ch.key)) return
        val myEpoch = epoch
        viewModelScope.launch {
            deepGate.withPermit {
                if (playing != null) return@withPermit
                val good = deepProbe(ch, url)
                if (myEpoch == epoch && playing == null) {
                    deep[ch.key] = good
                    deepTs[ch.key] = System.currentTimeMillis()
                    if (++deepDirty % 10 == 0) saveDeep()
                }
            }
            deepInFlight.remove(ch.key)
        }
    }

    private suspend fun deepProbe(ch: Channel, url: String): Boolean = withContext(Dispatchers.IO) {
        try {
            if (url.contains(".m3u8", ignoreCase = true)) probeHls(ch, url) else probeRaw(ch, url)
        } catch (e: Exception) { false }
    }

    private fun reqOf(ch: Channel, u: String): Request {
        val b = Request.Builder().url(u).header("User-Agent", ch.userAgent ?: DEFAULT_UA)
        ch.referrer?.let { b.header("Referer", it) }
        return b.build()
    }

    /** يرجع النص وعنوانه النهائي بعد أي تحويل. */
    private fun fetchText(r: Request): Pair<String, String>? =
        checkClient.newCall(r).execute().use { resp ->
            if (resp.isSuccessful) resp.peekBody(262144).string() to resp.request.url.toString() else null
        }

    /** بث مباشر مستمر: يجب أن يصل 400KB خلال 6 ثوانٍ. */
    private fun probeRaw(ch: Channel, url: String): Boolean {
        val t0 = System.nanoTime()
        return checkClient.newCall(reqOf(ch, url)).execute().use { resp ->
            val s = if (resp.isSuccessful) resp.body?.byteStream() else null
            if (s == null) false
            else {
                val buf = ByteArray(16384)
                var total = 0
                while (total < 400_000 && System.nanoTime() - t0 < 6_000_000_000L) {
                    val n = s.read(buf)
                    if (n <= 0) break
                    total += n
                }
                total >= 400_000 && System.nanoTime() - t0 < 6_000_000_000L
            }
        }
    }

    /** HLS: حمّل آخر مقطع؛ يجب أن يُحمَّل أسرع من مدة تشغيله. */
    private fun probeHls(ch: Channel, url: String): Boolean {
        var (text, base) = fetchText(reqOf(ch, url)) ?: return false
        if (text.contains("#EXT-X-STREAM-INF")) {
            val ls = text.lines()
            val idx = ls.indexOfFirst { it.startsWith("#EXT-X-STREAM-INF") }
            val uri = ls.drop(idx + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: return false
            val next = fetchText(reqOf(ch, java.net.URI(base).resolve(uri.trim()).toString())) ?: return false
            text = next.first
            base = next.second
        }
        var dur = 0.0
        var seg: String? = null
        val lines = text.lines()
        for ((i, raw) in lines.withIndex()) {
            val l = raw.trim()
            if (l.startsWith("#EXTINF:")) {
                val d = l.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                val next = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.trim()
                if (next != null) { dur = d; seg = next }
            }
        }
        val segRef = seg ?: return false
        if (dur <= 0.0) dur = 6.0
        val full = java.net.URI(base).resolve(segRef).toString()
        val t0 = System.nanoTime()
        return checkClient.newCall(reqOf(ch, full)).execute().use { resp ->
            val s = if (resp.isSuccessful) resp.body?.byteStream() else null
            if (s == null) false
            else {
                val buf = ByteArray(32768)
                var total = 0
                while (total < 4_000_000) {
                    val n = s.read(buf)
                    if (n <= 0) break
                    total += n
                }
                val sec = (System.nanoTime() - t0) / 1e9
                total > 20_000 && sec <= maxOf(1.5, dur * 0.8)
            }
        }
    }

    /** أفضل رابط عامل اكتُشف لكل قناة (المفتاح هو رابطها الأساسي). */
    private val best = HashMap<String, String>()

    /** تشغيل قناة باستخدام أفضل رابط معروف، والبقية تبقى بدائل. */
    /** يصبح true عندما يبدأ التطبيق بتشغيل آخر قناة تلقائياً (لإخفاء القائمة). */
    var autoStarted by mutableStateOf(false); private set
    private var resumed = false

    private fun autoResume() {
        if (resumed || playing != null || channels.isEmpty()) return
        val last = prefs.getString("last", null) ?: return
        val ch = channels.firstOrNull { it.url == last } ?: return
        resumed = true
        play(ch)
        autoStarted = true
    }

    fun play(ch: Channel) {
        prefs.edit().putString("last", ch.key).apply()
        val all = listOf(ch.key) + ch.alts
        val chosen = best[ch.key]?.takeIf { it in all } ?: ch.url
        playing = ch.copy(url = chosen, alts = all.filter { it != chosen })
    }

    /** عند فشل الرابط: جرّب البديل التالي، وإلا اعتبر القناة معطلة. */
    fun onPlayFail(ch: Channel) {
        if (ch.alts.isNotEmpty()) playing = ch.copy(url = ch.alts.first(), alts = ch.alts.drop(1))
        else markDead(ch.key)
    }

    /** عند البحث أو اختيار نوع: افحص القنوات المطابقة (حتى 200 قناة). */
    fun checkMatching() {
        if (noCheck) return
        if (typeFilter != null) { checkChannels(flatBase.take(300)); return }
        if (query.isBlank()) return
        checkChannels(allMatching().take(200))
    }

    // ---------- الشجرة ----------

    private val countryNorm = HashMap<String, String>()
    private fun countryNormOf(code: String) = countryNorm.getOrPut(code) { normalize(countryName(code)) }

    /** دولة -> تصنيف -> قنوات، بعد تطبيق البحث والمفضلة والنوع (دون شرط العمل). */
    private val tree: Map<String, Map<String, List<Channel>>> by derivedStateOf {
        val terms = normalize(query).split(' ').filter { it.isNotBlank() }
        val type = typeFilter
        val triples = ArrayList<Triple<String, String, Channel>>()
        for (ch in channels) {
            if (onlyFavorites && ch.url !in favorites) continue
            if (!terms.all { ch.norm.contains(it) || countryNormOf(ch.country).contains(it) }) continue
            for (cat in ch.categories) {
                if (type != null && cat != type) continue
                triples.add(Triple(ch.country, cat, ch))
            }
        }
        triples.groupBy { it.first }.mapValues { (_, byCountry) ->
            byCountry.groupBy { it.second }.mapValues { (_, l) -> l.map { it.third } }
        }
    }

    /** عرض مسطح بدون دول: قنوات النوع المختار من الأيقونات العلوية، العربية أولاً. */
    private val flatBase: List<Channel> by derivedStateOf {
        val type = typeFilter
        if (type == null) emptyList()
        else {
            val terms = normalize(query).split(' ').filter { it.isNotBlank() }
            channels.filter { ch ->
                ch.categories.contains(type) &&
                    (!onlyFavorites || ch.url in favorites) &&
                    terms.all { ch.norm.contains(it) || countryNormOf(ch.country).contains(it) }
            }.sortedWith(
                compareBy({ if (it.country in ARAB_COUNTRIES) 0 else 1 }, { countryName(it.country) }, { it.name })
            )
        }
    }

    private fun allMatching(): List<Channel> =
        tree.values.flatMap { it.values.flatten() }.distinctBy { it.url }

    private fun okCount(list: List<Channel>) = list.count { status[it.url] == true }
    private fun checkedCount(list: List<Channel>) = list.count { status.containsKey(it.url) }

    private fun categoryOrder(label: String): Int {
        val i = Categories.typeLabels.indexOf(label)
        if (i >= 0) return i
        val b = Categories.bouquetLabels.indexOf(label)
        return if (b >= 0) 20 + b else 100
    }

    /** الباقات الموجودة فعلاً في القائمة المحمّلة (تظهر كأيقونات سريعة). */
    val bouquetChips: List<String> by derivedStateOf {
        val present = HashSet<String>()
        for (ch in channels) present.addAll(ch.categories)
        Categories.bouquetLabels.filter { it in present }
    }

    /** عمود الدول. */
    val countryEntries: List<Entry> by derivedStateOf {
        tree.keys
            .sortedWith(compareBy({ if (it in ARAB_COUNTRIES) 0 else 1 }, { countryName(it) }))
            .mapNotNull { code ->
                val all = tree.getValue(code).values.flatten().distinctBy { it.url }
                val ok = okCount(all)
                val chk = checkedCount(all)
                if (workingFilter && chk == all.size && ok == 0) null
                else Entry(code, countryName(code), all.size, ok, chk, flagOf(code))
            }
    }

    /** عمود التصنيفات للدولة المختارة. */
    val categoryEntries: List<Entry> by derivedStateOf {
        val cats = selectedCountry?.let { tree[it] }
        if (cats == null) emptyList()
        else cats.keys.sortedWith(compareBy({ categoryOrder(it) }, { it })).mapNotNull { cat ->
            val cl = cats.getValue(cat)
            val ok = okCount(cl)
            val chk = checkedCount(cl)
            if (workingFilter && chk == cl.size && ok == 0) null
            else Entry(cat, cat, cl.size, ok, chk)
        }
    }

    /** عمود القنوات: قنوات التصنيف المختار، أو نتائج البحث. */
    val visibleChannels: List<Channel> by derivedStateOf {
        val c = selectedCountry
        val g = selectedCategory
        val base = when {
            typeFilter != null -> flatBase
            c != null && g != null -> tree[c]?.get(g).orEmpty()
            query.isNotBlank() -> allMatching().take(300)
            else -> emptyList()
        }
        val current = playing?.key
        val filtered = if (workingFilter) {
            base.filter { it.key == current || (status[it.url] == true && (!stableFilter || deep[it.key] != false)) }
        } else base
        // القنوات التي نجح اختبار ثباتها تظهر أولاً
        if (noCheck) filtered else filtered.sortedByDescending { if (deep[it.key] == true) 1 else 0 }
    }

    /** اختيار نوع من الأيقونات السريعة (أو null لإلغائه). */
    fun setType(label: String?) {
        typeFilter = label
        selectedCountry = null
        selectedCategory = null
        if (label != null) checkChannels(flatBase.take(300))
    }

    /** عند فتح القائمة: انتقل إلى مجموعة القناة الحالية. */
    fun revealPlaying() {
        val cur = playing ?: return
        if (visibleChannels.any { it.key == cur.key }) return
        val ch = channels.firstOrNull { it.key == cur.key } ?: return
        query = ""
        if (onlyFavorites && ch.url !in favorites) onlyFavorites = false
        if (typeFilter != null && typeFilter !in ch.categories) typeFilter = null
        if (typeFilter != null) { checkChannels(flatBase.take(300)); return }
        val cat = ch.categories.firstOrNull() ?: return
        selectedCountry = ch.country
        selectedCategory = cat
        checkChannels(tree[ch.country]?.get(cat).orEmpty())
    }

    /** الرجوع مستوى واحد: القنوات ثم التصنيفات ثم الدول. */
    fun backLevel() {
        if (selectedCategory != null) selectedCategory = null
        else if (selectedCountry != null) selectedCountry = null
    }

    fun selectCountry(code: String) {
        selectedCountry = code
        val type = typeFilter
        if (type != null) {
            // عند اختيار نوع محدد ننتقل مباشرة إلى قنواته
            selectedCategory = type
            checkChannels(tree[code]?.get(type).orEmpty())
        } else {
            selectedCategory = null
        }
    }

    fun selectCategory(cat: String) {
        selectedCategory = cat
        checkChannels(selectedCountry?.let { tree[it]?.get(cat) }.orEmpty())
    }

    // ---------- المفضلة والتنقل ----------

    fun toggleFavorite(ch: Channel) {
        favorites = if (ch.url in favorites) favorites - ch.url else favorites + ch.url
        prefs.edit().putStringSet("favs", favorites).apply()
    }

    /** الانتقال للقناة التالية/السابقة بين القنوات الظاهرة حالياً. */
    fun step(delta: Int) {
        val list = visibleChannels
        val cur = playing ?: return
        val i = list.indexOfFirst { it.url == cur.key }
        if (i < 0 || list.isEmpty()) return
        play(list[(i + delta + list.size) % list.size])
    }
}
