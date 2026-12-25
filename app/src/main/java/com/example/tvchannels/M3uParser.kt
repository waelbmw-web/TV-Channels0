package com.example.tvchannels

/** توحيد النص العربي للبحث: إزالة التشكيل وتوحيد الهمزات والتاء المربوطة. */
fun normalize(s: String): String {
    val sb = StringBuilder(s.length)
    for (c in s.lowercase()) {
        when {
            c in 'ً'..'ٟ' || c == 'ـ' -> Unit
            c == 'أ' || c == 'إ' || c == 'آ' -> sb.append('ا')
            c == 'ة' -> sb.append('ه')
            c == 'ى' -> sb.append('ي')
            else -> sb.append(c)
        }
    }
    return sb.toString().trim()
}

/** تصنيفات عربية مع أيقونات. القناة الواحدة قد تنتمي لعدة تصنيفات (مفصولة بـ ;). */
object Categories {
    private const val AU_BOUQUET = "🇦🇺 SBS و Seven"

    const val RADIO = "📻 إذاعات"

    private val names = mapOf(
        "news" to ("📰" to "أخبار"),
        "music" to ("🎵" to "أغاني وموسيقى"),
        "movies" to ("🎬" to "أفلام"),
        "series" to ("📺" to "مسلسلات"),
        "sports" to ("⚽" to "رياضة"),
        "kids" to ("🧒" to "أطفال"),
        "animation" to ("🎨" to "رسوم متحركة"),
        "documentary" to ("🎞️" to "وثائقي"),
        "entertainment" to ("🎭" to "ترفيه"),
        "comedy" to ("😂" to "كوميديا"),
        "family" to ("🏠" to "عائلة"),
        "general" to ("📡" to "عامة"),
        "business" to ("💼" to "أعمال"),
        "religious" to ("🕌" to "دينية"),
        "education" to ("🎓" to "تعليمية"),
        "cooking" to ("🍳" to "طبخ"),
        "culture" to ("🏛️" to "ثقافة"),
        "lifestyle" to ("🌿" to "أسلوب حياة"),
        "health" to ("❤️" to "صحة"),
        "science" to ("🔬" to "علوم"),
        "travel" to ("✈️" to "سفر"),
        "weather" to ("⛅" to "طقس"),
        "shop" to ("🛒" to "تسوق"),
        "classic" to ("📼" to "كلاسيكية"),
        "legislative" to ("⚖️" to "برلمان"),
        "public" to ("🏢" to "حكومية"),
        "outdoor" to ("🏕️" to "طبيعة"),
        "relax" to ("🧘" to "استرخاء"),
        "auto" to ("🚗" to "سيارات"),
        "interactive" to ("🕹️" to "تفاعلية")
    )

    /** الأنواع التي تظهر كأيقونات سريعة في الأعلى. */
    val typeKeys = listOf(
        "news", "music", "movies", "series", "sports", "kids",
        "religious", "documentary", "entertainment", "comedy"
    )

    fun label(raw: String): String {
        val k = raw.trim().lowercase()
        val p = names[k]
        return when {
            p != null -> "${p.first} ${p.second}"
            k.isBlank() || k == "undefined" || k == "أخرى" -> "📡 أخرى"
            else -> "📡 ${raw.trim()}"
        }
    }

    fun labels(group: String): List<String> = group.split(';').map { label(it) }.distinct()

    val typeLabels: List<String> = typeKeys.map { label(it) }

    /**
     * الباقات: تُعرَّف بكلمات تظهر في اسم القناة. لإضافة باقة جديدة أضف سطراً هنا
     * (الكلمات بالإنجليزية أو العربية، بحروف صغيرة).
     */
    private val bouquets: List<Pair<String, List<String>>> = listOf(
        "📦 إم بي سي" to listOf("mbc", "mbc1", "mbc2", "mbc3", "mbc4", "mbc5", "ام بي سي"),
        "📦 بي إن سبورت" to listOf("bein", "beinsports", "be in sport", "بي ان سبورت"),
        "📦 الجزيرة" to listOf("jazeera", "الجزيره"),
        "📦 روتانا" to listOf("rotana", "روتانا"),
        "📦 أو إس إن" to listOf("osn"),
        "📦 دبي" to listOf("dubai", "دبي"),
        "📦 أبوظبي" to listOf("abu dhabi", "abudhabi", "ابوظبي"),
        "📦 سكاي نيوز" to listOf("sky news", "سكاي نيوز"),
        "📦 بي بي سي" to listOf("bbc"),
        "📦 نتفليكس" to listOf("netflix", "نتفليكس"),
        "📰 الأخبار الأساسية" to listOf(
            "aljazeera", "al jazeera", "الجزيره", "alarabiya", "al arabiya", "العربيه", "al hadath", "الحدث",
            "sky news arabia", "bbc arabic", "france 24", "فرانس 24", "dw arabic", "rt arabic", "روسيا اليوم",
            "almayadeen", "al mayadeen", "الميادين", "cnn arabic", "alhurra", "الحره", "trt arabi", "alghad", "الغد"
        ),
        "🏆 رياضة أساسية" to listOf(
            "ssc", "saudi sport", "ksa sport", "abu dhabi sport", "dubai sport", "alkass", "al kass", "الكاس",
            "oman sport", "kuwait sport", "الكويت الرياضيه", "sharjah sport", "bahrain sport"
        ),
        "🎶 أغاني أساسية" to listOf(
            "mazzika", "mazika", "melody", "wanasah", "روتانا موسيقى", "rotana music", "rotana clip", "nogoum"
        ),
        "🧒 أطفال أساسية" to listOf(
            "spacetoon", "سبيس تون", "mbc 3", "mbc3", "cartoon network", "jeem", "baraem", "toyor", "طيور الجنه", "karameesh", "كراميش"
        ),
        "🇹🇷 تركي" to listOf("turk", "turkish", "turkey", "تركي", "تركيا", "dizi"),
        "🗣️ مدبلج" to listOf("dubbed", "dublaj", "مدبلج", "مدبلجه", "دوبلاج"),
        AU_BOUQUET to listOf("sbs", "seven", "7two", "7mate", "7flix", "nitv")
    ).map { (label, keys) -> label to keys.map { normalize(it) } }

    val bouquetLabels: List<String> = bouquets.map { it.first }

    private val inferRules: List<Pair<String, List<String>>> = listOf(
        label("movies") to listOf("movie", "movies", "film", "films", "vod", "cinema", "افلام", "فيلم", "سينما"),
        label("series") to listOf("series", "serie", "dizi", "drama", "مسلسل", "مسلسلات", "حلقات")
    )

    /** يستنتج نوع المحتوى (أفلام/مسلسلات) من الاسم أو المجموعة، لقوائم الأفلام والمسلسلات. */
    fun inferred(normText: String): List<String> {
        val padded = " " + normText.replace(Regex("[^\\p{L}\\p{N}]+"), " ") + " "
        return inferRules.filter { (_, keys) -> keys.any { padded.contains(" $it ") || (it.length > 3 && it[0] > 'ؠ' && padded.contains(it)) } }
            .map { it.first }
    }

    /** المطابقة بالكلمة الكاملة، ومع قيود الدولة حتى لا تدخل قنوات دخيلة. */
    fun bouquetsOf(normText: String, country: String): List<String> {
        val padded = " " + normText.replace(Regex("[^\\p{L}\\p{N}]+"), " ") + " "
        return bouquets.filter { (label, keys) ->
            keys.any { padded.contains(" $it ") } &&
                !(label.endsWith("إم بي سي") && country == "KR") &&
                !(label == AU_BOUQUET && country != "AU")
        }.map { it.first }
    }
}

data class Channel(
    val name: String,
    val url: String,
    val logo: String?,
    val group: String,
    val referrer: String? = null,
    val userAgent: String? = null,
    /** رمز الدولة بحرفين كبيرين (مثل SA) أو فارغ إن لم يُعرف. */
    val country: String = "",
    /** روابط بديلة لنفس القناة (تُجرَّب تلقائياً إذا فشل الرابط الأساسي). */
    val alts: List<String> = emptyList(),
    /** معرّف ثابت للقناة (رابطها الأساسي الأصلي) حتى لو تبدّل الرابط المشغَّل. */
    val key: String = url,
    /** إذاعة راديو (صوت فقط). */
    val radio: Boolean = false,
    /** بث HLS لا ينتهي رابطه بـ m3u8. */
    val hls: Boolean = false
) {
    val norm: String = normalize(name)
    val categories: List<String> = run {
        val text = norm + " " + normalize(group)
        if (radio) listOf(Categories.RADIO)
        else (Categories.labels(group) + Categories.inferred(text) + Categories.bouquetsOf(text, country)).distinct()
    }
}

object M3uParser {
    private val attrRegex = Regex("""([\w-]+)="([^"]*)"""")

    /** معرّف القناة في قوائم iptv-org يحمل رمز الدولة، مثل: AlJazeera.qa@SD */
    private fun countryOf(tvgId: String?): String {
        val id = tvgId ?: return ""
        val tail = id.substringAfterLast('.', "").substringBefore('@')
        if (tail.length != 2 || !tail.all { it.isLetter() }) return ""
        val up = tail.uppercase()
        return if (up == "UK") "GB" else up
    }

    private val qualityRegex = Regex("""(\d{3,4})p""")
    private val tagRegex = Regex("""\(.*?\)|\[.*?]|[ⒼⓈⓎ]""")

    private fun qualityOf(name: String): Int =
        qualityRegex.find(name)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /** يجمع روابط القناة الواحدة: الأعلى جودة أساسي والباقي بدائل. */
    private fun mergeSameChannel(list: List<Channel>): List<Channel> {
        val groups = LinkedHashMap<String, MutableList<Channel>>()
        for (ch in list) {
            val clean = normalize(ch.name.replace(tagRegex, " ")).replace(Regex("\\s+"), " ")
            groups.getOrPut(ch.country + "|" + clean) { mutableListOf() }.add(ch)
        }
        return groups.values.map { l ->
            if (l.size == 1) l[0]
            else {
                val sorted = l.sortedByDescending { qualityOf(it.name) }
                sorted[0].copy(alts = sorted.drop(1).map { it.url }.take(4))
            }
        }
    }

    fun parse(text: String, merge: Boolean = true): List<Channel> {
        val result = ArrayList<Channel>()
        var name: String? = null
        var logo: String? = null
        var group = "أخرى"
        var country = ""
        var referrer: String? = null
        var userAgent: String? = null

        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val attrs = attrRegex.findAll(line).associate { it.groupValues[1] to it.groupValues[2] }
                    logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() }
                    group = attrs["group-title"]?.takeIf { it.isNotBlank() } ?: "أخرى"
                    country = countryOf(attrs["tvg-id"])
                    val lastQuote = line.lastIndexOf('"')
                    val comma = line.indexOf(',', if (lastQuote >= 0) lastQuote else 0)
                    name = if (comma >= 0) line.substring(comma + 1).trim() else null
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(':')
                    val key = opt.substringBefore('=').trim().lowercase()
                    val value = opt.substringAfter('=', "").trim().trim('"')
                    when (key) {
                        "http-referrer", "http-referer" -> referrer = value.ifBlank { null }
                        "http-user-agent" -> userAgent = value.ifBlank { null }
                    }
                }
                line.startsWith("#") -> Unit
                else -> {
                    val n = name
                    if (n != null && !group.contains("xxx", ignoreCase = true) &&
                        (line.startsWith("http://") || line.startsWith("https://"))
                    ) {
                        result.add(Channel(n.ifBlank { "قناة" }, line, logo, group, referrer, userAgent, country))
                    }
                    name = null
                    logo = null
                    group = "أخرى"
                    country = ""
                    referrer = null
                    userAgent = null
                }
            }
        }
        // إزالة التكرار: الرابط المكرر يسبب انهيار القوائم
        val unique = result.distinctBy { it.url }
        return if (merge) mergeSameChannel(unique) else unique
    }
}
